package ict.minesunshineone.end.block;

import net.kaleidoscope.cookery.api.event.SickleHarvestEvent;
import net.kaleidoscope.lib.item.Items;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import org.bukkit.Bukkit;
import org.bukkit.event.*;
import org.bukkit.inventory.EquipmentSlot;

/** Keep custom harvest events and plant-specific reset rules for range harvests. */
public final class EnderMintSickleListener implements Listener {
    private static final String DRAGON_TOOTH_SICKLE = "kaleidoscope_end:dragon_tooth_sickle";

    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true) public void harvest(SickleHarvestEvent event){
        var at=event.block().getLocation();if(!Bukkit.isOwnedByCurrentRegion(at)||!Bukkit.isOwnedByCurrentRegion(event.player()))return;
        var behavior=EnderMintBehavior.from(CraftEngineBlocks.getCustomBlockState(event.block()));if(behavior==null)return;
        var sickle=event.sickle();
        EquipmentSlot hand=sickle!=null&&!sickle.equals(event.player().getInventory().getItemInMainHand())
                &&sickle.equals(event.player().getInventory().getItemInOffHand())
                ?EquipmentSlot.OFF_HAND:EquipmentSlot.HAND;
        double bonus=DRAGON_TOOTH_SICKLE.equals(Items.id(sickle))?0.5:0.0;
        event.setCancelled(true);event.setCostDurability(behavior.harvest(event.player(),at,true,hand,bonus));
    }
}
