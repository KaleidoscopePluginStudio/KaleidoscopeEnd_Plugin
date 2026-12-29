package ict.minesunshineone.end.effect;

import com.destroystokyo.paper.event.entity.EndermanAttackPlayerEvent;
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import ict.minesunshineone.end.EndPlatform;
import ict.minesunshineone.end.plugin.KaleidoscopeEndPlugin;
import net.kaleidoscope.lib.combat.DamageArmorHooks;
import net.kaleidoscope.lib.combat.RangedActors;
import net.kaleidoscope.lib.effect.EffectCategory;
import net.kaleidoscope.lib.effect.EffectService;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import net.kaleidoscope.lib.effect.LivingEffects;
import net.kaleidoscope.lib.effect.TrackedLivingEffect;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class EndEffects extends LivingEffects implements AutoCloseable {
    public static final String VOID = "kaleidoscope_end:void_erosion";
    public static final String MINT = "kaleidoscope_end:mint";
    public static final String DREAM = "kaleidoscope_end:dream";
    private static final Set<String> IDS = Set.of(VOID, MINT, DREAM);

    private final KaleidoscopeEndPlugin owner;
    private final EndPlatform platform;
    private final Set<UUID> voidUsers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> dreamPlayers = ConcurrentHashMap.newKeySet();
    private final TrackedLivingEffect dreamProjection;
    private volatile Runnable dreamSync;
    private volatile Runnable voidSync;

    public EndEffects(KaleidoscopeEndPlugin plugin, EndPlatform platform) {
        super(plugin, plugin.namespace());
        this.owner = plugin;
        this.platform = platform;
        this.dreamProjection = new TrackedLivingEffect(plugin, "dream_motion/tracked_v1");
    }

    @Override
    public void start() {
        this.dreamProjection.start();
        try {
            super.start();
            EffectService.instance().registerReduction(this.plugin, MINT, this::mintMultiplier);
        } catch (RuntimeException | Error failure) {
            this.dreamProjection.close();
            throw failure;
        }
    }

    public void onDreamUsersChanged(Runnable sync) {
        this.dreamSync = sync;
        if (sync != null) {
            sync.run();
        }
    }

    private void syncDreamHook() {
        Runnable sync = this.dreamSync;
        if (sync != null) {
            sync.run();
        }
    }

    public void onVoidUsersChanged(Runnable sync) {
        this.voidSync = sync;
        syncVoidHook();
    }

    private void syncVoidHook() {
        boolean active = !this.voidUsers.isEmpty();
        DamageArmorHooks.instance().setActive(this.plugin, DamageArmorHooks.Stage.ARMOR, active);
        DamageArmorHooks.instance().setActive(this.plugin, DamageArmorHooks.Stage.MAGIC, active);
        Runnable sync = this.voidSync;
        if (sync != null) {
            sync.run();
        }
    }

    @Override
    public void close() {
        this.voidUsers.clear();
        this.dreamPlayers.clear();
        syncVoidHook();
        syncDreamHook();
        this.dreamSync = null;
        this.voidSync = null;
        try {
            this.dreamProjection.close();
        } finally {
            super.close();
        }
    }

    @Override
    protected Set<String> supported() {
        return IDS;
    }

    @Override
    public EffectCategory effectCategory(String id) {
        return IDS.contains(id) ? EffectCategory.BENEFICIAL : EffectCategory.NEUTRAL;
    }

    @Override
    protected int effectColor(String id) {
        return switch (id) {
            case DREAM -> 16777215;
            case VOID -> 4915330;
            case MINT -> 14315734;
            default -> -1;
        };
    }

    @Override
    protected boolean curable(String id) {
        return !VOID.equals(id);
    }

    @Override
    protected void tick(LivingEntity actor, int tick) {
        if (has(actor, DREAM)) {
            actor.setFallDistance(1);
        }
    }

    @Override
    protected void changed(LivingEntity actor) {
        if (has(actor, VOID)) {
            this.voidUsers.add(actor.getUniqueId());
        } else {
            this.voidUsers.remove(actor.getUniqueId());
        }
        syncVoidHook();
        if (actor instanceof Player && has(actor, DREAM)) {
            this.dreamPlayers.add(actor.getUniqueId());
        } else {
            this.dreamPlayers.remove(actor.getUniqueId());
        }
        syncDreamHook();
        if (actor instanceof Player player && Bukkit.isOwnedByCurrentRegion(player)) {
            this.dreamProjection.update(player, has(actor, DREAM));
            if (has(actor, DREAM)) {
                award(player, "dream");
            }
            if (has(actor, VOID)) {
                award(player, "void_erosion");
            }
        }
    }

    private static void award(Player player, String name) {
        Advancement advancement = Bukkit.getAdvancement(new NamespacedKey("kaleidoscope_end", name));
        if (advancement == null) {
            return;
        }
        AdvancementProgress progress = player.getAdvancementProgress(advancement);
        if (!progress.isDone()) {
            progress.awardCriteria(name);
        }
    }

    @Override
    protected void departed(LivingEntity actor) {
        UUID id = actor.getUniqueId();
        if (this.voidUsers.remove(id)) {
            syncVoidHook();
        }
        if (this.dreamPlayers.remove(id)) {
            syncDreamHook();
        }
        if (actor instanceof Player player) {
            this.dreamProjection.departed(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void dreamWorld(PlayerChangedWorldEvent event) {
        rebind(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void dreamRespawn(PlayerPostRespawnEvent event) {
        rebind(event.getPlayer());
    }

    private void rebind(Player actor) {
        SafeScheduler.runEntityOrNow(this.plugin, actor, () -> {
            boolean active = has(actor, DREAM);
            if (active) {
                this.dreamProjection.departed(actor);
            }
            this.dreamProjection.update(actor, active);
        });
    }

    public double dreamVerticalFactor() { return this.owner.parameters().dreamFactor(); }

    public boolean dreamNeeded() {
        return !this.dreamPlayers.isEmpty();
    }

    public boolean dreamActive(UUID actor) {
        return this.dreamPlayers.contains(actor);
    }

    public Set<UUID> dreamPlayers() {
        return this.dreamPlayers;
    }

    public boolean voidNeeded() {
        return !this.voidUsers.isEmpty();
    }

    public boolean voidActive(UUID actor) {
        return voidNeeded() && this.voidUsers.contains(actor);
    }

    @Override
    protected int maximumDuration(String id) {
        int cap = this.owner.parameters().voidMaxTicks();
        return VOID.equals(id) && cap > 0 ? cap : Integer.MAX_VALUE;
    }

    public void reloadLimits() {
        refreshActiveEffects();
    }

    public boolean preventsDeath(UUID actor) {
        return this.owner.parameters().preventDeath() && voidActive(actor);
    }

    public boolean voidMagicDamage(Object source) {
        return this.owner.parameters().bypassResistance() && voidDamage(source);
    }

    public boolean voidDamage(Object source) {
        if (!voidNeeded()) {
            return false;
        }
        Object causing = this.platform.damageCausingEntity(source);
        if (causing != null) {
            UUID causingId = EntityProxy.INSTANCE.getUUID(causing);
            if (!voidActive(causingId)) {
                return false;
            }
            return EntityProxy.INSTANCE.getBukkitEntity(causing) instanceof LivingEntity;
        }
        Object direct = this.platform.damageDirectEntity(source);
        if (direct == null || !(EntityProxy.INSTANCE.getBukkitEntity(direct) instanceof Projectile projectile)) {
            return false;
        }
        LivingEntity owner = RangedActors.foreignOwner(projectile);
        return owner != null && voidActive(owner.getUniqueId());
    }

    public Float voidBypass(Object target, Object source, float damage) {
        return this.owner.parameters().bypassArmor() && voidDamage(source) ? damage : null;
    }

    public Float voidMagicBypass(Object target, Object source, float damage) {
        return voidMagicDamage(source) ? damage : null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void stare(EndermanAttackPlayerEvent event) {
        if (has(event.getPlayer().getUniqueId(), MINT)) {
            event.setCancelled(true);
        }
    }

    private float mintMultiplier(DamageSource source) {
        var policy = this.owner.parameters();
        if (policy.mintMagicOnly()) {
            DamageType type = source.getDamageType();
            if (!type.equals(DamageType.MAGIC) && !type.equals(DamageType.INDIRECT_MAGIC)) return 1f;
        }
        return (float) policy.mintMultiplier();
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        if (event.getEntity() instanceof LivingEntity actor && has(actor, DREAM)
                && !(preventsDeath(actor.getUniqueId()) && actor.getHealth() <= 1) && this.platform.isFallDamage(event.getDamageSource())) {
            event.setCancelled(true);
            return;
        }
        if (!(event.getEntity() instanceof LivingEntity target) || !has(target, MINT)) {
            return;
        }
        DamageSource source = event.getDamageSource();
        float multiplier = EffectService.instance().reduction(target, source, MINT, mintMultiplier(source));
        if (multiplier == 1f) return;
        boolean hasAbsorption = event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION);
        double before = event.getFinalDamage() - (hasAbsorption ? event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION) : 0.0);
        if (!Double.isFinite(before) || before < 0.0) {
            return;
        }
        EndEffectRules.PreDamage after = EndEffectRules.mint(before, target.getAbsorptionAmount(), multiplier);
        EntityDamageEvent.DamageModifier modifier = event.isApplicable(EntityDamageEvent.DamageModifier.MAGIC)
                ? EntityDamageEvent.DamageModifier.MAGIC
                : EntityDamageEvent.DamageModifier.BASE;
        event.setDamage(modifier, event.getDamage(modifier) + after.reduced() - before);
        if (hasAbsorption) {
            event.setDamage(EntityDamageEvent.DamageModifier.ABSORPTION, -after.absorbed());
        }
    }
}
