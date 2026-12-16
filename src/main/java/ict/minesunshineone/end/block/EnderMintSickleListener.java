package ict.minesunshineone.end.block;

import net.kaleidoscope.cookery.api.event.SickleHarvestEvent;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import org.bukkit.Bukkit;
import org.bukkit.event.*;

/** Keep custom harvest events and plant-specific reset rules for range harvests. */
public final class EnderMintSickleListener implements Listener {
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true) public void harvest(SickleHarvestEvent event){
        var at=event.block().getLocation();if(!Bukkit.isOwnedByCurrentRegion(at)||!Bukkit.isOwnedByCurrentRegion(event.player()))return;
        var behavior=EnderMintBehavior.from(CraftEngineBlocks.getCustomBlockState(event.block()));if(behavior==null)return;
        event.setCancelled(true);event.setCostDurability(behavior.harvest(event.player(),at,true));
    }
}
