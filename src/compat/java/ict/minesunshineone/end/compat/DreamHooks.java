package ict.minesunshineone.end.compat;

import ict.minesunshineone.end.EndPlatform;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1 LivingEntity.travel / >=1.21.2 shouldTravelInFluid+travelInFluid) Dream movement hooks.
 * Fast-paths on activeMask (~0.5ns when 0 Dream players) and instanceof Player so idle ticks allocate zero arrays.
 */
final class DreamHooks implements EndPlatform.ActiveHook {
    public static final String KEY_DREAM = "kaleidoscope_end:dream";

    private final NativeHookInstaller.SlottedHook hook;
    private final BooleanSupplier activeCheck;

    DreamHooks(BiFunction<Object, Object[], Object> callback, BooleanSupplier activeCheck) {
        boolean splitFluidTravel = hasSplitFluidTravel();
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
        this.activeCheck = activeCheck;
        this.hook = NativeHookInstaller.installSlotted(
                LivingEntity.class.getClassLoader(),
                KEY_DREAM,
                callback,
                namedOneOf(
                        "net.minecraft.world.entity.Entity",
                        "net.minecraft.world.entity.LivingEntity",
                        "net.minecraft.world.entity.player.Player"),
                3,
                false,
                activeCheck.getAsBoolean(),
                slot -> (builder, type, loader, module, domain) -> {
                    if (type.getName().endsWith(".Player")) {
                        return builder.visit(NativeHookInstaller.adviceForSlot(TravelAdvice.class, slot)
                                .on(named("travel").and(takesArguments(1))));
                    }
                    if (type.getName().endsWith(".LivingEntity")) {
                        if (splitFluidTravel) {
                            return builder
                                    .visit(NativeHookInstaller.adviceForSlot(BooleanAdvice.class, slot)
                                            .on(named("shouldTravelInFluid").and(takesArguments(1))))
                                    .visit(NativeHookInstaller.adviceForSlot(HandledAdvice.class, slot)
                                            .on(named("travelInFluid").and(takesArguments(1))));
                        }
                        return builder.visit(NativeHookInstaller.adviceForSlot(LegacyFluidTravelAdvice.class, slot)
                                .on(named("travel").and(takesArguments(1))));
                    }
                    return builder
                            .visit(NativeHookInstaller.adviceForSlot(BooleanAdvice.class, slot)
                                    .on(namedOneOf("isVisuallyCrawling", "canSpawnSprintParticle").and(takesArguments(0))))
                            .visit(NativeHookInstaller.adviceForSlot(HandledAdvice.class, slot)
                                    .on(named("updateSwimming").and(takesArguments(0))));
                });
    }

    private static boolean hasSplitFluidTravel() {
        try {
            LivingEntity.class.getDeclaredMethod("shouldTravelInFluid", FluidState.class);
            LivingEntity.class.getDeclaredMethod("travelInFluid", Vec3.class);
            return true;
        } catch (NoSuchMethodException absentBefore1_21_5) {
            return false;
        }
    }

    @Override
    public void syncActive() {
        this.hook.setActive(this.activeCheck.getAsBoolean());
    }

    @Override
    public void close() {
        this.hook.close();
    }

    public static final class BooleanAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Boolean enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot, @Advice.Origin("#m") String method,
                                    @Advice.Argument(value = 0, optional = true) Object input) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof net.minecraft.world.entity.player.Player)) {
                return null;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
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
        public static boolean enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot, @Advice.Origin("#m") String method,
                                    @Advice.Argument(value = 0, optional = true) Object input) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof net.minecraft.world.entity.player.Player)) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            return callback instanceof BiFunction function && Boolean.TRUE.equals(function.apply(actor, new Object[]{method, input}));
        }
    }

    public static final class LegacyFluidTravelAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot, @Advice.Argument(0) Object travelVector) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof net.minecraft.world.entity.player.Player)) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            return callback instanceof BiFunction function
                    && Boolean.TRUE.equals(function.apply(actor, new Object[]{"legacyTravel", travelVector}));
        }
    }

    public static final class TravelAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof net.minecraft.world.entity.player.Player)) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (callback instanceof BiFunction function) {
                function.apply(actor, new Object[]{"travel"});
            }
        }
    }
}
