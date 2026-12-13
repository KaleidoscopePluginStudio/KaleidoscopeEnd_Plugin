package ict.minesunshineone.end.item;

import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.item.KnifeRepairRules;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.Repairable;
import org.bukkit.inventory.view.AnvilView;

/** Anvil material repair for kaleidoscope_end:dragon_tooth_sickle using kaleidoscope_end:dragon_tooth. */
public final class DragonToothSickleAnvilListener implements Listener {
    public static final String SICKLE_ID = "kaleidoscope_end:dragon_tooth_sickle";
    public static final String INGREDIENT_ID = "kaleidoscope_end:dragon_tooth";

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.HIGHEST)
    public void prepare(PrepareAnvilEvent event) {
        if (!(event.getView().getPlayer() instanceof Player actor)
                || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        AnvilView view = event.getView();
        AnvilInventory inventory = view.getTopInventory();
        ItemStack left = inventory.getItem(0);
        ItemStack right = inventory.getItem(1);
        if (!SICKLE_ID.equals(Items.id(left)) || right == null || right.isEmpty()) {
            return;
        }
        String rightId = Items.id(right);
        if (!INGREDIENT_ID.equals(rightId)) {
            if (!SICKLE_ID.equals(rightId) && !"minecraft:enchanted_book".equals(rightId)) {
                event.setResult(null);
            }
            return;
        }
        if (left.getAmount() != 1
                || !(left.getItemMeta() instanceof Damageable damage)
                || !damage.hasDamage()
                || damage.isUnbreakable()) {
            event.setResult(null);
            return;
        }
        ItemStack result = left.clone();
        Damageable meta = (Damageable) result.getItemMeta();
        String rename = view.getRenameText();
        String oldName = ChatColor.stripColor(
                meta.hasDisplayName() ? meta.getDisplayName() : (meta.hasItemName() ? meta.getItemName() : ""));
        boolean renameChanged = (rename == null || rename.isBlank())
                ? meta.hasDisplayName()
                : !rename.equals(oldName);
        int priorLeft = meta instanceof Repairable repairable ? repairable.getRepairCost() : 0;
        int priorRight = right.getItemMeta() instanceof Repairable repairable ? repairable.getRepairCost() : 0;
        int maximum = ItemStackUtils.wrap(left).maxDamage();
        if (maximum <= 0 || damage.getDamage() >= maximum) {
            event.setResult(null);
            return;
        }
        KnifeRepairRules.Repair repair = KnifeRepairRules.repair(
                maximum, damage.getDamage(), right.getAmount(), priorLeft, priorRight, renameChanged);
        if (repair == null) {
            event.setResult(null);
            return;
        }
        meta.setDamage(repair.damage());
        if (renameChanged) {
            if (rename == null || rename.isBlank()) {
                meta.setDisplayName(null);
            } else {
                meta.displayName(Component.text(rename));
            }
        }
        if (meta instanceof Repairable repairable) {
            repairable.setRepairCost(repair.priorWork());
        }
        result.setItemMeta(meta);
        view.setRepairCost(repair.levels());
        view.setRepairItemCountCost(repair.materials());
        event.setResult(actor.getGameMode() != GameMode.CREATIVE && repair.levels() >= view.getMaximumRepairCost()
                ? null
                : result);
    }
}
