package ict.minesunshineone.end.compat;

import ict.minesunshineone.end.effect.EndEffects;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.ActiveHook;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1 LivingEntity.travel / >=1.21.2 shouldTravelInFluid+travelInFluid) Dream movement hooks.
 * Fast-paths on activeMask (~0.5ns when 0 Dream players), instanceof Player, and direct dreamPlayers Set membership
 * with pre-allocated typed dispatch callbacks so hot paths allocate zero Object[] arrays and zero boxed Booleans.
 */
final class DreamHooks {
    public static final String KEY_DREAM = "kaleidoscope_end:dream";

    private DreamHooks() {
    }

    static ActiveHook install(EndEffects effects, Set<UUID> dreamPlayers, boolean initiallyActive) {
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
        Object[] dispatch = new Object[]{
                dreamPlayers,
                (Predicate<Object>) actor -> DreamNativeAccess.suppressVisualState(effects, actor),
                (Predicate<Object>) actor -> DreamNativeAccess.updateSwimming(effects, actor),
                (BiPredicate<Object, Object>) (actor, fluid) -> DreamNativeAccess.shouldTravelInFluid(effects, actor, fluid),
                (BiPredicate<Object, Object>) (actor, vec) -> DreamNativeAccess.travelInFluid(effects, actor, vec),
                (BiPredicate<Object, Object>) (actor, vec) -> DreamNativeAccess.legacyTravel(effects, actor, vec),
                (Consumer<Object>) actor -> DreamNativeAccess.playerTravel(effects, actor)
        };
        return NativeHookInstaller.installSlotted(
                LivingEntity.class.getClassLoader(),
                KEY_DREAM,
                dispatch,
                namedOneOf(
                        "net.minecraft.world.entity.Entity",
                        "net.minecraft.world.entity.LivingEntity",
                        "net.minecraft.world.entity.player.Player"),
                3,
                false,
                initiallyActive,
                slot -> (builder, type, loader, module, domain) -> {
                    if (type.getName().endsWith(".Player")) {
                        return builder.visit(NativeHookInstaller.adviceForSlot(TravelAdvice.class, slot)
                                .on(named("travel").and(takesArguments(1))));
                    }
                    if (type.getName().endsWith(".LivingEntity")) {
                        if (splitFluidTravel) {
                            return builder
                                    .visit(NativeHookInstaller.adviceForSlot(ShouldTravelInFluidAdvice.class, slot)
                                            .on(named("shouldTravelInFluid").and(takesArguments(1))))
                                    .visit(NativeHookInstaller.adviceForSlot(TravelInFluidAdvice.class, slot)
                                            .on(named("travelInFluid").and(takesArguments(1))));
                        }
                        return builder.visit(NativeHookInstaller.adviceForSlot(LegacyFluidTravelAdvice.class, slot)
                                .on(named("travel").and(takesArguments(1))));
                    }
                    return builder
                            .visit(NativeHookInstaller.adviceForSlot(SuppressVisualStateAdvice.class, slot)
                                    .on(namedOneOf("isVisuallyCrawling", "canSpawnSprintParticle").and(takesArguments(0))))
                            .visit(NativeHookInstaller.adviceForSlot(UpdateSwimmingAdvice.class, slot)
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

    public static final class SuppressVisualStateAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof Player)) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table) || !((Set) table[0]).contains(((Entity) actor).getUUID())) {
                return false;
            }
            return ((Predicate) table[1]).test(actor);
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean overrideFalse, @Advice.Return(readOnly = false) boolean result) {
            if (overrideFalse) {
                result = false;
            }
        }
    }

    public static final class UpdateSwimmingAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof Player)) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table) || !((Set) table[0]).contains(((Entity) actor).getUUID())) {
                return false;
            }
            return ((Predicate) table[2]).test(actor);
        }
    }

    public static final class ShouldTravelInFluidAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot, @Advice.Argument(0) Object fluid) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof Player)) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table) || !((Set) table[0]).contains(((Entity) actor).getUUID())) {
                return false;
            }
            return ((BiPredicate) table[3]).test(actor, fluid);
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean overrideTrue, @Advice.Return(readOnly = false) boolean result) {
            if (overrideTrue) {
                result = true;
            }
        }
    }

    public static final class TravelInFluidAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot, @Advice.Argument(0) Object travelVector) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof Player)) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table) || !((Set) table[0]).contains(((Entity) actor).getUUID())) {
                return false;
            }
            return ((BiPredicate) table[4]).test(actor, travelVector);
        }
    }

    public static final class LegacyFluidTravelAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static boolean enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot, @Advice.Argument(0) Object travelVector) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof Player)) {
                return false;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table) || !((Set) table[0]).contains(((Entity) actor).getUUID())) {
                return false;
            }
            return ((BiPredicate) table[5]).test(actor, travelVector);
        }
    }

    public static final class TravelAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void enter(@Advice.This Object actor, @NativeHookInstaller.HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || !(actor instanceof Player)) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (!(callback instanceof Object[] table) || !((Set) table[0]).contains(((Entity) actor).getUUID())) {
                return;
            }
            ((Consumer) table[6]).accept(actor);
        }
    }
}
