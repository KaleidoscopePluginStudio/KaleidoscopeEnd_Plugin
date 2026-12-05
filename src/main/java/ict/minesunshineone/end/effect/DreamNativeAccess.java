package ict.minesunshineone.end.effect;

import net.momirealms.craftengine.proxy.bukkit.craftbukkit.damage.CraftDamageSourceProxy;
import org.bukkit.Bukkit;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Player;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.util.UUID;

/** Maps NeoForge's empty-fluid swimming branches onto the supplied 26.3 water-travel methods. */
public final class DreamNativeAccess {
    private final EndEffects effects;
    private final Method level, position, fluidAt, empty, affected, stands, gravity, waterTravel, jumping, isTag;
    private final Method containing, delta, setDelta, add, look;
    private final Field vectorY;
    private final Object fallTag;

    public DreamNativeAccess(EndEffects effects) {
        this.effects = effects;
        try {
            Class<?> entity = Class.forName("net.minecraft.world.entity.Entity"), living = Class.forName("net.minecraft.world.entity.LivingEntity");
            Class<?> pos = Class.forName("net.minecraft.core.BlockPos"), fluid = Class.forName("net.minecraft.world.level.material.FluidState");
            Class<?> vector = Class.forName("net.minecraft.world.phys.Vec3");
            level = entity.getMethod("level"); position = entity.getMethod("blockPosition");
            fluidAt = Class.forName("net.minecraft.world.level.BlockGetter").getMethod("getFluidState", pos);
            empty = fluid.getMethod("isEmpty"); affected = living.getMethod("isAffectedByFluids"); stands = living.getMethod("canStandOnFluid", fluid);
            jumping = living.getMethod("isJumping");
            containing = pos.getMethod("containing", double.class, double.class, double.class);
            delta = entity.getMethod("getDeltaMovement"); setDelta = entity.getMethod("setDeltaMovement", vector);
            add = vector.getMethod("add", double.class, double.class, double.class); vectorY = vector.getField("y");
            look = entity.getMethod("getLookAngle");
            gravity = living.getDeclaredMethod("getEffectiveGravity"); gravity.setAccessible(true);
            waterTravel = living.getDeclaredMethod("travelInWater", Class.forName("net.minecraft.world.phys.Vec3"), double.class, boolean.class, double.class);
            waterTravel.setAccessible(true);
            fallTag = Class.forName("net.minecraft.tags.DamageTypeTags").getField("IS_FALL").get(null);
            isTag = Class.forName("net.minecraft.world.damagesource.DamageSource").getMethod("is", Class.forName("net.minecraft.tags.TagKey"));
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Native dream API changed", error); }
    }

    public boolean fall(DamageSource source) {
        try { return (boolean) isTag.invoke(CraftDamageSourceProxy.INSTANCE.getHandle(source), fallTag); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    public Object override(Object nativeActor, Object[] call) {
        try {
            if (!effects.dreamActive(net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy.INSTANCE.getUUID(nativeActor))) return null;
            if (!(net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy.INSTANCE.getBukkitEntity(nativeActor) instanceof Player actor) || !Bukkit.isOwnedByCurrentRegion(actor)) return null;
            String method = (String) call[0];
            if (method.equals("isVisuallyCrawling") || method.equals("canSpawnSprintParticle")) return false;
            if (method.equals("updateSwimming")) {
                actor.setSwimming(actor.isSprinting() && !actor.isInsideVehicle());
                return true;
            }
            var location = actor.getLocation();
            if (!Bukkit.isOwnedByCurrentRegion(location) || !actor.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) return null;
            Object world = level.invoke(nativeActor);
            if (method.equals("travel")) {
                if (!actor.isSwimming() || actor.isInsideVehicle() || (boolean) jumping.invoke(nativeActor)) return null;
                double lookY = vectorY.getDouble(look.invoke(nativeActor));
                if (lookY <= 0) return null;
                Object above = containing.invoke(null, location.getX(), location.getY() + 1 - .1, location.getZ());
                // Only add the branch vanilla skips for empty fluid; its ordinary water/downward/jump branches still run once.
                if (!(boolean) empty.invoke(fluidAt.invoke(world, above))) return null;
                Object velocity = delta.invoke(nativeActor); double velocityY = vectorY.getDouble(velocity);
                setDelta.invoke(nativeActor, add.invoke(velocity, 0, EndEffectRules.dreamLookVelocity(velocityY, lookY) - velocityY, 0));
                return null;
            }
            Object fluid = method.equals("shouldTravelInFluid") ? call[1] : fluidAt.invoke(world, position.invoke(nativeActor));
            if (!(boolean) empty.invoke(fluid) || !(boolean) affected.invoke(nativeActor) || (boolean) stands.invoke(nativeActor, fluid)) return null;
            if (method.equals("shouldTravelInFluid")) return true;
            if (method.equals("travelInFluid")) {
                waterTravel.invoke(nativeActor, call[1], (double) gravity.invoke(nativeActor), actor.getVelocity().getY() <= 0, location.getY());
                return true;
            }
            throw new IllegalArgumentException("Unknown dream hook: " + method);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot evaluate native dream movement", error); }
    }
}
