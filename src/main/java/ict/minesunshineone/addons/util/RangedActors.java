package ict.minesunshineone.addons.util;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.LivingEntity;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Resolve on the projectile's region; a returned foreign actor is an identity, never permission to read its state. */
public final class RangedActors {
    private static final MethodHandle OWNER;

    static {
        try {
            MethodHandle method;
            try {
                method = MethodHandles.publicLookup().findVirtual(Projectile.class, "getOwnerRaw", MethodType.methodType(Entity.class));
            } catch (NoSuchMethodException ordinaryPaper) {
                method = MethodHandles.publicLookup().findVirtual(Projectile.class, "getOwner", MethodType.methodType(Entity.class));
            }
            OWNER = method.asType(MethodType.methodType(Object.class, Object.class));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Projectile owner binding changed", error);
        }
    }

    private RangedActors() {
    }

    public static Object nativeOwner(org.bukkit.entity.Projectile projectile) {
        if (!Bukkit.isOwnedByCurrentRegion(projectile)) {
            return null;
        }
        try {
            return (Object) OWNER.invokeExact(CraftEntityProxy.INSTANCE.getEntity(projectile));
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot resolve local projectile owner", error);
        }
    }

    public static LivingEntity owner(org.bukkit.entity.Projectile projectile) {
        Object raw = nativeOwner(projectile);
        return raw != null && EntityProxy.INSTANCE.getBukkitEntity(raw) instanceof LivingEntity living ? living : null;
    }

    public static LivingEntity attacker(DamageSource source) {
        org.bukkit.entity.Entity causing = source.getCausingEntity();
        org.bukkit.entity.Entity direct = source.getDirectEntity();
        if (causing instanceof LivingEntity living) {
            return living;
        }
        return direct instanceof org.bukkit.entity.Projectile projectile && (causing == null || causing == direct)
                ? foreignOwner(projectile)
                : null;
    }

    public static LivingEntity foreignOwner(org.bukkit.entity.Projectile projectile) {
        LivingEntity owner = owner(projectile);
        return owner != null && !Bukkit.isOwnedByCurrentRegion(owner) ? owner : null;
    }
}
