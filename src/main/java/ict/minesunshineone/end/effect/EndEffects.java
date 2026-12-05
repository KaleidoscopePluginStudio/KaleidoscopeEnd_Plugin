package ict.minesunshineone.end.effect;

import ict.minesunshineone.addons.effect.LivingEffects;
import ict.minesunshineone.kaleidoscope.effect.TrackedLivingEffect;
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import ict.minesunshineone.end.plugin.KaleidoscopeEndPlugin;
import ict.minesunshineone.addons.util.RangedActors;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import java.lang.invoke.*;
import com.destroystokyo.paper.event.entity.EndermanAttackPlayerEvent;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageEvent;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class EndEffects extends LivingEffects {
    private static final MethodHandle CAUSING=damageEntity("getEntity"),DIRECT=damageEntity("getDirectEntity");
    private static MethodHandle damageEntity(String method){try{return MethodHandles.publicLookup().findVirtual(Class.forName("net.minecraft.world.damagesource.DamageSource"),method,MethodType.methodType(Class.forName("net.minecraft.world.entity.Entity"))).asType(MethodType.methodType(Object.class,Object.class));}catch(ReflectiveOperationException error){throw new IllegalStateException("Native void damage source bindings changed",error);}}
    public static final String VOID = "kaleidoscope_end:void_erosion", MINT = "kaleidoscope_end:mint", DREAM = "kaleidoscope_end:dream";
    private final Set<UUID> voidUsers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> dreamPlayers = ConcurrentHashMap.newKeySet();
    private final DreamNativeAccess dream;
    private final TrackedLivingEffect dreamProjection;
    public EndEffects(KaleidoscopeEndPlugin plugin) { super(plugin, plugin.namespace()); dream = new DreamNativeAccess(this); dreamProjection = new TrackedLivingEffect(plugin, "dream_motion/tracked_v1"); }
    @Override public void start() {
        dreamProjection.start();
        try { super.start(); } catch (RuntimeException | Error failure) { dreamProjection.close(); throw failure; }
    }
    @Override public void close() { try { dreamProjection.close(); } finally { super.close(); } }
    @Override protected Set<String> supported() { return Set.of(VOID, MINT, DREAM); }
    @Override public String category(String id) { return supported().contains(id) ? "beneficial" : "unknown"; }
    @Override protected int effectColor(String id) { return switch (id) { case DREAM -> 16777215; case VOID -> 4915330; case MINT -> 14315734; default -> -1; }; }
    @Override protected boolean curable(String id) { return !id.equals(VOID); }
    @Override protected void tick(LivingEntity actor, int tick) { if (has(actor, DREAM)) actor.setFallDistance(1); }
    @Override protected void changed(LivingEntity actor) {
        if (has(actor, VOID)) voidUsers.add(actor.getUniqueId()); else voidUsers.remove(actor.getUniqueId());
        if (actor instanceof org.bukkit.entity.Player && has(actor, DREAM)) dreamPlayers.add(actor.getUniqueId()); else dreamPlayers.remove(actor.getUniqueId());
        if(actor instanceof org.bukkit.entity.Player player&&org.bukkit.Bukkit.isOwnedByCurrentRegion(player)){
            dreamProjection.update(player,has(actor,DREAM));
            if(has(actor,DREAM))award(player,"dream");
            if(has(actor,VOID))award(player,"void_erosion");
        }
    }
    private static void award(org.bukkit.entity.Player player,String name){
        var advancement=org.bukkit.Bukkit.getAdvancement(new org.bukkit.NamespacedKey("kaleidoscope_end",name));
        if(advancement==null)return;
        var progress=player.getAdvancementProgress(advancement);
        if(!progress.isDone())progress.awardCriteria(name);
    }
    @Override protected void departed(LivingEntity actor) {
        voidUsers.remove(actor.getUniqueId()); dreamPlayers.remove(actor.getUniqueId());
        if(actor instanceof org.bukkit.entity.Player player) dreamProjection.departed(player);
    }
    @EventHandler(priority = EventPriority.MONITOR) public void dreamWorld(PlayerChangedWorldEvent event) { rebind(event.getPlayer()); }
    @EventHandler(priority = EventPriority.MONITOR) public void dreamRespawn(PlayerPostRespawnEvent event) { rebind(event.getPlayer()); }
    private void rebind(org.bukkit.entity.Player actor) {
        dreamProjection.departed(actor);
        dreamProjection.update(actor,has(actor,DREAM));
    }
    public boolean dreamNeeded() { return !dreamPlayers.isEmpty(); }
    public boolean dreamActive(UUID actor) { return dreamPlayers.contains(actor); }
    public Object dreamOverride(Object actor, Object[] call) { return dream.override(actor, call); }
    public boolean voidNeeded() { return !voidUsers.isEmpty(); }
    public boolean voidActive(UUID actor) { return voidUsers.contains(actor); }
    public boolean voidDamage(Object source){try{
        Object causing=(Object)CAUSING.invokeExact(source);
        if(causing!=null&&EntityProxy.INSTANCE.getBukkitEntity(causing) instanceof LivingEntity living)return voidActive(living.getUniqueId());
        Object direct=(Object)DIRECT.invokeExact(source);
        if(direct==null||causing!=null&&causing!=direct||!(EntityProxy.INSTANCE.getBukkitEntity(direct) instanceof org.bukkit.entity.Projectile projectile))return false;
        LivingEntity owner=RangedActors.foreignOwner(projectile);return owner!=null&&voidActive(owner.getUniqueId());
    }catch(Throwable error){throw new IllegalStateException("Cannot resolve void-erosion damage owner",error);}}
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void stare(EndermanAttackPlayerEvent event) {
        if (has(event.getPlayer().getUniqueId(), MINT)) event.setCancelled(true);
    }
    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        if (event.getEntity() instanceof LivingEntity actor && has(actor, DREAM)
                && !(has(actor, VOID) && actor.getHealth() <= 1) && dream.fall(event.getDamageSource())) { event.setCancelled(true); return; }
        if (!(event.getEntity() instanceof LivingEntity target) || !has(target, MINT)
                || !event.isApplicable(EntityDamageEvent.DamageModifier.MAGIC)
                || !event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION)) return;
        double before = event.getFinalDamage() - event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION);
        var after = EndEffectRules.mint(before, target.getAbsorptionAmount());
        event.setDamage(EntityDamageEvent.DamageModifier.MAGIC, event.getDamage(EntityDamageEvent.DamageModifier.MAGIC) + after.reduced() - before);
        event.setDamage(EntityDamageEvent.DamageModifier.ABSORPTION, -after.absorbed());
    }
}
