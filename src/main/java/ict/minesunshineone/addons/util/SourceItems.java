package ict.minesunshineone.addons.util;

import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.inventory.ItemStack;

public final class SourceItems {
    private SourceItems() { }
    public static String id(ItemStack stack) { return stack == null || stack.isEmpty() ? "minecraft:air" : ItemStackUtils.wrap(stack).id().asString(); }
    public static ItemStack create(String id, int count) {
        Item item = Item.byId(Key.of(id)); return item == null || item.isEmpty() ? null : (ItemStack) item.count(count).platformItem();
    }
}
