package ict.minesunshineone.end.entity;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import ict.minesunshineone.end.EndPlatform;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kaleidoscope.lib.effect.EffectEntities;
import net.kaleidoscope.lib.item.Items;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Endermite;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import net.kaleidoscope.lib.plugin.AddonPlugin;

import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Only in-love mites tick; primitive PDC values preserve the two fields saved by the source. */
public final class EndermiteFarming implements Listener, AutoCloseable {
    private static final NamespacedKey FED = new NamespacedKey("kaleidoscope_end", "endermite_fed");
    private static final NamespacedKey LOVE = new NamespacedKey("kaleidoscope_end", "endermite_in_love");
    private static final GoalKey<Endermite> LOCK = GoalKey.of(Endermite.class, new NamespacedKey("kaleidoscope_end", "breed_movement"));
    private static final long MIGRATION_TTL_NANOS = TimeUnit.SECONDS.toNanos(30);

    private final AddonPlugin plugin;
    private final EndPlatform platform;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private volatile boolean closed;

    static final class SearchCooldown {
        private static final int INTERVAL = 10;
        private int remaining;

        boolean tick() {
            if (this.remaining > 0) {
                this.remaining--;
                return false;
            }
            this.remaining = INTERVAL - 1;
            return true;
        }
    }

    private final class State implements Goal<Endermite> {
        final Endermite mob;
        final Object raw;
        final World world;
        Object temptation;
        ScheduledTask task;
        int love;
        int time;
        final SearchCooldown search = new SearchCooldown();
        int removedAge;
        long ready;
        volatile boolean migrating;
        volatile long migratingSince;
        State partner;
        ItemStack food = ItemStack.of(Material.AMETHYST_SHARD);

        State(Endermite mob, Object raw) {
            this.mob = mob;
            this.raw = raw;
            this.world = mob.getWorld();
            this.love = Math.max(0, Math.min(600, mob.getPersistentDataContainer().getOrDefault(LOVE, PersistentDataType.INTEGER, 0)));
        }

        @Override
        public boolean shouldActivate() {
            return !EndermiteFarming.this.closed && this.love > 0;
        }

        @Override
        public GoalKey<Endermite> getKey() {
            return LOCK;
        }

        @Override
        public EnumSet<GoalType> getTypes() {
            return EnumSet.of(GoalType.MOVE, GoalType.LOOK);
        }

        void save() {
            this.mob.getPersistentDataContainer().set(LOVE, PersistentDataType.INTEGER, this.love);
        }
    }

    public EndermiteFarming(AddonPlugin plugin, EndPlatform platform) {
        this.plugin = plugin;
        this.platform = platform;
    }

