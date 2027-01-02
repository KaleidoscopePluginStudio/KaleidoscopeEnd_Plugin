package ict.minesunshineone.end.compat;

import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.ActiveHook;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassReader;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.FieldVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;
import org.bukkit.entity.LivingEntity;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.none;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.returns;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native hooks for End Void effect via NativeHookRegistry dynamic slots & activeMask:
 * - setHealth / die / hurt (1.21.1) or hurtServer (>=1.21.2)
 * - resistance lambda stage (matches MobEffects.RESISTANCE or 1.21.1-1.21.4 DAMAGE_RESISTANCE)
 * When 0 entities hold Void Erosion, both slots are unbound and activeMask bits are cleared (~0.5ns idle fast path).
 */
final class EndEffectHooks implements ActiveHook {
    public static final String KEY_VOID = "kaleidoscope_end:void";
    public static final String KEY_VOID_DAMAGE = "kaleidoscope_end:void_damage";

    private final ClassLoader serverLoader;
    private final NativeHookInstaller.InstalledHook hook;
    private final int voidSlot;
    private final int voidDamageSlot;
    private final Object[] voidDispatch;
    private final Predicate<Object> voidDamage;
    private final ThreadLocal<int[]> bypassDepth = new ThreadLocal<>();
    private final Object bindingLock = new Object();
    private boolean active;
    private boolean closed;

    private record LegacyResistance(String className, String damageSourceField) { }

    EndEffectHooks(Predicate<UUID> voidActive, Predicate<Object> voidDamage, boolean initiallyActive) {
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
        this.voidDispatch = new Object[]{
                voidActive,
                (Runnable) this::enterBypass,
                (Runnable) this::exitBypass,
                (BooleanSupplier) this::isBypassing
        };
        this.voidDamage = boundVoidDamage;
        this.voidSlot = NativeHookInstaller.allocateSlot(this.serverLoader, KEY_VOID);
        this.voidDamageSlot = NativeHookInstaller.allocateSlot(this.serverLoader, KEY_VOID_DAMAGE);
        NativeHookInstaller.bindSlot(this.serverLoader, this.voidSlot, this.voidDispatch);
        NativeHookInstaller.bindSlot(this.serverLoader, this.voidDamageSlot, this.voidDamage);
        NativeHookInstaller.setSlotActive(this.serverLoader, this.voidSlot, initiallyActive);
        NativeHookInstaller.setSlotActive(this.serverLoader, this.voidDamageSlot, initiallyActive);
        this.active = initiallyActive;

        String resistanceName = resistance;
        String legacyClassName = legacyResistance == null ? null : legacyResistance.className();
        int boundVoidSlot = this.voidSlot;
        int boundDamageSlot = this.voidDamageSlot;
        try {
            this.hook = NativeHookInstaller.retransform(
                    "kaleidoscope_end:void_effects",
                    targets,
                    false,
                    agentBuilder -> agentBuilder.with((typeDescription, byteBuddy, classFileLocator, methodNameTransformer, classLoader, module, protectionDomain) ->
                            byteBuddy.ignore(none()).decorate(typeDescription, classFileLocator)),
                    (builder, type, loader, module, domain) -> {
                        if (legacyClassName != null && type.getName().equals(legacyClassName)) {
                            return builder.visit(NativeHookInstaller.adviceForSlot(LegacyResistanceAdvice.class, boundDamageSlot)
                                    .on(named("apply").and(takesArguments(Double.class)).and(returns(Double.class))));
                        }
                        builder = builder.visit(NativeHookInstaller.adviceForSlot(DeathAdvice.class, boundVoidSlot)
                                .on(named("die").and(takesArguments(1))));
                        if (type.getName().endsWith(".LivingEntity")) {
                            builder = builder.visit(NativeHookInstaller.adviceForSlot(HealthAdvice.class, boundVoidSlot)
                                    .on(named("setHealth").and(takesArguments(float.class))));
                            if (useHurtServer) {
                                builder = builder.visit(NativeHookInstaller.adviceForSlot(IncomingServerAdvice.class, boundVoidSlot)
                                        .on(named("hurtServer").and(takesArguments(3))));
                            } else {
                                builder = builder.visit(NativeHookInstaller.adviceForSlot(IncomingLegacyAdvice.class, boundVoidSlot)
                                        .on(named("hurt").and(takesArguments(2))));
                            }
                            if (resistanceName != null) {
                                builder = builder.visit(NativeHookInstaller.adviceForSlot(ResistanceAdvice.class, boundDamageSlot)
                                        .on(named(resistanceName)));
                            }
                        }
                        return builder;
                    });
        } catch (Throwable error) {
            NativeHookInstaller.setSlotActive(this.serverLoader, this.voidSlot, false);
            NativeHookInstaller.setSlotActive(this.serverLoader, this.voidDamageSlot, false);
            NativeHookInstaller.unbindSlot(this.serverLoader, this.voidSlot, this.voidDispatch);
            NativeHookInstaller.unbindSlot(this.serverLoader, this.voidDamageSlot, this.voidDamage);
            throw error;
        }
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
                        if (isResistanceField(opcode, owner, field)) {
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
            LegacyResistance match = inspectLegacyCandidate(locator, "net.minecraft.world.entity.LivingEntity$" + index);
            if (match != null) {
                matches.add(match);
            }
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("Cannot identify legacy native resistance stage: " + matches);
        }
        return matches.iterator().next();
    }

