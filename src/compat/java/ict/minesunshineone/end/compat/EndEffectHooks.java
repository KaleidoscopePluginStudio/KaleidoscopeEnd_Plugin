package ict.minesunshineone.end.compat;

import ict.minesunshineone.end.EndPlatform;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassReader;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.entity.LivingEntity;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.none;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.returns;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native hooks for End Void effect via NativeHookRegistry dynamic slots & activeMask:
 * - setHealth / die / hurt (1.21.1) or hurtServer (>=1.21.2)
 * - resistance lambda stage (matches MobEffects.RESISTANCE or 1.21.1-1.21.4 DAMAGE_RESISTANCE)
 * When 0 entities hold Void Erosion, both slots are unbound and activeMask bits are cleared (~0.5ns idle fast path).
 */
final class EndEffectHooks implements EndPlatform.ActiveHook {
    public static final String KEY_VOID = "kaleidoscope_end:void";
    public static final String KEY_VOID_DAMAGE = "kaleidoscope_end:void_damage";

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.PARAMETER)
    public @interface HookSlot { }

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final int voidSlot;
    private final int voidDamageSlot;
    private final Predicate<UUID> voidActive;
    private final Predicate<Object> voidDamage;
    private final BooleanSupplier activeCheck;
    private final Object bindingLock = new Object();
    private boolean bound;
    private boolean closed;

    private record LegacyResistance(String className, String damageSourceField) { }

    EndEffectHooks(Predicate<UUID> voidActive, Predicate<Object> voidDamage, BooleanSupplier activeCheck) {
        Class<net.minecraft.world.entity.LivingEntity> living = net.minecraft.world.entity.LivingEntity.class;
        boolean useHurtServer = hasHurtServer(living);
        String resistance;
        LegacyResistance legacyResistance = null;
        Predicate<Object> boundVoidDamage = voidDamage;
        Set<String> targets = new HashSet<>();
        targets.add("net.minecraft.world.entity.LivingEntity");
        targets.add("net.minecraft.server.level.ServerPlayer");
        this.serverLoader = living.getClassLoader();
        try {
            living.getDeclaredMethod("setHealth", float.class);
            if (useHurtServer) {
                living.getDeclaredMethod("hurtServer", ServerLevel.class, DamageSource.class, float.class);
            } else {
                living.getDeclaredMethod("hurt", DamageSource.class, float.class);
            }
            living.getDeclaredMethod("die", DamageSource.class);
            ServerPlayer.class.getDeclaredMethod("die", DamageSource.class);
            resistance = resistanceMethod(ClassFileLocator.ForClassLoader.read(living));
            if (resistance == null) {
                legacyResistance = findLegacyResistance(this.serverLoader);
                Class<?> legacyClass = Class.forName(legacyResistance.className(), false, this.serverLoader);
                Field sourceField = legacyClass.getDeclaredField(legacyResistance.damageSourceField());
                sourceField.setAccessible(true);
                MethodHandle sourceGetter = MethodHandles.lookup().unreflectGetter(sourceField)
                        .asType(MethodType.methodType(Object.class, Object.class));
                boundVoidDamage = fn -> {
                    try {
                        return voidDamage.test(sourceGetter.invokeExact(fn));
                    } catch (Throwable error) {
                        throw new IllegalStateException("Cannot read legacy resistance DamageSource", error);
                    }
                };
                targets.add(legacyResistance.className());
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native End effect signatures changed", error);
        }
        this.voidActive = voidActive;
        this.voidDamage = boundVoidDamage;
        this.activeCheck = activeCheck;
        this.voidSlot = NativeHookInstaller.allocateSlot(this.serverLoader, KEY_VOID);
        this.voidDamageSlot = NativeHookInstaller.allocateSlot(this.serverLoader, KEY_VOID_DAMAGE);

        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        String resistanceName = resistance;
        String legacyClassName = legacyResistance == null ? null : legacyResistance.className();
        int boundVoidSlot = this.voidSlot;
        int boundDamageSlot = this.voidDamageSlot;
        this.transformer = new AgentBuilder.Default(new ByteBuddy().ignore(none()))
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        applied.add(type.getName());
                    }
                })
                .type(namedOneOf(targets.toArray(String[]::new)))
                .transform((builder, type, loader, module, domain) -> {
                    if (legacyClassName != null && type.getName().equals(legacyClassName)) {
                        return builder.visit(Advice.withCustomMapping().bind(HookSlot.class, boundDamageSlot)
                                .to(LegacyResistanceAdvice.class)
                                .on(named("apply").and(takesArguments(Double.class)).and(returns(Double.class))));
                    }
                    builder = builder.visit(Advice.withCustomMapping().bind(HookSlot.class, boundVoidSlot)
                            .to(DeathAdvice.class).on(named("die").and(takesArguments(1))));
                    if (type.getName().endsWith(".LivingEntity")) {
                        builder = builder.visit(Advice.withCustomMapping().bind(HookSlot.class, boundVoidSlot)
                                .to(HealthAdvice.class).on(named("setHealth").and(takesArguments(float.class))));
                        if (useHurtServer) {
                            builder = builder.visit(Advice.withCustomMapping().bind(HookSlot.class, boundVoidSlot)
                                    .to(IncomingServerAdvice.class).on(named("hurtServer").and(takesArguments(3))));
                        } else {
                            builder = builder.visit(Advice.withCustomMapping().bind(HookSlot.class, boundVoidSlot)
                                    .to(IncomingLegacyAdvice.class).on(named("hurt").and(takesArguments(2))));
                        }
                        if (resistanceName != null) {
                            builder = builder.visit(Advice.withCustomMapping().bind(HookSlot.class, boundDamageSlot)
                                    .to(ResistanceAdvice.class).on(named(resistanceName)));
                        }
                    }
                    return builder;
                })
                .installOn(this.instrumentation);
        if (failure.get() != null || !applied.containsAll(targets)) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native End effects were not fully installed: " + applied, failure.get());
        }
        syncActive();
    }

    private static boolean hasHurtServer(Class<?> living) {
        try {
            living.getDeclaredMethod("hurtServer", ServerLevel.class, DamageSource.class, float.class);
            return true;
        } catch (NoSuchMethodException absentOn1211) {
            return false;
        }
    }

    /** CraftBukkit 1.21.5+ moved resistance into a LivingEntity lambda; discover by content, not ordinal. */
    static String resistanceMethod(byte[] living) {
        Set<String> candidates = new HashSet<>();
        new ClassReader(living).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                if ((!name.startsWith("lambda$handleEntityDamage$") && !name.startsWith("lambda$damageEntity0$"))
                        || !descriptor.equals("(Lnet/minecraft/world/damagesource/DamageSource;Ljava/lang/Double;)Ljava/lang/Double;")) {
                    return null;
                }
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitFieldInsn(int opcode, String owner, String field, String descriptor) {
                        if (opcode == Opcodes.GETSTATIC
                                && owner.equals("net/minecraft/world/effect/MobEffects")
                                && (field.equals("RESISTANCE") || field.equals("DAMAGE_RESISTANCE"))) {
                            candidates.add(name);
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (candidates.size() > 1) {
            throw new IllegalStateException("Cannot identify native resistance stage: " + candidates);
        }
        return candidates.isEmpty() ? null : candidates.iterator().next();
    }

    /** CraftBukkit 1.21.1-1.21.4 implements resistance as an anonymous Function<Double, Double> inner class on LivingEntity. */
    private static LegacyResistance findLegacyResistance(ClassLoader serverLoader) {
        ClassFileLocator locator = ClassFileLocator.ForClassLoader.of(serverLoader);
        Set<LegacyResistance> matches = new HashSet<>();
        for (int index = 1; index <= 16; index++) {
            String candidate = "net.minecraft.world.entity.LivingEntity$" + index;
            try {
                ClassFileLocator.Resolution resolution = locator.locate(candidate);
                if (!resolution.isResolved()) {
                    continue;
                }
                String[] sourceField = new String[1];
                boolean[] usesResistance = new boolean[1];
                new ClassReader(resolution.resolve()).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public net.momirealms.craftengine.libraries.bytebuddy.jar.asm.FieldVisitor visitField(
                            int access, String name, String descriptor, String signature, Object value) {
                        if (descriptor.equals("Lnet/minecraft/world/damagesource/DamageSource;")) {
                            sourceField[0] = name;
                        }
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                        if (!name.equals("apply") || !descriptor.equals("(Ljava/lang/Double;)Ljava/lang/Double;")) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitFieldInsn(int opcode, String owner, String field, String descriptor) {
                                if (opcode == Opcodes.GETSTATIC
                                        && owner.equals("net/minecraft/world/effect/MobEffects")
                                        && (field.equals("RESISTANCE") || field.equals("DAMAGE_RESISTANCE"))) {
                                    usesResistance[0] = true;
                                }
                            }
                        };
                    }
                }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                if (usesResistance[0] && sourceField[0] != null) {
                    matches.add(new LegacyResistance(candidate, sourceField[0]));
                }
            } catch (java.io.IOException ignored) {
                // Skip unreadable class file
            }
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("Cannot identify legacy native resistance stage: " + matches);
        }
        return matches.iterator().next();
    }

    @Override
    public void syncActive() {
        synchronized (this.bindingLock) {
            if (this.closed) {
                return;
            }
            boolean want = this.activeCheck.getAsBoolean();
            if (want == this.bound) {
                return;
            }
            if (want) {
                NativeHookInstaller.bindSlot(this.serverLoader, this.voidSlot, this.voidActive);
                NativeHookInstaller.bindSlot(this.serverLoader, this.voidDamageSlot, this.voidDamage);
            } else {
                NativeHookInstaller.unbindSlot(this.serverLoader, this.voidSlot, this.voidActive);
                NativeHookInstaller.unbindSlot(this.serverLoader, this.voidDamageSlot, this.voidDamage);
            }
            this.bound = want;
        }
    }

    @Override
    public void close() {
        synchronized (this.bindingLock) {
            this.closed = true;
            if (this.bound) {
                NativeHookInstaller.unbindSlot(this.serverLoader, this.voidSlot, this.voidActive);
                NativeHookInstaller.unbindSlot(this.serverLoader, this.voidDamageSlot, this.voidDamage);
                this.bound = false;
            }
        }
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native End effect reset rejected");
        }
    }

    public static final class HealthAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object target, @HookSlot int slot,
                                 @Advice.Argument(value = 0, readOnly = false) float health) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Predicate check)) {
                return;
            }
            // setHealth can run during construction; never create a Bukkit wrapper just to test membership.
            if (check.test(((Entity) target).getUUID())) {
                health = Math.max(1, health);
            }
        }
    }

    public static final class IncomingServerAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object target, @HookSlot int slot,
                                 @Advice.Argument(value = 2, readOnly = false) float damage) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Predicate check)) {
                return;
            }
            if (check.test(((Entity) target).getUUID()) && ((net.minecraft.world.entity.LivingEntity) target).getHealth() <= 1) {
                damage = 0;
            }
        }
    }

    public static final class IncomingLegacyAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object target, @HookSlot int slot,
                                 @Advice.Argument(value = 1, readOnly = false) float damage) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Predicate check)) {
                return;
            }
            if (check.test(((Entity) target).getUUID()) && ((net.minecraft.world.entity.LivingEntity) target).getHealth() <= 1) {
                damage = 0;
            }
        }
    }

    public static final class DeathAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object target, @HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Predicate check)) {
                return false;
            }
            net.minecraft.world.entity.LivingEntity nativeLiving = (net.minecraft.world.entity.LivingEntity) target;
            if (check.test(nativeLiving.getUUID())) {
                LivingEntity living = (LivingEntity) ((Entity) nativeLiving).getBukkitEntity();
                double cap = Math.max(0d, Math.min(1d, nativeLiving.getMaxHealth()));
                living.setHealth(cap);
                return true;
            }
            return false;
        }
    }

    public static final class ResistanceAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.Argument(0) Object source, @HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            return callback instanceof Predicate check && check.test(source);
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean bypass, @Advice.Return(readOnly = false) Double result) {
            if (bypass) {
                result = 0d;
            }
        }
    }

    public static final class LegacyResistanceAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object fn, @HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            return callback instanceof Predicate check && check.test(fn);
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean bypass, @Advice.Return(readOnly = false) Double result) {
            if (bypass) {
                result = 0d;
            }
        }
    }
}
