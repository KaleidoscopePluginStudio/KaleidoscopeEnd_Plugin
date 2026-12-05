package ict.minesunshineone.end.effect;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.instrument.Instrumentation;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

public final class DreamHooks implements AutoCloseable {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    public DreamHooks() {
        Set<String> targets = Set.of("net.minecraft.world.entity.Entity", "net.minecraft.world.entity.LivingEntity", "net.minecraft.world.entity.player.Player");
        try {
            Class<?> entity = Class.forName("net.minecraft.world.entity.Entity"), living = Class.forName("net.minecraft.world.entity.LivingEntity");
            entity.getDeclaredMethod("updateSwimming"); entity.getDeclaredMethod("isVisuallyCrawling");
            entity.getDeclaredMethod("canSpawnSprintParticle");
            living.getDeclaredMethod("shouldTravelInFluid", Class.forName("net.minecraft.world.level.material.FluidState"));
            living.getDeclaredMethod("travelInFluid", Class.forName("net.minecraft.world.phys.Vec3"));
            Class.forName("net.minecraft.world.entity.player.Player").getDeclaredMethod("travel", Class.forName("net.minecraft.world.phys.Vec3"));
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Native dream signatures changed", error); }
        Instrumentation agent;
        try { agent = ByteBuddyAgent.getInstrumentation(); } catch (IllegalStateException unavailable) { agent = ByteBuddyAgent.install(); }
        instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>(); Set<String> applied = ConcurrentHashMap.newKeySet();
        transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) { failure.compareAndSet(null, error); }
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded,
                                                          net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic) { applied.add(type.getName()); }
                }).type(namedOneOf(targets.toArray(String[]::new)))
                .transform((builder, type, loader, module, domain) -> {
                    if (type.getName().endsWith(".Player")) return builder.visit(Advice.to(TravelAdvice.class).on(named("travel").and(takesArguments(1))));
                    if (type.getName().endsWith(".LivingEntity")) return builder
                            .visit(Advice.to(BooleanAdvice.class).on(named("shouldTravelInFluid").and(takesArguments(1))))
                            .visit(Advice.to(HandledAdvice.class).on(named("travelInFluid").and(takesArguments(1))));
                    return builder.visit(Advice.to(BooleanAdvice.class).on(namedOneOf("isVisuallyCrawling", "canSpawnSprintParticle").and(takesArguments(0))))
                            .visit(Advice.to(HandledAdvice.class).on(named("updateSwimming").and(takesArguments(0))));
                }).installOn(instrumentation);
        if (failure.get() != null || !applied.containsAll(targets)) {
            transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native dream hooks were not installed", failure.get());
        }
    }
    @Override public void close() { if (!transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) throw new IllegalStateException("Native dream reset rejected"); }

    public static final class BooleanAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Boolean enter(@Advice.This Object actor, @Advice.Origin("#m") String method,
                                    @Advice.Argument(value = 0, optional = true) Object input) {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin"); if (plugin == null || !plugin.isEnabled()) return null;
            Object callback = plugin instanceof java.util.function.Function getter ? getter.apply("ictEndDream") : null;
            return callback instanceof BiFunction function ? (Boolean) function.apply(actor, new Object[]{method, input}) : null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Boolean override, @Advice.Return(readOnly = false) boolean result) { if (override != null) result = override; }
    }
    public static final class HandledAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @Advice.Origin("#m") String method,
                                    @Advice.Argument(value = 0, optional = true) Object input) {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin"); if (plugin == null || !plugin.isEnabled()) return false;
            Object callback = plugin instanceof java.util.function.Function getter ? getter.apply("ictEndDream") : null;
            return callback instanceof BiFunction function && Boolean.TRUE.equals(function.apply(actor, new Object[]{method, input}));
        }
    }
    public static final class TravelAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object actor) {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin"); if (plugin == null || !plugin.isEnabled()) return;
            Object callback = plugin instanceof java.util.function.Function getter ? getter.apply("ictEndDream") : null;
            if (callback instanceof BiFunction function) function.apply(actor, new Object[]{"travel"});
        }
    }
}
