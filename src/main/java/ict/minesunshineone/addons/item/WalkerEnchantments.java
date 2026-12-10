package ict.minesunshineone.addons.item;

import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** No entity scans/timers: only equipped holders enter the native movement callbacks. */
public final class WalkerEnchantments implements Listener, AutoCloseable {
    private static final int[][] LAVA_OFFSETS = {
            {1, 0, 1}, {1, 0, 0}, {1, -1, 0}, {1, 0, -1},
            {0, 0, 1}, {0, 0, 0}, {0, -1, 0}, {0, 0, -1},
            {-1, 0, 1}, {-1, 0, 0}, {-1, -1, 0}, {-1, 0, -1}
    };
    private static final VoxelShape FULL_CUBE = Shapes.block();
    private static final MethodHandle COLLIDE_WITH_SHAPES = resolveCollide();

    private final boolean lava;
    private final Enchantment enchantment;
    private final WalkerHooks hooks;
    private final Map<UUID, LivingEntity> holders = new ConcurrentHashMap<>();
    private volatile boolean closed;

    private static MethodHandle resolveCollide() {
        try {
            Method nativeCollide = Entity.class.getDeclaredMethod("collideWithShapes", Vec3.class, AABB.class, List.class);
            nativeCollide.setAccessible(true);
            return MethodHandles.lookup().unreflect(nativeCollide);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native walker collision API changed", error);
        }
    }

    public WalkerEnchantments(JavaPlugin plugin, boolean lava) {
        this.lava = lava;
        this.enchantment = Objects.requireNonNull(Registry.ENCHANTMENT.get(
                new NamespacedKey(lava ? "kaleidoscope_nether" : "kaleidoscope_end", lava ? "lava_walker" : "void_walker")
        ));
        this.hooks = new WalkerHooks(plugin.getName(), lava);
    }

    public boolean active() {
        return !this.closed && !this.holders.isEmpty();
    }

    private void update(LivingEntity actor) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        EntityEquipment gear = actor.getEquipment();
        ItemStack boots = gear == null ? null : gear.getBoots();
        if (boots != null && boots.getEnchantmentLevel(this.enchantment) > 0) {
            this.holders.put(actor.getUniqueId(), actor);
        } else {
            this.holders.remove(actor.getUniqueId());
        }
    }

    @EventHandler
    public void equipment(EntityEquipmentChangedEvent event) {
        if (event.getEquipmentChanges().containsKey(EquipmentSlot.FEET)) {
            update(event.getEntity());
        }
    }

    @EventHandler
    public void added(com.destroystokyo.paper.event.entity.EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity actor) {
            update(actor);
        }
    }

    @EventHandler
    public void loaded(EntitiesLoadEvent event) {
        for (org.bukkit.entity.Entity entity : event.getEntities()) {
            if (entity instanceof LivingEntity actor) {
                update(actor);
            }
        }
    }

    @EventHandler
    public void removed(com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent event) {
        this.holders.remove(event.getEntity().getUniqueId());
    }

    private static Block loaded(World world, int x, int y, int z) {
        return world.isChunkLoaded(x >> 4, z >> 4) && Bukkit.isOwnedByCurrentRegion(world, x >> 4, z >> 4)
                ? world.getBlockAt(x, y, z)
                : null;
    }

    public Object modify(Object nativeActor, Object input) {
        LivingEntity actor = this.holders.get(EntityProxy.INSTANCE.getUUID(nativeActor));
        if (actor == null || this.closed || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return null;
        }
        Location location = actor.getLocation();
        World world = location.getWorld();
        if (input instanceof String action) {
            if (action.equals("jump")) {
                Block below = loaded(world, location.getBlockX(), (int) Math.floor(location.getY() - 0.3), location.getBlockZ());
                return !this.lava && below != null && below.getType().isAir() ? Boolean.TRUE : null;
            }
            if (this.lava && !actor.isSneaking()) {
                Vector velocity = actor.getVelocity();
                boolean in = actor.isInLava();
                Block below = loaded(world, location.getBlockX(), (int) Math.floor(location.getY() - 0.2), location.getBlockZ());
                boolean ground = actor.isOnGround() && below != null && below.getType() == Material.LAVA;
                if (in && velocity.getY() < 0.3) {
                    actor.setVelocity(velocity.clone().add(new Vector(0, 0.1, 0)));
                }
                if ((in || ground) && velocity.lengthSquared() > 0.0001 && actor.getTicksLived() % 5 == 0) {
                    world.spawnParticle(Particle.LAVA, location.add(0, 0.1, 0), 3, 0.2, 0.1, 0.2, 1.5);
                }
            }
            return null;
        }
        if (actor.isSneaking()) {
            return null;
        }
        Entity entity = (Entity) nativeActor;
        Vec3 movement = (Vec3) input;
        if (!this.lava) {
            int belowY = (int) Math.floor(location.getY() - 0.3);
            Block below = loaded(world, location.getBlockX(), belowY, location.getBlockZ());
            if (below == null || !below.getType().isAir()) {
                return null;
            }
            VoxelShape cube = FULL_CUBE.move(location.getBlockX(), belowY, location.getBlockZ());
            try {
                return COLLIDE_WITH_SHAPES.invoke(movement, entity.getBoundingBox(), List.of(cube));
            } catch (Throwable error) {
                throw new IllegalStateException("Cannot apply source walker movement", error);
            }
        }
        double originalY = movement.y;
        if (originalY > 0) {
            return null;
        }
        double highest = originalY;
        BoundingBox expanded = actor.getBoundingBox().expand(0.5);
        boolean found = false;
        for (int[] offset : LAVA_OFFSETS) {
            int bx = location.getBlockX() + offset[0];
            int by = location.getBlockY() + offset[1];
            int bz = location.getBlockZ() + offset[2];
            Block block = loaded(world, bx, by, bz);
            if (block == null || block.getType() != Material.LAVA) {
                continue;
            }
            double height = (8 - (((Levelled) block.getBlockData()).getLevel() & 7)) / 9d;
            if (expanded.overlaps(new BoundingBox(bx, by + height, bz, bx + 1, by + height + 1, bz + 1))
                    && highest < by + height - location.getY()) {
                highest = by + height - location.getY();
                found = true;
            }
        }
        if (!found) {
            return null;
        }
        actor.setFallDistance(0);
        entity.setOnGround(true);
        return new Vec3(movement.x, highest, movement.z);
    }

    @Override
    public void close() {
        this.closed = true;
        HandlerList.unregisterAll(this);
        this.holders.clear();
        this.hooks.close();
    }
}