    private static LegacyResistance inspectLegacyCandidate(ClassFileLocator locator, String candidate) {
        try {
            ClassFileLocator.Resolution resolution = locator.locate(candidate);
            if (!resolution.isResolved()) {
                return null;
            }
            String[] sourceField = new String[1];
            boolean[] usesResistance = new boolean[1];
            new ClassReader(resolution.resolve()).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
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
                            if (isResistanceField(opcode, owner, field)) {
                                usesResistance[0] = true;
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return usesResistance[0] && sourceField[0] != null ? new LegacyResistance(candidate, sourceField[0]) : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    private static boolean isResistanceField(int opcode, String owner, String field) {
        return opcode == Opcodes.GETSTATIC
                && owner.equals("net/minecraft/world/effect/MobEffects")
                && (field.equals("RESISTANCE") || field.equals("DAMAGE_RESISTANCE"));
    }

    private void enterBypass() {
        int[] depth = this.bypassDepth.get();
        if (depth == null) {
            this.bypassDepth.set(new int[]{1});
        } else {
            depth[0]++;
        }
    }

    private void exitBypass() {
        int[] depth = this.bypassDepth.get();
        if (depth != null && --depth[0] <= 0) {
            this.bypassDepth.remove();
        }
    }

    private boolean isBypassing() {
        int[] depth = this.bypassDepth.get();
        return depth != null && depth[0] > 0;
    }

    @Override
    public void setActive(boolean want) {
        synchronized (this.bindingLock) {
            if (this.closed || want == this.active) {
                return;
            }
            this.active = want;
            NativeHookInstaller.setSlotActive(this.serverLoader, this.voidSlot, want);
            NativeHookInstaller.setSlotActive(this.serverLoader, this.voidDamageSlot, want);
        }
    }

    @Override
    public void close() {
        synchronized (this.bindingLock) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            this.active = false;
            NativeHookInstaller.setSlotActive(this.serverLoader, this.voidSlot, false);
            NativeHookInstaller.setSlotActive(this.serverLoader, this.voidDamageSlot, false);
        }
        this.bypassDepth.remove();
        try {
            this.hook.close();
        } finally {
            NativeHookInstaller.unbindSlot(this.serverLoader, this.voidSlot, this.voidDispatch);
            NativeHookInstaller.unbindSlot(this.serverLoader, this.voidDamageSlot, this.voidDamage);
        }
    }

    public static final class HealthAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object target, @NativeHookInstaller.HookSlot int slot,
                                 @Advice.Argument(value = 0, readOnly = false) float health) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table)) {
                return;
            }
            // setHealth can run during construction; test UUID membership before touching ThreadLocal bypass state.
            if (((Predicate) table[0]).test(((Entity) target).getUUID())
                    && !((BooleanSupplier) table[3]).getAsBoolean()) {
                health = Math.max(1, health);
            }
        }
    }

    public static final class IncomingServerAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Runnable enter(@Advice.This Object target, @Advice.Argument(1) Object source,
                                     @NativeHookInstaller.HookSlot int slot,
                                     @Advice.Argument(value = 2, readOnly = false) float damage) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return null;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table)) {
                return null;
            }
            if (!((Predicate) table[0]).test(((Entity) target).getUUID())) {
                return null;
            }
            if (((DamageSource) source).is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                ((Runnable) table[1]).run();
                return (Runnable) table[2];
            }
            if (((net.minecraft.world.entity.LivingEntity) target).getHealth() <= 1) {
                damage = 0;
            }
            return null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter Runnable exitBypass) {
            if (exitBypass != null) {
                exitBypass.run();
            }
        }
    }

    public static final class IncomingLegacyAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Runnable enter(@Advice.This Object target, @Advice.Argument(0) Object source,
                                     @NativeHookInstaller.HookSlot int slot,
                                     @Advice.Argument(value = 1, readOnly = false) float damage) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return null;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table)) {
                return null;
            }
            if (!((Predicate) table[0]).test(((Entity) target).getUUID())) {
                return null;
            }
            if (((DamageSource) source).is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                ((Runnable) table[1]).run();
                return (Runnable) table[2];
            }
            if (((net.minecraft.world.entity.LivingEntity) target).getHealth() <= 1) {
                damage = 0;
            }
            return null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter Runnable exitBypass) {
            if (exitBypass != null) {
                exitBypass.run();
            }
        }
    }

    public static final class DeathAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object target, @Advice.Argument(0) Object source,
                                    @NativeHookInstaller.HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table)) {
                return false;
            }
            if (((DamageSource) source).is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                return false;
            }
            net.minecraft.world.entity.LivingEntity nativeLiving = (net.minecraft.world.entity.LivingEntity) target;
            if (((Predicate) table[0]).test(nativeLiving.getUUID())) {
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
        public static boolean enter(@Advice.Argument(0) Object source, @NativeHookInstaller.HookSlot int slot) {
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
        public static boolean enter(@Advice.This Object fn, @NativeHookInstaller.HookSlot int slot) {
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
