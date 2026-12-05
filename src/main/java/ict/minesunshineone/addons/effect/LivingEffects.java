package ict.minesunshineone.addons.effect;

import org.bukkit.plugin.java.JavaPlugin;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.*;
import org.bukkit.persistence.PersistentDataType;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;

public abstract class LivingEffects implements Listener {
    // Keep the offset inside Integer's guaranteed cache while retaining an exact per-tick persisted value.
    static final int CHECKPOINT_TICKS = 128;
    protected final JavaPlugin plugin;
    private final NamespacedKey dataKey;
    private final NamespacedKey elapsedKey;
    private final EffectHud hud;
    private ict.minesunshineone.kaleidoscope.effect.NativeEffectParticles particles;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Set<String> unsupported = ConcurrentHashMap.newKeySet();

    private static final class Session {
        final LivingEntity player;
        final EffectClock clock;
        volatile Map<String, Integer> active;
        ScheduledTask task;
        int ticks;
        int elapsed;
        Session(LivingEntity player, EffectClock clock) { this.player = player; this.clock = clock; this.active = clock.active(); }
    }

    protected LivingEffects(JavaPlugin plugin, String namespace) {
        this(plugin, new NamespacedKey(namespace, "active_effects"));
    }

    protected LivingEffects(JavaPlugin plugin, NamespacedKey key) {
        this.plugin = plugin;
        this.dataKey = key;
        this.elapsedKey = new NamespacedKey(key.getNamespace(), key.getKey() + "_elapsed");
        this.hud = new EffectHud(plugin, key.getNamespace());
    }

    protected abstract Set<String> supported();
    public Set<String> supportedIds() { return supported(); }
    public String category(String id) { return "unknown"; }
    protected abstract void changed(LivingEntity player);
    protected abstract void tick(LivingEntity player, int tick);
    protected void ended(LivingEntity player, String id, boolean expired) { }
    protected boolean instant(String id) { return false; }
    protected void performInstant(LivingEntity player, String id, int amplifier) { }
    protected boolean curable(String id) { return true; }
    protected void departed(LivingEntity player) { }
    protected void restored(LivingEntity player) { }
    protected void loaded(LivingEntity entity) { }
    protected void beforeRestore(LivingEntity entity) { }
    protected boolean hasSavedEffects(LivingEntity entity) { return entity.getPersistentDataContainer().has(dataKey); }
    protected void added(LivingEntity player, String id, boolean first) { }
    protected int effectColor(String id) { return -1; }
    public String ownerName() { return plugin.getName(); }
    private void refreshHud(LivingEntity actor) { if (actor instanceof Player player) hud.update(player, this); }
    private void project(LivingEntity actor) {
        refreshHud(actor);
        if (particles == null) return;
        var session = sessions.get(actor.getUniqueId()); var colors = new ArrayList<Integer>();
        if (plugin.isEnabled() && session != null && session.player == actor)
            for (String id : session.active.keySet()) { int color = effectColor(id); if (color >= 0) colors.add(color); }
        particles.update(actor, colors);
    }

    public void start() {
        if (supported().stream().anyMatch(id -> effectColor(id) >= 0)) particles = new ict.minesunshineone.kaleidoscope.effect.NativeEffectParticles(plugin);
        CEEffectFunctions.register(this);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (Player player : Bukkit.getOnlinePlayers()) player.getScheduler().run(plugin, task -> restore(player), null);
        for (World world : Bukkit.getWorlds()) for (Chunk chunk : world.getLoadedChunks()) {
            int x = chunk.getX(), z = chunk.getZ();
            Bukkit.getRegionScheduler().execute(plugin, world, x, z, () -> {
                if (!world.isChunkLoaded(x, z)) return;
                for (Entity entity : world.getChunkAt(x, z).getEntities()) if (entity instanceof LivingEntity living && !(living instanceof Player)
                        && Bukkit.isOwnedByCurrentRegion(living)) {
                    loaded(living);
                    if (hasSavedEffects(living)) restore(living);
                }
            });
        }
    }

