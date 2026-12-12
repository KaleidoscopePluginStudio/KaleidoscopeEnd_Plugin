package ict.minesunshineone.end.item;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import ict.minesunshineone.end.effect.EndEffects;
import ict.minesunshineone.end.effect.VoidCombatSettings;
import ict.minesunshineone.end.plugin.KaleidoscopeEndPlugin;
import net.kaleidoscope.lib.combat.RangedActors;
import net.kaleidoscope.lib.compat.EquipmentChangeCompat;
import net.kaleidoscope.lib.item.Items;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Equipment snapshots are safe to read when a projectile's owner is on another Folia region. */
public final class VoidEnchantments implements Listener, AutoCloseable {
    private static final NamespacedKey END_DIMENSION = NamespacedKey.minecraft("the_end");

    private record Weapon(int assault, int shot, int echo, boolean dragonKnife, boolean inEnd, DamageSource sonic) { }

    private record Proc(LivingEntity attacker, Location origin, BoundingBox area, double echo,
                        boolean echoTriggered, int sounds, DamageSource sonic) { }

    private record ChunkPos(int x, int z) { }

    private final KaleidoscopeEndPlugin plugin;
    private final VoidCombatSettings combat;
    private final Enchantment assault;
    private final Enchantment shot;
    private final Enchantment echo;
    private final Map<UUID, Weapon> weapons = new ConcurrentHashMap<>();
    private final Map<EntityDamageEvent, Proc> pending = new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> echoing = new ThreadLocal<>();
    private final Listener equipmentListener;
    private volatile boolean closed;

    public VoidEnchantments(KaleidoscopeEndPlugin plugin, VoidCombatSettings combat) {
        this.plugin = plugin;
        this.combat = combat;
        this.assault = enchantment("void_assault");
        this.shot = enchantment("void_shot");
        this.echo = enchantment("void_echo");
        if (this.assault == null || this.shot == null || this.echo == null) {
            plugin.getLogger().warning("Native Void enchantments are not registered yet (install generated enchantment datapack and restart on Paper 1.21.1); void enchantment procs paused.");
        }
        this.equipmentListener = EquipmentChangeCompat.register(plugin, EquipmentSlot.HAND, actor -> {
            if (!this.closed && Bukkit.isOwnedByCurrentRegion(actor)) {
                snapshot(actor);
            }
        });
    }

    private static Enchantment enchantment(String path) {
        return Registry.ENCHANTMENT.get(new NamespacedKey("kaleidoscope_end", path));
    }

    private Weapon snapshot(LivingEntity actor) {
        EntityEquipment equipment = actor.getEquipment();
        ItemStack hand = equipment == null ? null : equipment.getItemInMainHand();
        if (hand == null || hand.isEmpty()) {
            if (!this.weapons.isEmpty()) {
                this.weapons.remove(actor.getUniqueId());
            }
            return null;
        }
        int assaultLevel = this.assault == null ? 0 : hand.getEnchantmentLevel(this.assault);
        int shotLevel = this.shot == null ? 0 : hand.getEnchantmentLevel(this.shot);
        int echoes = this.echo == null ? 0 : hand.getEnchantmentLevel(this.echo);
        boolean dragonKnife = Items.id(hand).equals("kaleidoscope_end:dragon_tooth_knife");
        if (assaultLevel == 0 && shotLevel == 0 && echoes == 0 && !dragonKnife) {
            if (!this.weapons.isEmpty()) {
                this.weapons.remove(actor.getUniqueId());
            }
            return null;
        }
        Weapon previous = this.weapons.get(actor.getUniqueId());
        // CraftDamageSourceBuilder reads the attacker's native handle, so build it only on that entity's region.
        DamageSource sonic = echoes == 0
                ? null
                : (previous != null && previous.sonic != null
                ? previous.sonic
                : DamageSource.builder(DamageType.SONIC_BOOM).withCausingEntity(actor).withDirectEntity(actor).build());
        Weapon value = new Weapon(
                assaultLevel,
                shotLevel,
                echoes,
                dragonKnife,
                actor.getWorld().getKey().equals(END_DIMENSION),
                sonic
        );
        this.weapons.put(actor.getUniqueId(), value);
        return value;
    }

