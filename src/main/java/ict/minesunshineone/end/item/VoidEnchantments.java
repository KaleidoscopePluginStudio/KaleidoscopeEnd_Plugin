package ict.minesunshineone.end.item;

import ict.minesunshineone.addons.util.SourceItems;
import ict.minesunshineone.end.plugin.KaleidoscopeEndPlugin;
import ict.minesunshineone.end.effect.EndEffects;
import ict.minesunshineone.end.effect.VoidCombatSettings;
import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import org.bukkit.*;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.util.BoundingBox;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Equipment snapshots are safe to read when a projectile's owner is on another Folia region. */
public final class VoidEnchantments implements Listener,AutoCloseable {
    private static final NamespacedKey END_DIMENSION=NamespacedKey.minecraft("the_end");
    private record Weapon(int assault,int shot,int echo,boolean dragonKnife,boolean inEnd,DamageSource sonic){}
    private record Proc(LivingEntity attacker,Location origin,BoundingBox area,double echo,boolean echoTriggered,int sounds,DamageSource sonic){}
    private final KaleidoscopeEndPlugin plugin;
    private final VoidCombatSettings combat;
    private final Enchantment assault=enchantment("void_assault"),shot=enchantment("void_shot"),echo=enchantment("void_echo");
    private final Map<UUID,Weapon> weapons=new ConcurrentHashMap<>();
    private final Map<EntityDamageEvent,Proc> pending=new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> echoing=ThreadLocal.withInitial(()->false);
    private volatile boolean closed;
    public VoidEnchantments(KaleidoscopeEndPlugin plugin,VoidCombatSettings combat){this.plugin=plugin;this.combat=combat;}
    private static Enchantment enchantment(String path){return Objects.requireNonNull(Registry.ENCHANTMENT.get(new NamespacedKey("kaleidoscope_end",path)),"Missing native enchantment: "+path);}
    private Weapon snapshot(LivingEntity actor){
        var equipment=actor.getEquipment();var hand=equipment==null?null:equipment.getItemInMainHand();
        int echoes=hand==null?0:hand.getEnchantmentLevel(echo);var previous=weapons.get(actor.getUniqueId());
        // CraftDamageSourceBuilder reads the attacker's native handle, so build it only on that entity's region.
        DamageSource sonic=echoes==0?null:previous!=null&&previous.sonic!=null?previous.sonic:DamageSource.builder(DamageType.SONIC_BOOM).withCausingEntity(actor).withDirectEntity(actor).build();
        var value=new Weapon(hand==null?0:hand.getEnchantmentLevel(assault),hand==null?0:hand.getEnchantmentLevel(shot),echoes,SourceItems.id(hand).equals("kaleidoscope_end:dragon_tooth_knife"),actor.getWorld().getKey().equals(END_DIMENSION),sonic);
        if(value.assault==0&&value.shot==0&&value.echo==0&&!value.dragonKnife)weapons.remove(actor.getUniqueId());else weapons.put(actor.getUniqueId(),value);return value;
    }
    @EventHandler public void equipment(EntityEquipmentChangedEvent event){if(!closed&&Bukkit.isOwnedByCurrentRegion(event.getEntity()))snapshot(event.getEntity());}
    @EventHandler public void added(com.destroystokyo.paper.event.entity.EntityAddToWorldEvent event){if(!closed&&event.getEntity() instanceof LivingEntity actor&&Bukkit.isOwnedByCurrentRegion(actor))snapshot(actor);}
    @EventHandler public void loaded(EntitiesLoadEvent event){if(!closed)for(Entity entity:event.getEntities())if(entity instanceof LivingEntity actor&&Bukkit.isOwnedByCurrentRegion(actor))snapshot(actor);}
    @EventHandler public void world(PlayerChangedWorldEvent event){if(!closed)snapshot(event.getPlayer());}
    @EventHandler public void removed(com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent event){weapons.remove(event.getEntity().getUniqueId());}
    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=true) public void incoming(EntityDamageEvent event){
        if(closed||!(event.getEntity() instanceof LivingEntity target))return;
        LivingEntity attacker=ict.minesunshineone.addons.util.RangedActors.attacker(event.getDamageSource());if(attacker==null)return;
        if(plugin.effects().has(target.getUniqueId(),EndEffects.VOID)&&target.getHealth()<=1)return;
        Weapon held=Bukkit.isOwnedByCurrentRegion(attacker)?snapshot(attacker):weapons.get(attacker.getUniqueId());if(held==null)return;
        var settings=combat.current();
        double damage=event.getDamage();int sounds=0;
        if(held.dragonKnife&&(held.inEnd||settings.endMobs().contains(target.getType())))damage*=3;
        var random=ThreadLocalRandom.current();
        if(held.assault>0&&random.nextFloat()<settings.assaultChance()){damage*=settings.assaultBase()+held.assault;sounds++;}
        if(held.shot>0&&event.getDamageSource().getDirectEntity() instanceof Projectile&&random.nextFloat()<settings.shotChance()){damage*=settings.shotBase()+held.shot;sounds++;}
        if(damage!=event.getDamage())event.setDamage(damage);
        boolean echoTriggered=held.echo>0&&!echoing.get()&&random.nextFloat()<settings.echoChance();
        double extra=echoTriggered?settings.echoDamage(damage,held.echo):0;
        if(echoTriggered||sounds>0)pending.put(event,new Proc(attacker,target.getLocation(),target.getBoundingBox().expand(settings.echoRadius()),extra,echoTriggered,sounds,held.sonic));
    }
    public static double echoDamage(double incoming,int level){return VoidCombatSettings.DEFAULTS.echoDamage(incoming,level);}
    @EventHandler(priority=EventPriority.MONITOR) public void finished(EntityDamageEvent event){
        var proc=pending.remove(event);if(proc==null||closed||event.isCancelled())return;
        if(proc.sounds>0)proc.attacker.getScheduler().run(plugin,task->{if(closed)return;for(int i=0;i<proc.sounds;i++)proc.attacker.getWorld().playSound(proc.attacker.getLocation(),Sound.ENTITY_ENDERMAN_TELEPORT,SoundCategory.PLAYERS,1,1);},null);
        if(!proc.echoTriggered)return;
        var origin=proc.origin;var world=origin.getWorld();world.spawnParticle(Particle.SONIC_BOOM,origin.clone().add(0,1,0),1,0,0,0,0);world.playSound(origin,Sound.ENTITY_WARDEN_SONIC_BOOM,SoundCategory.PLAYERS,1,1);
        echo(proc);
    }

    private void echo(Proc proc) {
        var world = proc.origin.getWorld();
        var area = proc.area;
        int minX = chunk(area.getMinX()), maxX = chunk(area.getMaxX());
        int minZ = chunk(area.getMinZ()), maxZ = chunk(area.getMaxZ());
        Set<UUID> hit = ConcurrentHashMap.newKeySet();
        // The source snapshots living entities in this AABB and hurts them before the primary hit commits.
        // An owned native query includes intersecting entities even when their center is outside the AABB.
        if (Bukkit.isOwnedByCurrentRegion(world, minX - 1, minZ - 1, maxX + 1, maxZ + 1)) {
            strike(proc, world.getNearbyEntities(area), hit);
            return;
        }
        // Do not load or mutate foreign chunks from this event. Process the region we already own inline.
        // The neighboring ring lets a carrier whose hitbox spans a chunk edge take part in the query.
        List<LivingEntity> local = new ArrayList<>();
        List<ChunkPos> foreign = new ArrayList<>();
        for (int x = minX - 1; x <= maxX + 1; x++) for (int z = minZ - 1; z <= maxZ + 1; z++) {
            if (!world.isChunkLoaded(x, z)) continue;
            if (!Bukkit.isOwnedByCurrentRegion(world, x, z)) {
                foreign.add(new ChunkPos(x, z));
                continue;
            }
            for (Entity entity : world.getChunkAt(x, z).getEntities())
                if (entity instanceof LivingEntity living && Bukkit.isOwnedByCurrentRegion(living)
                        && area.overlaps(living.getBoundingBox())) local.add(living);
        }
        strike(proc, local, hit);
        for (var position : foreign) {
            Bukkit.getRegionScheduler().execute(plugin, world, position.x, position.z,
                    () -> strikeChunk(proc, world, position.x, position.z, hit));
        }
    }

    private record ChunkPos(int x, int z) { }
    private static int chunk(double coordinate) { return (int) Math.floor(coordinate / 16); }

    private void strikeChunk(Proc proc, World world, int x, int z, Set<UUID> hit) {
        if (closed || !Bukkit.isOwnedByCurrentRegion(world, x, z) || !world.isChunkLoaded(x, z)) return;
        strike(proc, Arrays.asList(world.getChunkAt(x, z).getEntities()), hit);
    }

    private void strike(Proc proc, Iterable<? extends Entity> candidates, Set<UUID> hit) {
        UUID attackerId = proc.attacker.getUniqueId();
        for (Entity entity : candidates) {
            if (closed) return;
            if (!(entity instanceof LivingEntity nearby) || !Bukkit.isOwnedByCurrentRegion(nearby)
                    || !nearby.isValid() || nearby.isDead() || nearby.getWorld() != proc.origin.getWorld()
                    || nearby.getUniqueId().equals(attackerId) || !proc.area.overlaps(nearby.getBoundingBox())
                    || !hit.add(nearby.getUniqueId())) continue;
            boolean previous = echoing.get();
            echoing.set(true);
            try { nearby.damage(proc.echo, proc.sonic); }
            finally { echoing.set(previous); }
        }
    }
    @Override public void close(){closed=true;HandlerList.unregisterAll(this);weapons.clear();pending.clear();echoing.remove();}
}