    @EventHandler
    public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof Endermite mob) {
            attach(mob);
        }
    }

    @EventHandler
    public void loaded(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Endermite mob) {
                attach(mob);
            }
        }
    }

    @EventHandler
    public void removed(EntityRemoveFromWorldEvent event) {
        if (!(event.getEntity() instanceof Endermite mob)) {
            return;
        }
        State state = this.states.get(mob.getUniqueId());
        if (state == null || state.raw != BukkitAdaptor.adapt(mob).minecraftEntity()) {
            return;
        }
        if (state.task != null) {
            state.task.cancel();
            state.task = null;
        }
        if (state.love > 0 && Bukkit.isOwnedByCurrentRegion(mob)) {
            state.save();
        }
        if (this.platform.isChangedDimensionRemoval(mob)) {
            state.removedAge = mob.getTicksLived();
            state.partner = null;
            state.migratingSince = System.nanoTime();
            state.migrating = true;
            UUID mobId = mob.getUniqueId();
            if (!this.closed && this.plugin.isEnabled()) {
                Bukkit.getAsyncScheduler().runDelayed(this.plugin, task -> this.states.remove(mobId, state), 30, TimeUnit.SECONDS);
            }
        } else {
            this.states.remove(mob.getUniqueId(), state);
        }
    }

    private void pruneExpiredMigrations() {
        if (this.states.size() <= 64) {
            return;
        }
        long now = System.nanoTime();
        this.states.entrySet().removeIf(entry -> {
            State value = entry.getValue();
            return value.migrating && (now - value.migratingSince) > MIGRATION_TTL_NANOS;
        });
    }

    private State attach(Endermite mob) {
        if (this.closed || !Bukkit.isOwnedByCurrentRegion(mob)) {
            return null;
        }
        pruneExpiredMigrations();
        Object raw = BukkitAdaptor.adapt(mob).minecraftEntity();
        State state = this.states.compute(mob.getUniqueId(), (id, old) -> {
            if (this.closed) {
                return null;
            }
            if (old != null && old.raw == raw) {
                return old;
            }
            State next = new State(mob, raw);
            // Folia copies native entities on same-world transfers; source transient progress must survive those copies only.
            if (old != null && old.migrating && old.world == next.world
                    && (System.nanoTime() - old.migratingSince) <= MIGRATION_TTL_NANOS) {
                next.time = old.time;
                next.search.remaining = old.search.remaining;
                next.ready = (long) mob.getTicksLived() + Math.max(0, old.ready - old.removedAge);
                next.food = old.food.clone();
            }
            return next;
        });
        if (state == null) {
            return null;
        }
        if (state.temptation == null) {
            state.temptation = this.platform.attachEndermiteTemptGoal(mob, () -> !this.closed && state.love == 0 && feedingEnabled());
            Bukkit.getMobGoals().addGoal(mob, 1, state);
            if (state.love > 0) {
                start(state);
            }
        }
        return state;
    }

    private boolean feedingEnabled() {
        return plugin.features().enabled("endermite-feeding");
    }

    private static boolean canCompleteFeeding(Player actor, Endermite mob, EquipmentSlot slot, ItemStack before) {
        if (!Bukkit.isOwnedByCurrentRegion(mob) || !mob.isValid() || mob.isDead()) {
            return false;
        }
        if (!Bukkit.isOwnedByCurrentRegion(actor) || actor.isDead() || actor.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        return actor.getWorld() == mob.getWorld()
                && actor.getLocation().distanceSquared(mob.getLocation()) <= 64
                && before.equals(actor.getInventory().getItem(slot));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void feed(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Endermite mob) || !feedingEnabled()
                || !Bukkit.isOwnedByCurrentRegion(mob)
                || !Bukkit.isOwnedByCurrentRegion(event.getPlayer())) {
            return;
        }
        Player actor = event.getPlayer();
        EquipmentSlot slot = event.getHand();
        ItemStack before = actor.getInventory().getItem(slot).clone();
        if (actor.getGameMode() == GameMode.SPECTATOR || !Items.id(before).equals("minecraft:amethyst_shard")) {
            return;
        }
        State state = attach(mob);
        if (state == null || state.love > 0) {
            return;
        }
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, mob.getLocation())) {
            return;
        }
        if (!feedingEnabled() || !canCompleteFeeding(actor, mob, slot, before)) {
            return;
        }
        if (mob.getTicksLived() >= state.ready) {
            state.love = 600;
            state.search.remaining = 0;
            state.food = before.clone();
            state.food.setAmount(1);
            mob.getPersistentDataContainer().set(FED, PersistentDataType.BYTE, (byte) 1);
            mob.setRemoveWhenFarAway(false);
            state.save();
            hearts(mob, 7);
            start(state);
        }
        // Source survival feeding still spends a shard/clears retaliation while breeding is cooling down.
        if (actor.getGameMode() != GameMode.CREATIVE) {
            before.setAmount(before.getAmount() - 1);
            actor.getInventory().setItem(slot, before);
            mob.setTarget(null);
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void target(EntityTargetLivingEntityEvent event) {
        if (event.getEntity() instanceof Endermite mob
                && Bukkit.isOwnedByCurrentRegion(mob)
                && event.getTarget() instanceof Player
                && event.getReason() == EntityTargetEvent.TargetReason.CLOSEST_PLAYER
                && mob.getPersistentDataContainer().getOrDefault(FED, PersistentDataType.BYTE, (byte) 0) == 1) {
            event.setCancelled(true);
        }
    }

    private void start(State state) {
        if (state.task != null) {
            return;
        }
        UUID id = state.mob.getUniqueId();
        state.task = state.mob.getScheduler().runAtFixedRate(this.plugin, task -> {
            if (this.closed || this.states.get(id) != state || state.migrating
                    || !Bukkit.isOwnedByCurrentRegion(state.mob) || !state.mob.isValid()
                    || state.mob.isDead() || state.love <= 0) {
                task.cancel();
                state.task = null;
                return;
            }
            tick(state);
        }, () -> {
            this.states.remove(id, state);
            state.task = null;
        }, 1, 1);
    }

    private boolean isValidPartner(State state, State other) {
        if (other == null || other == state || other.migrating || !Bukkit.isOwnedByCurrentRegion(other.mob)
                || this.states.get(other.mob.getUniqueId()) != other || other.love <= 0
                || !other.mob.isValid() || other.mob.isDead()) {
            return false;
        }
        return other.mob.getWorld() == state.mob.getWorld()
                && state.mob.getBoundingBox().expand(8).overlaps(other.mob.getBoundingBox());
    }

    private State findPartner(State state) {
        var area = state.mob.getBoundingBox().expand(8);
        for (Endermite other : EffectEntities.nearbyOwned(state.mob, area, Endermite.class)) {
            State candidate = this.states.get(other.getUniqueId());
            if (candidate != null && candidate.mob == other && isValidPartner(state, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private void tick(State state) {
        // Advance even when there is no partner; losing a partner must not bypass the cooldown.
        boolean refresh = state.search.tick();
        if (!isValidPartner(state, state.partner)) {
            state.partner = refresh ? findPartner(state) : null;
        }
        if (state.partner != null) {
            State other = state.partner;
            double distance = state.mob.getLocation().distanceSquared(other.mob.getLocation());
            if (distance >= 9 && (refresh || !state.mob.getPathfinder().hasPath())) {
                state.mob.getPathfinder().moveTo(other.mob, 1);
            }
            state.mob.lookAt(other.mob, 30, 30);
            state.time++;
            if (state.time >= 60 && distance < 9) {
                breed(state, other);
                return;
            }
        }
        state.love--;
        if (state.love % 10 == 0) {
            hearts(state.mob, 1);
        }
        if (state.love % 20 == 0 || state.love == 0) {
            state.save();
        }
        if (state.love == 0) {
            state.task.cancel();
            state.task = null;
            state.partner = null;
        }
    }

    private static void endLove(State state) {
        state.love = 0;
        state.time = 0;
        state.partner = null;
        state.ready = (long) state.mob.getTicksLived() + 6000;
        state.save();
        if (state.task != null) {
            state.task.cancel();
            state.task = null;
        }
    }

    private void breed(State mother, State father) {
        Location at = mother.mob.getLocation();
        endLove(mother);
        endLove(father);
        int[] xp = {0};
        Endermite child = at.getWorld().spawn(at, Endermite.class, CreatureSpawnEvent.SpawnReason.BREEDING, baby -> {
            baby.setRemoveWhenFarAway(true);
            EntityBreedEvent event = new EntityBreedEvent(baby, mother.mob, father.mob, null, mother.food.clone(), 0);
            event.callEvent();
            xp[0] = Math.max(0, event.getExperience());
            if (event.isCancelled()
                    || !Bukkit.isOwnedByCurrentRegion(mother.mob)
                    || !Bukkit.isOwnedByCurrentRegion(father.mob)
                    || !mother.mob.isValid()
                    || !father.mob.isValid()) {
                baby.remove();
            }
        });
        if (child.isValid() && xp[0] > 0) {
            at.getWorld().spawn(at, ExperienceOrb.class, orb -> orb.setExperience(xp[0]));
        }
    }

    private static void hearts(Endermite mob, int amount) {
        mob.getWorld().spawnParticle(Particle.HEART, mob.getLocation().add(0, 0.5, 0), amount, 0.4, 0.3, 0.4, 0.02);
    }

    private void removeGoals(State state) {
        if (Bukkit.isOwnedByCurrentRegion(state.mob)
                && state.mob.isValid()
                && BukkitAdaptor.adapt(state.mob).minecraftEntity() == state.raw) {
            this.platform.removeEndermiteTemptGoal(state.mob, state.temptation);
            Bukkit.getMobGoals().removeGoal(state.mob, state);
        }
    }

    @Override
    public void close() {
        this.closed = true;
        Plugin host = Bukkit.getPluginManager().getPlugin("CraftEngine");
        for (State state : this.states.values()) {
            if (state.task != null) {
                state.task.cancel();
            }
            if (Bukkit.isOwnedByCurrentRegion(state.mob) && state.love > 0 && state.mob.isValid()) {
                state.save();
            }
            if (Bukkit.isStopping()) {
                continue;
            }
            if (Bukkit.isOwnedByCurrentRegion(state.mob)) {
                removeGoals(state);
            } else if (host != null && host.isEnabled()) {
                state.mob.getScheduler().run(host, task -> removeGoals(state), null);
            }
        }
        this.states.clear();
    }
}
