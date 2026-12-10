package ict.minesunshineone.end.compat;

import ict.minesunshineone.end.EndPlatform;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import java.lang.instrument.Instrumentation;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1 LivingEntity.travel / >=1.21.2 shouldTravelInFluid+travelInFluid) Dream movement hooks.
 * Non-player entities short-circuit immediately via instanceof Player, and KEY_DREAM is bound only while at least
 * one player holds the Dream effect so idle ticks allocate zero arrays.
 */
final class DreamHooks implements EndPlatform.ActiveHook {
    public static final String KEY_DREAM = "kaleidoscope_end:dream";

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final BiFunction<Object, Object[], Object> callback;
    private final BooleanSupplier activeCheck;
    private final Object bindingLock = new Object();
    private boolean bound;
    private boolean closed;

    DreamHooks(BiFunction<Object, Object[], Object> callback, BooleanSupplier activeCheck) {
        boolean splitFluidTravel = VersionHelper.isOrAbove1_21_2;
        Set<String> targets = Set.of(
                "net.minecraft.world.entity.Entity",
                "net.minecraft.world.entity.LivingEntity",
                "net.minecraft.world.entity.player.Player"
        );
        try {
            Entity.class.getDeclaredMethod("updateSwimming");
            Entity.class.getDeclaredMethod("isVisuallyCrawling");
            Entity.class.getDeclaredMethod("canSpawnSprintParticle");
            if (splitFluidTravel) {
                LivingEntity.class.getDeclaredMethod("shouldTravelInFluid", FluidState.class);
                LivingEntity.class.getDeclaredMethod("travelInFluid", Vec3.class);
            } else {
                LivingEntity.class.getDeclaredMethod("travel", Vec3.class);
            }
            Player.class.getDeclaredMethod("travel", Vec3.class);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native dream signatures changed", error);
        }
        this.serverLoader = LivingEntity.class.getClassLoader();
        this.callback = callback;
        this.activeCheck = activeCheck;
        // Inject NativeHookRegistry into serverLoader before weaving advice, but leave KEY_DREAM unbound while idle.
        NativeHookInstaller.ensureRegistryInjected(this.serverLoader);

        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        this.transformer = new AgentBuilder.Default()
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
                    if (type.getName().endsWith(".Player")) {
                        return builder.visit(Advice.to(TravelAdvice.class).on(named("travel").and(takesArguments(1))));
                    }
                    if (type.getName().endsWith(".LivingEntity")) {
                        if (splitFluidTravel) {
                            return builder
                                    .visit(Advice.to(BooleanAdvice.class).on(named("shouldTravelInFluid").and(takesArguments(1))))
                                    .visit(Advice.to(HandledAdvice.class).on(named("travelInFluid").and(takesArguments(1))));
                        }
                        return builder.visit(Advice.to(LegacyFluidTravelAdvice.class).on(named("travel").and(takesArguments(1))));
                    }
                    return builder
                            .visit(Advice.to(BooleanAdvice.class).on(namedOneOf("isVisuallyCrawling", "canSpawnSprintParticle").and(takesArguments(0))))
                            .visit(Advice.to(HandledAdvice.class).on(named("updateSwimming").and(takesArguments(0))));
                })
                .installOn(this.instrumentation);
        if (failure.get() != null || !applied.containsAll(targets)) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native dream hooks were not installed", failure.get());
        }
        syncActive();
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
                NativeHookInstaller.bind(this.serverLoader, KEY_DREAM, this.callback);
            } else {
                NativeHookInstaller.unbind(this.serverLoader, KEY_DREAM, this.callback);
            }
            this.bound = want;
        }
    }

    @Override
    public void close() {
        synchronized (this.bindingLock) {
            this.closed = true;
            if (this.bound) {
                NativeHookInstaller.unbind(this.serverLoader, KEY_DREAM, this.callback);
                this.bound = false;
            }
        }
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native dream reset rejected");
        }
    }

    public static final class BooleanAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Boolean enter(@Advice.This Object actor, @Advice.Origin("#m") String method,
                                    @Advice.Argument(value = 0, optional = true) Object input) {
            if (!(actor instanceof net.minecraft.world.entity.player.Player)) {
                return null;
            }
            Object callback = NativeHookRegistry.get(KEY_DREAM);
            return callback instanceof BiFunction function ? (Boolean) function.apply(actor, new Object[]{method, input}) : null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Boolean override, @Advice.Return(readOnly = false) boolean result) {
            if (override != null) {
                result = override;
            }
        }
    }

    public static final class HandledAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @Advice.Origin("#m") String method,
                                    @Advice.Argument(value = 0, optional = true) Object input) {
            if (!(actor instanceof net.minecraft.world.entity.player.Player)) {
                return false;
            }
            Object callback = NativeHookRegistry.get(KEY_DREAM);
            return callback instanceof BiFunction function && Boolean.TRUE.equals(function.apply(actor, new Object[]{method, input}));
        }
    }

    public static final class LegacyFluidTravelAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @Advice.Argument(0) Object travelVector) {
            if (!(actor instanceof net.minecraft.world.entity.player.Player)) {
                return false;
            }
            Object callback = NativeHookRegistry.get(KEY_DREAM);
            return callback instanceof BiFunction function
                    && Boolean.TRUE.equals(function.apply(actor, new Object[]{"legacyTravel", travelVector}));
        }
    }

    public static final class TravelAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object actor) {
            if (!(actor instanceof net.minecraft.world.entity.player.Player)) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY_DREAM);
            if (callback instanceof BiFunction function) {
                function.apply(actor, new Object[]{"travel"});
            }
        }
    }
}
