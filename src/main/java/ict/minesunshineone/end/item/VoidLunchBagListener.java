package ict.minesunshineone.end.item;

import net.kaleidoscope.lib.block.BlockControllers;
import ict.minesunshineone.end.EndPlatform;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import net.kaleidoscope.cookery.block.behavior.FruitBasketBehavior;
import net.kaleidoscope.cookery.block.entity.FruitBasketController;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.InventoryUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Inventory right-click store/extract, sneak left-click dump, FruitBasket transfer,
 * smithing migration, and eating-form recovery listener for kaleidoscope_end:void_lunch_bag.
 */
public final class VoidLunchBagListener implements Listener {
    private final EndPlatform platform;
    private final VoidLunchBagEating eating;

    public VoidLunchBagListener(EndPlatform platform, VoidLunchBagEating eating) {
        this.platform = platform;
        this.eating = eating;
    }

    /**
     * Runs at LOW priority before CraftEngine's BlockEventListener so right-clicking a FruitBasket
     * transfers contents instead of placing the Void Lunch Bag itself inside the basket.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFruitBasketInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        EquipmentSlot hand = event.getHand();
        if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) {
            return;
        }
        ItemStack held = event.getItem();
        if (!VoidLunchBagContents.isBag(held) || held.getAmount() != 1) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        Player player = event.getPlayer();
        Location at = block.getLocation();
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(at)
                || !player.isValid() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        ImmutableBlockState customState = CraftEngineBlocks.getCustomBlockState(block);
        if (customState == null || customState.isEmpty()
                || customState.behavior().getFirst(FruitBasketBehavior.class) == null) {
            return;
        }
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, at)) {
            return;
        }
        FruitBasketController controller = BlockControllers.interactive(at, FruitBasketController.class);
        if (controller == null) {
            return;
        }

        event.setCancelled(true);
        Item bag = VoidLunchBagContents.wrap(held);
        List<Item> bagContents = VoidLunchBagContents.read(bag);

        if (controller.isEmpty() && !bagContents.isEmpty()) {
            for (Item stack : bagContents) {
                if (!ItemUtils.isEmpty(stack)
                        && this.platform.canFitInsideContainer(ItemStackUtils.getBukkitStack(stack))) {
                    int placed = controller.insertItem(stack);
                    if (placed > 0) {
                        stack.shrink(placed);
                    }
                }
            }
            bagContents.removeIf(ItemUtils::isEmpty);
            VoidLunchBagContents.write(bag, bagContents);
            player.getInventory().setItem(hand, ItemStackUtils.getBukkitStack(bag));
            swingHand(player, hand);
            VoidLunchBagEating.playBundleSound(player, Sound.ITEM_BUNDLE_REMOVE_ONE);
        } else {
            int slots = controller.slotCount();
            boolean transferred = false;
            for (int i = 0; i < slots; i++) {
                Item stack = controller.getSlot(i);
                if (ItemUtils.isEmpty(stack) || !VoidLunchBagContents.canAdd(stack, this.platform)) {
                    continue;
                }
                List<Item> snapshot = copyItems(bagContents);
                int moved = VoidLunchBagContents.insert(bagContents, stack.copyWithCount(stack.count()));
                if (moved <= 0) {
                    continue;
                }
                Item candidateBag = bag.copyWithCount(1);
                VoidLunchBagContents.write(candidateBag, bagContents);
                if (VoidLunchBagContents.exceedsSerializedBudget(ItemStackUtils.getBukkitStack(candidateBag))) {
                    bagContents = snapshot;
                    break;
                }
                if (moved >= stack.count()) {
                    controller.setSlot(i, Item.empty());
                } else {
                    stack.shrink(moved);
                    controller.setSlot(i, stack);
                }
                transferred = true;
            }
            if (transferred) {
                VoidLunchBagContents.write(bag, bagContents);
                player.getInventory().setItem(hand, ItemStackUtils.getBukkitStack(bag));
                swingHand(player, hand);
                VoidLunchBagEating.playBundleSound(player, Sound.ITEM_BUNDLE_DROP_CONTENTS);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player owner) || !Bukkit.isOwnedByCurrentRegion(owner)) {
            return;
        }
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        ItemStack hotbar = event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0
                ? owner.getInventory().getItem(event.getHotbarButton())
                : null;
        ItemStack offhand = event.getClick() == ClickType.SWAP_OFFHAND
                ? owner.getInventory().getItemInOffHand()
                : null;

        if (VoidLunchBagContents.isEatingForm(current)
                || VoidLunchBagContents.isEatingForm(cursor)
                || VoidLunchBagContents.isEatingForm(hotbar)
                || VoidLunchBagContents.isEatingForm(offhand)) {
            event.setCancelled(true);
            this.eating.restore(owner);
            return;
        }

        boolean bagInSlot = VoidLunchBagContents.isBag(current);
        boolean bagOnCursor = VoidLunchBagContents.isBag(cursor);
        if (!bagInSlot && !bagOnCursor) {
            return;
        }
        if (event.getClick() != ClickType.RIGHT) {
            return;
        }
        if (!isModifiableStorageSlot(event.getClickedInventory(), event.getSlotType())) {
            return;
        }
        Item bag = VoidLunchBagContents.wrap(bagInSlot ? current : cursor);
        if (bag.count() != 1) {
            return;
        }
        event.setCancelled(true);

        Item other = VoidLunchBagContents.wrap(bagInSlot ? cursor : current);
        List<Item> contents = VoidLunchBagContents.read(bag);
        if (ItemUtils.isEmpty(other)) {
            Item taken = VoidLunchBagContents.extractGroup(contents);
            if (ItemUtils.isEmpty(taken)) {
                return;
            }
            VoidLunchBagContents.write(bag, contents);
            ItemStack bagStack = ItemStackUtils.getBukkitStack(bag);
            ItemStack takenStack = ItemStackUtils.getBukkitStack(taken);
            if (bagInSlot) {
                event.setCurrentItem(bagStack);
                event.getView().setCursor(takenStack);
            } else {
                event.getView().setCursor(bagStack);
                event.setCurrentItem(takenStack);
            }
            VoidLunchBagEating.playBundleSound(owner, Sound.ITEM_BUNDLE_REMOVE_ONE);
        } else if (VoidLunchBagContents.canAdd(other, this.platform)) {
            int moved = VoidLunchBagContents.insert(contents, other);
            if (moved <= 0) {
                return;
            }
            Item candidateBag = bag.copyWithCount(1);
            VoidLunchBagContents.write(candidateBag, contents);
            ItemStack bagStack = ItemStackUtils.getBukkitStack(candidateBag);
            if (VoidLunchBagContents.exceedsSerializedBudget(bagStack)) {
                return;
            }
            other.shrink(moved);
            ItemStack remainderStack = ItemUtils.isEmpty(other) ? null : ItemStackUtils.getBukkitStack(other);
            if (bagInSlot) {
                event.setCurrentItem(bagStack);
                event.getView().setCursor(remainderStack);
            } else {
                event.getView().setCursor(bagStack);
                event.setCurrentItem(remainderStack);
            }
            VoidLunchBagEating.playBundleSound(owner, Sound.ITEM_BUNDLE_INSERT);
        }
    }

    private static boolean isModifiableStorageSlot(Inventory clicked, InventoryType.SlotType slotType) {
        if (clicked == null || (slotType != InventoryType.SlotType.CONTAINER && slotType != InventoryType.SlotType.QUICKBAR)) {
            return false;
        }
        if (InventoryUtils.isCustomContainer(clicked)) {
            return false;
        }
        return switch (clicked.getType()) {
            case PLAYER, ENDER_CHEST -> true;
            case CHEST, BARREL, SHULKER_BOX, DISPENSER, DROPPER, HOPPER -> clicked.getLocation() != null;
            default -> false;
        };
    }

    private static List<Item> copyItems(List<Item> source) {
        List<Item> copy = new ArrayList<>(source.size());
        for (Item item : source) {
            if (!ItemUtils.isEmpty(item)) {
                copy.add(item.copyWithCount(item.count()));
            }
        }
        return copy;
    }

    @EventHandler
    public void onSneakLeftClick(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.LEFT_CLICK_AIR && action != Action.LEFT_CLICK_BLOCK) {
            return;
        }
        if (action == Action.LEFT_CLICK_BLOCK && event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.isSneaking() || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        EquipmentSlot hand = event.getHand();
        if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) {
            return;
        }
        ItemStack held = event.getItem();
        if (!VoidLunchBagContents.isBag(held)) {
            return;
        }
        Item bag = VoidLunchBagContents.wrap(held);
        if (!VoidLunchBagContents.isEmpty(bag)) {
            this.eating.dropContents(player, hand, bag);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player owner) || !Bukkit.isOwnedByCurrentRegion(owner)) {
            return;
        }
        if (VoidLunchBagContents.isEatingForm(event.getOldCursor())
                || VoidLunchBagContents.isEatingForm(event.getCursor())) {
            event.setCancelled(true);
            this.eating.restore(owner);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onStopUsing(PlayerStopUsingItemEvent event) {
        if (VoidLunchBagContents.isEatingForm(event.getItem())) {
            this.eating.restore(event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHeldChange(PlayerItemHeldEvent event) {
        ItemStack previous = event.getPlayer().getInventory().getItem(event.getPreviousSlot());
        if (VoidLunchBagContents.isEatingForm(previous)) {
            this.eating.restore(event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHandItems(PlayerSwapHandItemsEvent event) {
        if (VoidLunchBagContents.isEatingForm(event.getMainHandItem())
                || VoidLunchBagContents.isEatingForm(event.getOffHandItem())) {
            event.setCancelled(true);
            this.eating.restore(event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (VoidLunchBagContents.isEatingForm(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            this.eating.restore(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        List<ItemStack> drops = event.getDrops();
        for (int i = 0; i < drops.size(); i++) {
            ItemStack drop = drops.get(i);
            if (!VoidLunchBagContents.isEatingForm(drop)) {
                continue;
            }
            Item restored = VoidLunchBagContents.toBagForm(VoidLunchBagContents.wrap(drop));
            if (!ItemUtils.isEmpty(restored)) {
                drops.set(i, ItemStackUtils.getBukkitStack(restored));
            }
        }
        if (event.getKeepInventory()) {
            this.eating.restore(event.getEntity());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        this.eating.restore(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        this.eating.restore(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareSmithing(PrepareSmithingEvent event) {
        ItemStack result = event.getResult();
        if (!VoidLunchBagContents.isBag(result)) {
            return;
        }
        Item wrapped = VoidLunchBagContents.wrap(result.clone());
        VoidLunchBagContents.migrateLegacyBundleContents(wrapped, this.platform);
        event.setResult(ItemStackUtils.getBukkitStack(wrapped));
    }

    private static void swingHand(Player player, EquipmentSlot hand) {
        if (hand == EquipmentSlot.HAND) {
            player.swingMainHand();
        } else {
            player.swingOffHand();
        }
    }
}
