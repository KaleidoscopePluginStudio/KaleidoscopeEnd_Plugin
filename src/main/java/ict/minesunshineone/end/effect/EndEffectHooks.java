package ict.minesunshineone.end.effect;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassReader;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;

import java.lang.instrument.Instrumentation;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Predicate;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.none;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

public final class EndEffectHooks implements AutoCloseable {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;

    public EndEffectHooks() {
        String resistance;
        try {
            Class<net.minecraft.world.entity.LivingEntity> living = net.minecraft.world.entity.LivingEntity.class;
            living.getDeclaredMethod("getDamageAfterArmorAbsorb", DamageSource.class, float.class);
            living.getDeclaredMethod("getDamageAfterMagicAbsorb", DamageSource.class, float.class);
            living.getDeclaredMethod("setHealth", float.class);
            living.getDeclaredMethod("hurtServer", ServerLevel.class, DamageSource.class, float.class);
            living.getDeclaredMethod("die", DamageSource.class);
            ServerPlayer.class.getDeclaredMethod("die", DamageSource.class);
            resistance = resistanceMethod(ClassFileLocator.ForClassLoader.read(living));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native End effect signatures changed", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException unavailable) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        this.transformer = new AgentBuilder.Default(new ByteBuddy().ignore(none()))
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded,
                                                 net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic) {
                        applied.add(type.getName());
                    }
                })
                .type(namedOneOf("net.minecraft.world.entity.LivingEntity", "net.minecraft.server.level.ServerPlayer"))
                .transform((builder, type, loader, module, domain) -> {
                    builder = builder.visit(Advice.to(DeathAdvice.class).on(named("die").and(takesArguments(1))));
                    if (type.getName().endsWith(".LivingEntity")) {
                        builder = builder
                                .visit(Advice.to(HealthAdvice.class).on(named("setHealth").and(takesArguments(float.class))))
                                .visit(Advice.to(IncomingAdvice.class).on(named("hurtServer").and(takesArguments(3))))
                                .visit(Advice.to(ReductionAdvice.class).on(namedOneOf("getDamageAfterArmorAbsorb", "getDamageAfterMagicAbsorb").and(takesArguments(2))))
                                .visit(Advice.to(ResistanceAdvice.class).on(named(resistance)));
                    }
                    return builder;
                })
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.size() != 2) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native End effects were not fully installed: " + applied, failure.get());
        }
    }

    /** CraftBukkit moved resistance out of getDamageAfterMagicAbsorb; discover its lambda by content, not its compiler ordinal. */
    public static String resistanceMethod(byte[] living) {
        Set<String> candidates = new HashSet<>();
        new ClassReader(living).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                if (!name.startsWith("lambda$handleEntityDamage$") || !descriptor.equals("(Lnet/minecraft/world/damagesource/DamageSource;Ljava/lang/Double;)Ljava/lang/Double;")) {
                    return null;
                }
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitFieldInsn(int opcode, String owner, String field, String descriptor) {
                        if (opcode == Opcodes.GETSTATIC && owner.equals("net/minecraft/world/effect/MobEffects") && field.equals("RESISTANCE")) {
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
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native End effect reset rejected");
        }
    }

    // Advice runs in the server loader: resolve public JDK callbacks, with no symbolic addon class calls.
    public static final class HealthAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object target, @Advice.Argument(value = 0, readOnly = false) float health) {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin");
            if (plugin == null || !plugin.isEnabled() || !(plugin instanceof Function getter)) {
                return;
            }
            Object callback = getter.apply("ictEndVoid");
            if (!(callback instanceof Predicate check)) {
                return;
            }
            // setHealth can run during construction; never create a Bukkit wrapper just to test membership.
            if (check.test(((Entity) target).getUUID())) {
                health = Math.max(1, health);
            }
        }
    }

    public static final class IncomingAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object target, @Advice.Argument(value = 2, readOnly = false) float damage) {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin");
            if (plugin == null || !plugin.isEnabled() || !(plugin instanceof Function getter)) {
                return;
            }
            Object callback = getter.apply("ictEndVoid");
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
            Plugin plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin");
            if (plugin == null || !plugin.isEnabled() || !(plugin instanceof Function getter)) {
                return false;
            }
            Object callback = getter.apply("ictEndVoid");
            if (!(callback instanceof Predicate check)) {
                return false;
            }
            Entity nativeEntity = (Entity) target;
            if (check.test(nativeEntity.getUUID())) {
                LivingEntity living = (LivingEntity) nativeEntity.getBukkitEntity();
                living.setHealth(Math.min(1, living.getAttribute(Attribute.MAX_HEALTH).getValue()));
                return true;
            }
            return false;
        }
    }

    public static final class ReductionAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Float enter(@Advice.Origin("#m") String method, @Advice.This Object target,
                                  @Advice.Argument(0) Object source, @Advice.Argument(1) float damage) {
            Plugin end = Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin");
            if (end == null || !end.isEnabled() || !(end instanceof Function getter)) {
                return null;
            }
            Object callback = getter.apply("ictEndVoidDamage");
            if (!(callback instanceof Predicate bypass) || !bypass.test(source)) {
                return null;
            }
            if (method.equals("getDamageAfterArmorAbsorb")) {
                // Both original mixins cancel at HEAD; the Nether armor replacement wins on the fixed original stack.
                // If this advice is outermost, compose the same replacement here rather than skipping Nether's advice.
                Plugin nether = Bukkit.getPluginManager().getPlugin("KaleidoscopeNetherPlugin");
                if (nether != null && nether.isEnabled() && nether instanceof Function netherGetter
                        && netherGetter.apply("ictNetherNativeArmor") instanceof Function armor) {
                    Float replacement = (Float) armor.apply(new Object[]{target, source, damage});
                    if (replacement != null) {
                        return replacement;
                    }
                }
            }
            return damage;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Float replacement, @Advice.Return(readOnly = false) float result) {
            if (replacement != null) {
                result = replacement;
            }
        }
    }

    public static final class ResistanceAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.Argument(0) Object source) {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin");
            if (plugin == null || !plugin.isEnabled() || !(plugin instanceof Function getter)) {
                return false;
            }
            Object callback = getter.apply("ictEndVoidDamage");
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