    public boolean apply(LivingEntity player, String id, int ticks, int amplifier) {
        if (!plugin.isEnabled()) return false;
        if (!supported().contains(id)) {
            if (unsupported.add(id)) plugin.getLogger().warning("Effect has no server implementation: " + id);
            return false;
        }
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            player.getScheduler().run(plugin, task -> apply(player, id, ticks, amplifier), null);
            return true;
        }
        if (instant(id)) { performInstant(player, id, amplifier); return true; }
        if (!sessions.containsKey(player.getUniqueId())) beforeRestore(player);
        if (!sessions.containsKey(player.getUniqueId()) && player.getPersistentDataContainer().has(dataKey)) {
            String stored = player.getPersistentDataContainer().get(dataKey, PersistentDataType.STRING);
            if (stored == null || stored.length() > 32768) throw new IllegalArgumentException("Invalid saved custom effects; new application refused");
            decodeSaved(stored, storedElapsed(player)); restore(player);
        }
        Session session = sessions.computeIfAbsent(player.getUniqueId(), uuid -> new Session(player, new EffectClock()));
        boolean first = !session.active.containsKey(id);
        session.clock.add(id, ticks, amplifier);
        publish(session);
        added(player, id, first);
        save(session);
        schedule(session);
        refreshHud(player);
        return true;
    }

    public boolean has(UUID uuid, String id) {
        Session session = sessions.get(uuid);
        return session != null && session.active.containsKey(id);
    }
    public Map<String, Integer> durations(LivingEntity actor) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) throw new IllegalStateException("Effect durations require the entity region");
        Session session = sessions.get(actor.getUniqueId()); return session == null ? Map.of() : session.clock.durations();
    }
    protected int remainingTicks(LivingEntity actor, String id) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) throw new IllegalStateException("Effect durations require the entity region");
        Session session = sessions.get(actor.getUniqueId()); return session == null ? 0 : session.clock.remaining(id);
    }
    public void boostNew(LivingEntity actor, Map<String, Integer> before) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) throw new IllegalStateException("Effect changes require the entity region");
        Session session = sessions.get(actor.getUniqueId()); if (session == null) return;
        session.clock.boostNew(before); save(session); refreshHud(actor);
    }

    protected boolean has(LivingEntity player, String id) { return has(player.getUniqueId(), id); }
    protected int amplifier(LivingEntity player, String id) {
        Session session = sessions.get(player.getUniqueId());
        return session == null ? -1 : session.active.getOrDefault(id, -1);
    }

    public void remove(LivingEntity player, String id) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            player.getScheduler().run(plugin, task -> remove(player, id), null); return;
        }
        Session session = sessions.get(player.getUniqueId());
        if (session == null || !session.active.containsKey(id)) return;
        session.clock.remove(id);
        ended(player, id, false);
        publish(session);
        save(session);
    }

    protected void spend(LivingEntity player, String id, int ticks) {
        Session session = sessions.get(player.getUniqueId());
        if (session == null) return;
        session.clock.spend(id, ticks);
        publish(session);
        save(session);
    }

    protected void heal(LivingEntity player, double amount) {
        if (player.isDead() || amount <= 0) return;
        EntityRegainHealthEvent event = new EntityRegainHealthEvent(player, amount, EntityRegainHealthEvent.RegainReason.MAGIC);
        if (event.callEvent() && Bukkit.isOwnedByCurrentRegion(player) && player.isValid() && !player.isDead()
                && Double.isFinite(event.getAmount()) && event.getAmount() > 0)
            player.setHealth(Math.min(player.getAttribute(Attribute.MAX_HEALTH).getValue(), player.getHealth() + event.getAmount()));
    }

    private void schedule(Session session) {
        if (session.task != null) return;
        session.task = session.player.getScheduler().runAtFixedRate(plugin, task -> {
            if (session.clock.isEmpty()) {
                task.cancel();
                sessions.remove(session.player.getUniqueId(), session);
                return;
            }
            tick(session.player, ++session.ticks);
            if (sessions.get(session.player.getUniqueId()) != session) return;
            Set<String> expired = session.clock.tick();
            session.elapsed++;
            publish(session);
            if (session.ticks % 20 == 0) refreshHud(session.player);
            for (String id : expired) ended(session.player, id, true);
            if (sessions.get(session.player.getUniqueId()) != session) return;
            // Mutations and bounded checkpoints write full strings; ordinary ticks only update the small offset.
            if (session.clock.isEmpty() || session.elapsed >= CHECKPOINT_TICKS) save(session);
            else session.player.getPersistentDataContainer().set(elapsedKey, PersistentDataType.INTEGER, session.elapsed);
        }, () -> { if (sessions.remove(session.player.getUniqueId(), session) && session.player instanceof Player player) hud.remove(player); }, 1, 1);
    }

    private void publish(Session session) {
        Map<String, Integer> active = session.clock.active();
        if (session.active == active) return;
        boolean changed = !session.active.equals(active); session.active = active;
        if (changed) { changed(session.player); project(session.player); }
    }

    private void save(Session session) {
        if (session.clock.isEmpty()) session.player.getPersistentDataContainer().remove(dataKey);
        else session.player.getPersistentDataContainer().set(dataKey, PersistentDataType.STRING, "v2|" + session.clock.encode());
        session.elapsed = 0; session.player.getPersistentDataContainer().remove(elapsedKey);
    }

    private int storedElapsed(LivingEntity actor) {
        var pdc = actor.getPersistentDataContainer(); Integer elapsed = pdc.get(elapsedKey, PersistentDataType.INTEGER);
        if (elapsed == null && pdc.has(elapsedKey) || elapsed != null && elapsed < 0) throw new IllegalArgumentException("Invalid saved effect tick offset");
        return elapsed == null ? 0 : elapsed;
    }
    static EffectClock decodeSaved(String payload, int elapsed) {
        if (elapsed != 0 && !payload.startsWith("v2|")) throw new IllegalArgumentException("Tick offset without a versioned effect checkpoint");
        return EffectClock.decode(payload, elapsed);
    }

    private void restore(LivingEntity player) {
        Session existing = sessions.get(player.getUniqueId());
        if (existing != null && existing.player == player) return;
        if (existing != null) {
            sessions.remove(player.getUniqueId(), existing);
            if (existing.task != null) existing.task.cancel();
        }
        try {
            beforeRestore(player);
            String stored = player.getPersistentDataContainer().getOrDefault(dataKey, PersistentDataType.STRING, "");
            if (stored.length() > 32768) throw new IllegalArgumentException("Oversized saved custom effects");
            EffectClock clock = decodeSaved(stored, storedElapsed(player));
            for (String id : clock.active().keySet()) if (!supported().contains(id)) clock.remove(id);
            if (!clock.isEmpty()) {
                Session session = new Session(player, clock);
                Session previous = sessions.put(player.getUniqueId(), session);
                if (previous != null && previous.task != null) previous.task.cancel();
                save(session);
                schedule(session);
            }
            changed(player);
            restored(player);
            project(player);
        } catch (IllegalArgumentException error) {
            plugin.getLogger().warning("Cannot restore custom effects for " + player.getUniqueId() + ": " + error.getMessage());
            changed(player);
        }
    }

    @EventHandler public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player)) {
            // Native transfers finish before the next entity task; restore status before callers can use the new handle.
            if (Bukkit.isOwnedByCurrentRegion(living) && hasSavedEffects(living)) restore(living);
            living.getScheduler().run(plugin, task -> {
                loaded(living);
                if (hasSavedEffects(living)) restore(living);
            }, null);
        }
    }

    @EventHandler public void unloading(EntitiesUnloadEvent event) {
        for (Entity entity : event.getEntities()) if (entity instanceof LivingEntity living && !(living instanceof Player)) detach(living);
    }

    @EventHandler public void removed(EntityRemoveFromWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player)) detach(living);
    }

    private void detach(LivingEntity entity) {
        if (particles != null) particles.remove(entity);
        Session session = sessions.get(entity.getUniqueId());
        if (session != null && session.player == entity && sessions.remove(entity.getUniqueId(), session)) {
            if (Bukkit.isOwnedByCurrentRegion(entity)) save(session);
            if (session.task != null) session.task.cancel();
        }
        if (!sessions.containsKey(entity.getUniqueId())) departed(entity);
        if (entity instanceof Player player) hud.remove(player);
    }

    @EventHandler public void join(PlayerJoinEvent event) { event.getPlayer().getScheduler().run(plugin, task -> restore(event.getPlayer()), null); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        detach(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(EntityDeathEvent event) {
        Session session = sessions.remove(event.getEntity().getUniqueId());
        if (session == null) return;
        if (session.task != null) session.task.cancel();
        session.active = Map.of();
        event.getEntity().getPersistentDataContainer().remove(dataKey);
        event.getEntity().getPersistentDataContainer().remove(elapsedKey);
        changed(event.getEntity());
        project(event.getEntity());
        if (event.getEntity() instanceof Player player) hud.remove(player);
    }

    public void cure(LivingEntity entity) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            entity.getScheduler().run(plugin, task -> cure(entity), null); return;
        }
        Session session = sessions.get(entity.getUniqueId());
        if (session != null) for (String id : session.active.keySet()) if (curable(id)) remove(entity, id);
    }

    protected void attribute(LivingEntity player, Attribute attribute, String name, double value) {
        attribute(player, attribute, name, value, AttributeModifier.Operation.ADD_NUMBER);
    }

    protected void attribute(LivingEntity player, Attribute attribute, String name, double value, AttributeModifier.Operation operation) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) return;
        NamespacedKey key = new NamespacedKey(dataKey.getNamespace(), name);
        AttributeModifier old = instance.getModifier(key);
        if (old != null && old.getAmount() == value && old.getOperation() == operation) return;
        if (old != null) instance.removeModifier(old);
        if (value != 0) instance.addTransientModifier(new AttributeModifier(key, value, operation));
    }

    /** Visit loaded chunks on their own regions, then operate only on entities owned by that callback. */
    protected void nearby(Location origin, double radius, Consumer<Entity> action) {
        World world = origin.getWorld();
        for (int cx = (int) Math.floor((origin.getX() - radius) / 16); cx <= Math.floor((origin.getX() + radius) / 16); cx++) {
            for (int cz = (int) Math.floor((origin.getZ() - radius) / 16); cz <= Math.floor((origin.getZ() + radius) / 16); cz++) {
                int x = cx, z = cz;
                if (!world.isChunkLoaded(x, z)) continue;
                Bukkit.getRegionScheduler().execute(plugin, world, x, z, () -> {
                    if (!world.isChunkLoaded(x, z)) return;
                    for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                        if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid()) continue;
                        Location position = entity.getLocation();
                        if (Math.abs(position.getX() - origin.getX()) <= radius && Math.abs(position.getY() - origin.getY()) <= radius
                                && Math.abs(position.getZ() - origin.getZ()) <= radius) action.accept(entity);
                    }
                });
            }
        }
    }

    public void close() {
        hud.close();
        if (particles != null) particles.close();
        org.bukkit.plugin.Plugin owner = Bukkit.getPluginManager().getPlugin("CraftEngine");
        for (Session session : sessions.values()) {
            if (session.task != null) session.task.cancel();
            Runnable finish = () -> {
                save(session); sessions.remove(session.player.getUniqueId(), session);
                changed(session.player);
            };
            if (Bukkit.isOwnedByCurrentRegion(session.player)) finish.run();
            else if (owner != null && owner.isEnabled()) session.player.getScheduler().run(owner, task -> finish.run(), null);
        }
    }
}
