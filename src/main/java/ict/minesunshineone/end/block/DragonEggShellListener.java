package ict.minesunshineone.end.block;

import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockAttemptPlaceEvent;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;

public final class DragonEggShellListener implements Listener {
    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=true) public void place(CustomBlockAttemptPlaceEvent event){
        if(event.customBlock().id().asString().equals(DragonEggShellBehavior.ID)&&(!Bukkit.isOwnedByCurrentRegion(event.player())||!Bukkit.isOwnedByCurrentRegion(event.location())||!BukkitCraftEngine.instance().antiGriefProvider().test(event.player(),Flag.PLACE,event.location())))event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void drops(BlockBreakEvent event){
        var state=CraftEngineBlocks.getCustomBlockState(event.getBlock());if(state==null||!state.owner().value().id().asString().equals(DragonEggShellBehavior.ID))return;
        var controller=DragonEggShellBehavior.controller(event.getBlock().getLocation());if(controller!=null)controller.drops(event.isDropItems());
    }
}
