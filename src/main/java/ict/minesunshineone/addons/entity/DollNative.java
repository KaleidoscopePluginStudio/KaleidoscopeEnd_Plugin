package ict.minesunshineone.addons.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.craftbukkit.event.CraftEventFactory;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;

/** Bind once; movement and damage use native owner-region entry points without reflective lookup. */
final class DollNative {
    private static final MethodHandle GROUND_POS;
    private static final MethodHandle FLUID;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            Method ground = net.minecraft.world.entity.Entity.class.getDeclaredMethod("getOnPos", float.class);
            ground.setAccessible(true);
            GROUND_POS = lookup.unreflect(ground);
            Method fluid = net.minecraft.world.entity.Entity.class.getDeclaredMethod("updateFluidInteraction");
            fluid.setAccessible(true);
            FLUID = lookup.unreflect(fluid);
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private DollNative() {
    }

    static Object raw(Entity entity) {
        return CraftEntityProxy.INSTANCE.getEntity(entity);
    }

    static void prepare(Object raw) {
        ((net.minecraft.world.entity.Entity) raw).noPhysics = false;
    }

    static void base(Object raw) {
        ((net.minecraft.world.entity.Entity) raw).baseTick();
    }

    static void move(Object raw) {
        net.minecraft.world.entity.Entity entity = (net.minecraft.world.entity.Entity) raw;
        entity.move(MoverType.SELF, entity.getDeltaMovement());
    }

    static void velocity(Object raw, Vector value) {
        EntityProxy.INSTANCE.setDeltaMovement(raw, value.getX(), value.getY(), value.getZ());
    }

    static float friction(Entity entity, Object raw) {
        try {
            BlockPos pos = (BlockPos) GROUND_POS.invoke(raw, 0.999999f);
            BlockState state = ((Level) BukkitAdaptor.adapt(entity.getWorld()).minecraftWorld()).getBlockStateIfLoaded(pos);
            return state == null ? 0.6f : state.getBlock().getFriction();
        } catch (Throwable error) {
            throw failure(error);
        }
    }

    static void fluid(Object raw) {
        try {
            FLUID.invoke(raw);
        } catch (Throwable error) {
            throw failure(error);
        }
    }

    static void impulse(Object raw) {
        ((net.minecraft.world.entity.Entity) raw).needsSync = true;
    }

    static boolean free(Entity entity, Object raw) {
        return ((CollisionGetter) BukkitAdaptor.adapt(entity.getWorld()).minecraftWorld())
                .noCollision((net.minecraft.world.entity.Entity) raw);
    }

    static boolean pickable(Entity entity) {
        return ((net.minecraft.world.entity.Entity) raw(entity)).isPickable();
    }

    static boolean invulnerable(Object raw, Object source) {
        return ((net.minecraft.world.entity.Entity) raw).isInvulnerableToBase((DamageSource) source);
    }

    static EntityDamageEvent damage(Object raw, Object source, double amount) {
        return CraftEventFactory.callNonLivingEntityDamageEvent(
                (net.minecraft.world.entity.Entity) raw,
                (DamageSource) source,
                amount,
                false
        );
    }

    static boolean mayPlace(Player player, Block block, BlockFace face, ItemStack stack) {
        net.minecraft.world.entity.player.Player nativePlayer = (net.minecraft.world.entity.player.Player) raw(player);
        BlockPos pos = new BlockPos(block.getX(), block.getY(), block.getZ());
        Direction direction = Direction.valueOf(face.name());
        net.minecraft.world.item.ItemStack nativeStack = (net.minecraft.world.item.ItemStack) ItemStackUtils.wrap(stack).minecraftItem();
        return nativePlayer.mayUseItemAt(pos, direction, nativeStack);
    }

    private static IllegalStateException failure(Throwable error) {
        return new IllegalStateException("Native entity-doll API failed", error);
    }
}
