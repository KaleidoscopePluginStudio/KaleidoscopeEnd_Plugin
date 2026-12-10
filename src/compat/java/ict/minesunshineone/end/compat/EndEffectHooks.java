package ict.minesunshineone.end.compat;

import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.core.util.VersionHelper;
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
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;

import java.lang.instrument.Instrumentation;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.none;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native hooks for End Void effect:
 * - setHealth / die / hurt (1.21.1) or hurtServer (>=1.21.2)
 * - resistance lambda stage (matches MobEffects.RESISTANCE or 1.21.1-1.21.4 DAMAGE_RESISTANCE)
 * Armor and magic reduction bypass are delegated to DamageArmorHooks in kaleidoscope-lib.
 */
final class EndEffectHooks implements AutoCloseable {
    public static final String KEY_VOID = "kaleidoscope_end:void";
    public static final String KEY_VOID_DAMAGE = "kaleidoscope_end:void_damage";

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Predicate<UUID> voidActive;
    private final Predicate<Object> voidDamage;

    EndEffectHooks(Predicate<UUID> voidActive, Predicate<Object> voidDamage) {
        boolean useHurtServer = VersionHelper.isOrAbove1_21_2;
        String resistance;
        Class<net.minecraft.world.entity.LivingEntity> living = net.minecraft.world.entity.LivingEntity.class;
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
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native End effect signatures changed", error);
        }
        this.serverLoader = living.getClassLoader();
        this.voidActive = voidActive;
        this.voidDamage = voidDamage;
        NativeHookInstaller.bind(this.serverLoader, KEY_VOID, voidActive);
        NativeHookInstaller.bind(this.serverLoader, KEY_VOID_DAMAGE, voidDamage);

        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        String resistanceName = resistance;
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
                .type(namedOneOf("net.minecraft.world.entity.LivingEntity", "net.minecraft.server.level.ServerPlayer"))
                .transform((builder, type, loader, module, domain) -> {
                    builder = builder.visit(Advice.to(DeathAdvice.class).on(named("die").and(takesArguments(1))));
                    if (type.getName().endsWith(".LivingEntity")) {
                        builder = builder.visit(Advice.to(HealthAdvice.class).on(named("setHealth").and(takesArguments(float.class))));
                        if (useHurtServer) {
                            builder = builder.visit(Advice.to(IncomingServerAdvice.class).on(named("hurtServer").and(takesArguments(3))));
                        } else {
                            builder = builder.visit(Advice.to(IncomingLegacyAdvice.class).on(named("hurt").and(takesArguments(2))));
                        }
                        if (resistanceName != null) {
                            builder = builder.visit(Advice.to(ResistanceAdvice.class).on(named(resistanceName)));
                        }
                    }
                    return builder;
                })
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.size() != 2) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            NativeHookInstaller.unbind(this.serverLoader, KEY_VOID, voidActive);
            NativeHookInstaller.unbind(this.serverLoader, KEY_VOID_DAMAGE, voidDamage);
            throw new IllegalStateException("Native End effects were not fully installed: " + applied, failure.get());
        }
    }

    /** CraftBukkit moved resistance out of getDamageAfterMagicAbsorb; discover its lambda by content, not ordinal. */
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
        if (candidates.size() != 1) {
            throw new IllegalStateException("Cannot identify native resistance stage: " + candidates);
        }
        return candidates.iterator().next();
    }

    @Override
    public void close() {
        NativeHookInstaller.unbind(this.serverLoader, KEY_VOID, this.voidActive);
        NativeHookInstaller.unbind(this.serverLoader, KEY_VOID_DAMAGE, this.voidDamage);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native End effect reset rejected");
        }
    }

    public static final class HealthAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object target, @Advice.Argument(value = 0, readOnly = false) float health) {
            Object callback = NativeHookRegistry.get(KEY_VOID);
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
        public static void enter(@Advice.This Object target, @Advice.Argument(value = 2, readOnly = false) float damage) {
            Object callback = NativeHookRegistry.get(KEY_VOID);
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
        public static void enter(@Advice.This Object target, @Advice.Argument(value = 1, readOnly = false) float damage) {
            Object callback = NativeHookRegistry.get(KEY_VOID);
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
        public static boolean enter(@Advice.This Object target) {
            Object callback = NativeHookRegistry.get(KEY_VOID);
            if (!(callback instanceof Predicate check)) {
                return false;
            }
            Entity nativeEntity = (Entity) target;
            if (check.test(nativeEntity.getUUID())) {
                LivingEntity living = (LivingEntity) nativeEntity.getBukkitEntity();
                Attribute maxHealthAttr = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("max_health"));
                if (maxHealthAttr == null) {
                    maxHealthAttr = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("generic.max_health"));
                }
                AttributeInstance instance = maxHealthAttr == null ? null : living.getAttribute(maxHealthAttr);
                double cap = instance == null ? 1d : Math.min(1d, instance.getValue());
                living.setHealth(cap);
                return true;
            }
            return false;
        }
    }

    public static final class ResistanceAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.Argument(0) Object source) {
            Object callback = NativeHookRegistry.get(KEY_VOID_DAMAGE);
            return callback instanceof Predicate check && check.test(source);
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean bypass, @Advice.Return(readOnly = false) Double result) {
            if (bypass) {
                result = 0d;
            }
        }
    }
}
