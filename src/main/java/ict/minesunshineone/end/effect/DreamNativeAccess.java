package ict.minesunshineone.end.effect;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.damage.CraftDamageSourceProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/** Maps NeoForge's empty-fluid swimming branches onto the supplied 26.3 water-travel methods. */
public final class DreamNativeAccess {
    private final EndEffects effects;
    private final Method gravity;
    private final Method waterTravel;

    public DreamNativeAccess(EndEffects effects) {
        this.effects = effects;
        try {
            this.gravity = LivingEntity.class.getDeclaredMethod("getEffectiveGravity");
            this.gravity.setAccessible(true);
            this.waterTravel = LivingEntity.class.getDeclaredMethod("travelInWater", Vec3.class, double.class, boolean.class, double.class);
            this.waterTravel.setAccessible(true);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native dream API changed", error);
        }
    }

    public boolean fall(DamageSource source) {
        return ((net.minecraft.world.damagesource.DamageSource) CraftDamageSourceProxy.INSTANCE.getHandle(source)).is(DamageTypeTags.IS_FALL);
    }

    public Object override(Object nativeActor, Object[] call) {
        try {
            if (!this.effects.dreamActive(EntityProxy.INSTANCE.getUUID(nativeActor))) {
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
                if (!actor.isSwimming() || actor.isInsideVehicle() || living.isJumping()) {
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
                this.waterTravel.invoke(living, call[1], (double) this.gravity.invoke(living), actor.getVelocity().getY() <= 0, location.getY());
                return true;
            }
            throw new IllegalArgumentException("Unknown dream hook: " + method);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot evaluate native dream movement", error);
        }
    }
}
