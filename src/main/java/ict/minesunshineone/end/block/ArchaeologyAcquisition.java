package ict.minesunshineone.end.block;

import ict.minesunshineone.addons.util.SourceItems;
import io.papermc.paper.event.block.DragonEggFormEvent;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Paper's egg-formation event replaces the source Mixin; inventory work follows the killer's region. */
public final class ArchaeologyAcquisition implements Listener {
    public static final String EGG="kaleidoscope_end:suspicious_dragon_egg";
    private final JavaPlugin plugin;
    public ArchaeologyAcquisition(JavaPlugin plugin){this.plugin=plugin;}
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true) public void egg(DragonEggFormEvent event){
        if(!plugin.isEnabled()||event.getNewState().getType()!=Material.DRAGON_EGG||!Bukkit.isOwnedByCurrentRegion(event.getBlock().getLocation()))return;
        var block=CraftEngineBlocks.byId(Key.of(EGG));if(block!=null)event.getNewState().setBlockData(CraftEngineBlocks.getBukkitBlockData(block.defaultState()));
    }
    @EventHandler(priority=EventPriority.MONITOR) public void dragon(EntityDeathEvent event){
        if(!plugin.isEnabled()||event.getEntityType()!=EntityType.ENDER_DRAGON||!(ict.minesunshineone.addons.util.RangedActors.attacker(event.getDamageSource()) instanceof Player actor))return;
        Runnable convert=()->{if(!plugin.isEnabled()||!Bukkit.isOwnedByCurrentRegion(actor)||!actor.isValid()||actor.isDead())return;
            var inventory=actor.getInventory();int size=inventory.getStorageContents().length;for(int slot=0;slot<size;slot++){
                if(!Bukkit.isOwnedByCurrentRegion(actor))return;
                var original=inventory.getItem(slot);if(original==null||original.getType()!=Material.DRAGON_EGG||!ItemStackUtils.wrap(original).id().equals(Key.of("minecraft:dragon_egg")))continue;
                var replacement=SourceItems.create(EGG,original.getAmount());if(replacement!=null&&Bukkit.isOwnedByCurrentRegion(actor)&&java.util.Objects.equals(inventory.getItem(slot),original))inventory.setItem(slot,replacement);
            }};
        if(Bukkit.isOwnedByCurrentRegion(actor))convert.run();else actor.getScheduler().run(plugin,task->convert.run(),null);
    }
}
