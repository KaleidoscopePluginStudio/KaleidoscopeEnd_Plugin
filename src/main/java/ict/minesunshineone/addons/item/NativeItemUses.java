package ict.minesunshineone.addons.item;

import io.papermc.paper.event.block.CompostItemEvent;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.Key;
import ict.minesunshineone.addons.util.SourceItems;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.Levelled;
import org.bukkit.event.*;
import org.bukkit.event.inventory.FurnaceBurnEvent;

/** Event-only adapters for old Mod rules changed by CE or native 26.3 components. */
public final class NativeItemUses implements Listener {
    private final String namespace;
    public NativeItemUses(String namespace){this.namespace=namespace;}
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true) public void compost(CompostItemEvent event){
        var block=event.getBlock();if(!Bukkit.isOwnedByCurrentRegion(block)||!(block.getBlockData() instanceof Levelled level)||level.getLevel()!=0)return;
        var item=ItemStackUtils.wrap(event.getItem());if(!item.id().namespace().equals(namespace)||!item.hasComponent(Key.of("minecraft:compostable")))return;
        var definition=item.getDefinitionOrNull();if(definition!=null&&definition.settings().compostProbability()>0)event.setWillRaiseLevel(true);
    }
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true) public void fuel(FurnaceBurnEvent event){
        if(!namespace.equals("kaleidoscope_nether"))return;
        var block=event.getBlock();if(!Bukkit.isOwnedByCurrentRegion(block)||(block.getType()!=Material.SMOKER&&block.getType()!=Material.BLAST_FURNACE))return;
        if(SourceItems.id(event.getFuel()).equals("kaleidoscope_nether:blaze_heart"))event.setBurnTime(event.getBurnTime()/2);
    }
}