    @EventHandler
    public void added(EntityAddToWorldEvent event) {
        if (!this.closed && event.getEntity() instanceof LivingEntity actor && Bukkit.isOwnedByCurrentRegion(actor)) {
            snapshot(actor);
        }
    }

    @EventHandler
    public void loaded(EntitiesLoadEvent event) {
        if (this.closed) {
            return;
        }
        for (Entity entity : event.getEntities()) {
            if (entity instanceof LivingEntity actor && Bukkit.isOwnedByCurrentRegion(actor)) {
                snapshot(actor);
            }
        }
    }

    @EventHandler
    public void world(PlayerChangedWorldEvent event) {
        if (!this.closed) {
            snapshot(event.getPlayer());
        }
    }

    @EventHandler
    public void removed(EntityRemoveFromWorldEvent event) {
        this.weapons.remove(event.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void incoming(EntityDamageEvent event) {
        if (this.closed || !(event.getEntity() instanceof LivingEntity target)) {
            return;
        }
        LivingEntity attacker = RangedActors.attacker(event.getDamageSource());
        if (attacker == null) {
            return;
        }
        if (this.plugin.effects().has(target.getUniqueId(), EndEffects.VOID) && target.getHealth() <= 1) {
            return;
        }
        Weapon held = Bukkit.isOwnedByCurrentRegion(attacker) ? snapshot(attacker) : this.weapons.get(attacker.getUniqueId());
        if (held == null) {
            return;
        }
        VoidCombatSettings.Settings settings = this.combat.current();
        double damage = event.getDamage();
        int sounds = 0;
        if (held.dragonKnife && (held.inEnd || settings.endMobs().contains(target.getType()))) {
            damage *= 3;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (held.assault > 0 && random.nextFloat() < settings.assaultChance()) {
            damage *= settings.assaultBase() + held.assault;
            sounds++;
        }
        if (held.shot > 0 && event.getDamageSource().getDirectEntity() instanceof Projectile && random.nextFloat() < settings.shotChance()) {
            damage *= settings.shotBase() + held.shot;
            sounds++;
        }
        if (damage != event.getDamage()) {
            event.setDamage(damage);
        }
        boolean echoTriggered = held.echo > 0 && !Boolean.TRUE.equals(this.echoing.get()) && random.nextFloat() < settings.echoChance();
        double extra = echoTriggered ? settings.echoDamage(damage, held.echo) : 0;
        if (echoTriggered || sounds > 0) {
            this.pending.put(event, new Proc(
                    attacker, target.getLocation(), target.getBoundingBox().expand(settings.echoRadius()),
                    extra, echoTriggered, sounds, held.sonic));
        }
    }

    public static double echoDamage(double incoming, int level) {
        return VoidCombatSettings.DEFAULTS.echoDamage(incoming, level);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void finished(EntityDamageEvent event) {
        Proc proc = this.pending.remove(event);
        if (proc == null || this.closed || event.isCancelled()) {
            return;
        }
        if (proc.sounds > 0) {
            proc.attacker.getScheduler().run(this.plugin, task -> {
                if (this.closed) {
                    return;
                }
                for (int i = 0; i < proc.sounds; i++) {
                    proc.attacker.getWorld().playSound(proc.attacker.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 1, 1);
                }
            }, null);
        }
        if (!proc.echoTriggered) {
            return;
        }
        Location origin = proc.origin;
        World world = origin.getWorld();
        world.spawnParticle(Particle.SONIC_BOOM, origin.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
        world.playSound(origin, Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.PLAYERS, 1, 1);
        echo(proc);
    }

    private void echo(Proc proc) {
        World world = proc.origin.getWorld();
        BoundingBox area = proc.area;
        int minX = chunk(area.getMinX());
        int maxX = chunk(area.getMaxX());
        int minZ = chunk(area.getMinZ());
        int maxZ = chunk(area.getMaxZ());
        Set<UUID> hit = ConcurrentHashMap.newKeySet();
        // The source snapshots living entities in this AABB and hurts them before the primary hit commits.
        // An owned native query includes intersecting entities even when their center is outside the AABB.
        if (isAreaOwnedByCurrentRegion(world, minX - 1, minZ - 1, maxX + 1, maxZ + 1)) {
            strike(proc, world.getNearbyEntities(area), hit);
            return;
        }
        // Do not load or mutate foreign chunks from this event. Process the region we already own inline.
        // The neighboring ring lets a carrier whose hitbox spans a chunk edge take part in the query.
        List<LivingEntity> local = new ArrayList<>();
        List<ChunkPos> foreign = new ArrayList<>();
        for (int x = minX - 1; x <= maxX + 1; x++) {
            for (int z = minZ - 1; z <= maxZ + 1; z++) {
                if (!world.isChunkLoaded(x, z)) {
                    continue;
                }
                if (!Bukkit.isOwnedByCurrentRegion(world, x, z)) {
                    foreign.add(new ChunkPos(x, z));
                    continue;
                }
                for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                    if (entity instanceof LivingEntity living
                            && Bukkit.isOwnedByCurrentRegion(living)
                            && area.overlaps(living.getBoundingBox())) {
                        local.add(living);
                    }
                }
            }
        }
        strike(proc, local, hit);
        for (ChunkPos position : foreign) {
            Bukkit.getRegionScheduler().execute(this.plugin, world, position.x, position.z,
                    () -> strikeChunk(proc, world, position.x, position.z, hit));
        }
    }

    private static boolean isAreaOwnedByCurrentRegion(World world, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        for (int x = minChunkX; x <= maxChunkX; x++) {
            for (int z = minChunkZ; z <= maxChunkZ; z++) {
                if (!Bukkit.isOwnedByCurrentRegion(world, x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int chunk(double coordinate) {
        return (int) Math.floor(coordinate / 16);
    }

    private void strikeChunk(Proc proc, World world, int x, int z, Set<UUID> hit) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(world, x, z) || !world.isChunkLoaded(x, z)) {
            return;
        }
        strike(proc, Arrays.asList(world.getChunkAt(x, z).getEntities()), hit);
    }

    private void strike(Proc proc, Iterable<? extends Entity> candidates, Set<UUID> hit) {
        UUID attackerId = proc.attacker.getUniqueId();
        for (Entity entity : candidates) {
            if (this.closed) {
                return;
            }
            if (!(entity instanceof LivingEntity nearby)
                    || !Bukkit.isOwnedByCurrentRegion(nearby)
                    || !nearby.isValid()
                    || nearby.isDead()
                    || nearby.getWorld() != proc.origin.getWorld()
                    || nearby.getUniqueId().equals(attackerId)
                    || !proc.area.overlaps(nearby.getBoundingBox())
                    || !hit.add(nearby.getUniqueId())) {
                continue;
            }
            boolean previous = Boolean.TRUE.equals(this.echoing.get());
            this.echoing.set(Boolean.TRUE);
            try {
                nearby.damage(proc.echo, proc.sonic);
            } finally {
                if (previous) {
                    this.echoing.set(Boolean.TRUE);
                } else {
                    this.echoing.remove();
                }
            }
        }
    }

    @Override
    public void close() {
        this.closed = true;
        EquipmentChangeCompat.unregister(this.equipmentListener);
        HandlerList.unregisterAll(this);
        this.weapons.clear();
        this.pending.clear();
        this.echoing.remove();
    }
}
