package ict.minesunshineone.end.compat;

import ict.minesunshineone.end.effect.EndEffectRules;
import ict.minesunshineone.end.effect.EndEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Multi-version (1.21.1-26.3) empty-fluid swimming evaluation for the Dream effect. */
final class DreamNativeAccess {
    private static final MethodHandle GRAVITY = resolveGravity();
    private static final MethodHandle WATER_TRAVEL = resolveWaterTravel();
    private static final MethodHandle IS_JUMPING = resolveIsJumping();

    private DreamNativeAccess() {
    }

    private static MethodHandle resolveGravity() {
        try {
            Method method = LivingEntity.class.getDeclaredMethod("getEffectiveGravity");
            method.setAccessible(true);
            return MethodHandles.lookup().unreflect(method)
                    .asType(MethodType.methodType(double.class, LivingEntity.class));
        } catch (ReflectiveOperationException absentOn1211) {
            try {
                Method method = Entity.class.getMethod("getGravity");
                return MethodHandles.publicLookup().unreflect(method)
                        .asType(MethodType.methodType(double.class, LivingEntity.class));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Native dream gravity API changed", error);
            }
        }
    }

    private static MethodHandle resolveWaterTravel() {
        try {
            Method method = LivingEntity.class.getDeclaredMethod("travelInWater", Vec3.class, double.class, boolean.class, double.class);
            method.setAccessible(true);
            return MethodHandles.lookup().unreflect(method)
                    .asType(MethodType.methodType(void.class, LivingEntity.class, Vec3.class, double.class, boolean.class, double.class));
        } catch (ReflectiveOperationException absentOn1211) {
            return null;
        }
    }

    private static MethodHandle resolveIsJumping() {
        try {
            Method method = LivingEntity.class.getMethod("isJumping");
            return MethodHandles.publicLookup().unreflect(method)
                    .asType(MethodType.methodType(boolean.class, LivingEntity.class));
        } catch (ReflectiveOperationException absentOn1211) {
            try {
                Field field = LivingEntity.class.getDeclaredField("jumping");
                field.setAccessible(true);
                return MethodHandles.lookup().unreflectGetter(field)
                        .asType(MethodType.methodType(boolean.class, LivingEntity.class));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Cannot resolve LivingEntity jumping state", error);
            }
        }
    }

    static Object override(EndEffects effects, Object nativeActor, Object[] call) {
        try {
            if (!effects.dreamActive(EntityProxy.INSTANCE.getUUID(nativeActor))) {
                return null;
            }
            if (!(EntityProxy.INSTANCE.getBukkitEntity(nativeActor) instanceof Player actor) || !Bukkit.isOwnedByCurrentRegion(actor)) {
                return null;
            }
            String method = (String) call[0];
            if (method.equals("isVisuallyCrawling") || method.equals("canSpawnSprintParticle")) {
                return false;
            }
            if (method.equals("updateSwimming")) {
                actor.setSwimming(actor.isSprinting() && !actor.isInsideVehicle());
                return true;
            }
            Location location = actor.getLocation();
            if (!Bukkit.isOwnedByCurrentRegion(location) || !actor.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
                return null;
            }
            LivingEntity living = (LivingEntity) nativeActor;
            Level world = living.level();
            if (method.equals("travel")) {
                if (!actor.isSwimming() || actor.isInsideVehicle() || (boolean) IS_JUMPING.invokeExact(living)) {
                    return null;
                }
                double lookY = living.getLookAngle().y;
                if (lookY <= 0) {
                    return null;
                }
                BlockPos above = BlockPos.containing(location.getX(), location.getY() + 1 - 0.1, location.getZ());
                // Only add the branch vanilla skips for empty fluid; its ordinary water/downward/jump branches still run once.
                if (!world.getFluidState(above).isEmpty()) {
                    return null;
                }
                Vec3 velocity = living.getDeltaMovement();
                double velocityY = velocity.y;
                living.setDeltaMovement(velocity.add(0, EndEffectRules.dreamLookVelocity(velocityY, lookY) - velocityY, 0));
                return null;
            }
            FluidState fluid = method.equals("shouldTravelInFluid") ? (FluidState) call[1] : world.getFluidState(living.blockPosition());
            if (!fluid.isEmpty() || !living.isAffectedByFluids() || living.canStandOnFluid(fluid)) {
                return null;
            }
            if (method.equals("shouldTravelInFluid")) {
                return true;
            }
            if (method.equals("travelInFluid")) {
                double gravity = (double) GRAVITY.invokeExact(living);
                boolean falling = actor.getVelocity().getY() <= 0;
                if (WATER_TRAVEL != null) {
                    WATER_TRAVEL.invokeExact(living, (Vec3) call[1], gravity, falling, location.getY());
                } else {
                    legacyTravelInWater(living, (Vec3) call[1], gravity, falling, location.getY());
                }
                return true;
            }
            if (method.equals("legacyTravel")) {
                if (actor.isFlying() || actor.isGliding()) {
                    return false;
                }
                double gravity = (double) GRAVITY.invokeExact(living);
                boolean falling = actor.getVelocity().getY() <= 0;
                legacyTravelInWater(living, (Vec3) call[1], gravity, falling, location.getY());
                return true;
            }
            throw new IllegalArgumentException("Unknown dream hook: " + method);
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot evaluate native dream movement", error);
        }
    }

    /** 1.21.1 water-travel math for empty-fluid Dream movement when LivingEntity.travelInWater does not exist. */
    private static void legacyTravelInWater(LivingEntity living, Vec3 travelVector, double gravity, boolean falling, double startY) {
        float drag = living.isSprinting() ? 0.9f : 0.8f;
        float speed = 0.02f;
        living.moveRelative(speed, travelVector);
        living.move(MoverType.SELF, living.getDeltaMovement());
        Vec3 movement = living.getDeltaMovement();
        if (living.horizontalCollision && living.onClimbable()) {
            movement = new Vec3(movement.x, 0.2, movement.z);
        }
        movement = movement.multiply(drag, 0.8f, drag);
        living.setDeltaMovement(living.getFluidFallingAdjustedMovement(gravity, falling, movement));
        Vec3 updated = living.getDeltaMovement();
        if (living.horizontalCollision && living.isFree(updated.x, updated.y + 0.6 - living.getY() + startY, updated.z)) {
            living.setDeltaMovement(updated.x, 0.3, updated.z);
        }
        living.calculateEntityAnimation(false);
    }
}
