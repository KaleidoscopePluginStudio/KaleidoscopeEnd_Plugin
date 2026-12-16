package ict.minesunshineone.end.item;

import net.kaleidoscope.lib.recipe.CraftingPolicy;

import net.kaleidoscope.lib.item.AnvilMaterialRepair;
import net.kaleidoscope.lib.item.Items;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;

/** Anvil material repair for kaleidoscope_end:dragon_tooth_sickle using kaleidoscope_end:dragon_tooth. */
public final class DragonToothSickleAnvilListener implements Listener {
    public static final String SICKLE_ID = "kaleidoscope_end:dragon_tooth_sickle";
    public static final String INGREDIENT_ID = "kaleidoscope_end:dragon_tooth";

    @EventHandler(priority = EventPriority.HIGHEST)
    public void prepare(PrepareAnvilEvent event) {
        if (blocked(event.getInventory())) {
            event.setResult(null);
            return;
        }
        AnvilMaterialRepair.prepare(event, SICKLE_ID, INGREDIENT_ID);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void take(InventoryClickEvent event) {
        if (event.getRawSlot() == 2 && event.getInventory() instanceof AnvilInventory anvil && blocked(anvil)) {
            event.setCancelled(true);
        }
    }

    private static boolean blocked(AnvilInventory anvil) {
        // Material repair, combining and enchanting have no recipe key. Leave pure renames alone.
        var right = anvil.getItem(1);
        return right != null && !right.isEmpty() && SICKLE_ID.equals(Items.id(anvil.getItem(0)))
                && !CraftingPolicy.allowedResult(SICKLE_ID);
    }
}
