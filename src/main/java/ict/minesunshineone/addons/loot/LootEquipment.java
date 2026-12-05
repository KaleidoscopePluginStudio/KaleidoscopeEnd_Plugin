package ict.minesunshineone.addons.loot;

import ict.minesunshineone.addons.util.SourceItems;
import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Owner-region equipment publication; foreign loot callbacks never read a live inventory. */
public final class LootEquipment implements Listener,AutoCloseable {
    public record Gear(LivingEntity actor,String hand,String head,int looting){}
    private final JavaPlugin plugin;
    private final Map<UUID,Gear> snapshots=new ConcurrentHashMap<>();
    private volatile boolean closed;
    public LootEquipment(JavaPlugin plugin){
        this.plugin=plugin;Bukkit.getPluginManager().registerEvents(this,plugin);seedLoaded();
    }
    private void seedLoaded(){
        if(closed)return;
        for(Player player:Bukkit.getOnlinePlayers())player.getScheduler().run(plugin,task->capture(player),null);
        for(World world:Bukkit.getWorlds())for(Chunk chunk:world.getLoadedChunks()){
            int x=chunk.getX(),z=chunk.getZ();Bukkit.getRegionScheduler().execute(plugin,world,x,z,()->{
                if(closed||!world.isChunkLoaded(x,z))return;
                for(Entity entity:world.getChunkAt(x,z).getEntities())if(entity instanceof LivingEntity living)capture(living);
            });
        }
    }
    private Gear capture(LivingEntity actor){
        if(closed||!Bukkit.isOwnedByCurrentRegion(actor))return null;
        var equipment=actor.getEquipment();var hand=equipment==null?null:equipment.getItemInMainHand();
        var value=new Gear(actor,SourceItems.id(hand),SourceItems.id(equipment==null?null:equipment.getHelmet()),hand==null?0:hand.getEnchantmentLevel(org.bukkit.enchantments.Enchantment.LOOTING));
        if(value.hand.equals("minecraft:air")&&value.head.equals("minecraft:air")&&value.looting==0)snapshots.remove(actor.getUniqueId());else snapshots.put(actor.getUniqueId(),value);
        return value;
    }
    public Gear read(LivingEntity actor){
        if(closed||actor==null)return null;
        if(Bukkit.isOwnedByCurrentRegion(actor))return capture(actor);
        Gear value=snapshots.get(actor.getUniqueId());return value!=null&&value.actor==actor?value:null;
    }
    private void forget(Entity entity){snapshots.computeIfPresent(entity.getUniqueId(),(id,value)->value.actor==entity?null:value);}
    @EventHandler(priority=EventPriority.MONITOR) public void equipment(EntityEquipmentChangedEvent event){capture(event.getEntity());}
    @EventHandler(priority=EventPriority.MONITOR) public void added(com.destroystokyo.paper.event.entity.EntityAddToWorldEvent event){if(event.getEntity() instanceof LivingEntity actor)capture(actor);}
    @EventHandler(priority=EventPriority.MONITOR) public void loaded(EntitiesLoadEvent event){for(Entity entity:event.getEntities())if(entity instanceof LivingEntity actor)capture(actor);}
    @EventHandler(priority=EventPriority.MONITOR) public void unloaded(EntitiesUnloadEvent event){for(Entity entity:event.getEntities())if(Bukkit.isOwnedByCurrentRegion(entity))forget(entity);}
    @EventHandler(priority=EventPriority.MONITOR) public void removed(com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent event){if(Bukkit.isOwnedByCurrentRegion(event.getEntity()))forget(event.getEntity());}
    @EventHandler(priority=EventPriority.MONITOR) public void joined(PlayerJoinEvent event){capture(event.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR) public void world(PlayerChangedWorldEvent event){capture(event.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR) public void quit(PlayerQuitEvent event){forget(event.getPlayer());}
    @EventHandler public void reload(net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent event){seedLoaded();}
    @Override public void close(){closed=true;HandlerList.unregisterAll(this);snapshots.clear();}
}
