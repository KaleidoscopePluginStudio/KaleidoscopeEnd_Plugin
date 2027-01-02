package ict.minesunshineone.end.item;

import net.kaleidoscope.lib.block.BlockControllers;
import net.kaleidoscope.lib.item.ContainerGuards;
import ict.minesunshineone.end.EndPlatform;
import ict.minesunshineone.end.plugin.KaleidoscopeEndPlugin;
import net.kaleidoscope.lib.util.PreparedPlayerOutput;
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
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Inventory right-click store/extract, sneak left-click dump, FruitBasket transfer,
 * smithing migration, and eating-form recovery listener for kaleidoscope_end:void_lunch_bag.
 */
public final class VoidLunchBagListener implements Listener {
    private final KaleidoscopeEndPlugin plugin;
    private final EndPlatform platform;
    private final VoidLunchBagEating eating;

    public VoidLunchBagListener(KaleidoscopeEndPlugin plugin, VoidLunchBagEating eating) {
        this.plugin = plugin;
        this.platform = plugin.platform();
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
        Player player = event.getPlayer();
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        ItemStack held = event.getItem();
        VoidLunchBagContents.SlotForm form = VoidLunchBagContents.classify(held);
        boolean eatingForm = form == VoidLunchBagContents.SlotForm.EATING;
        if (!eatingForm && (form != VoidLunchBagContents.SlotForm.BAG || held.getAmount() != 1)) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        Location at = block.getLocation();
        if (!Bukkit.isOwnedByCurrentRegion(at) || !player.isValid() || player.isDead()
                || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        if (eatingForm) {
            if (block.getType() == Material.DECORATED_POT) {
                event.setCancelled(true);
                this.eating.restore(player);
                return;
            }
            ImmutableBlockState custom = CraftEngineBlocks.getCustomBlockState(block);
            if (custom != null && !custom.isEmpty()
                    && custom.behavior().getFirst(FruitBasketBehavior.class) != null) {
                event.setCancelled(true);
                this.eating.restore(player);
            }
            return;
        }
        ImmutableBlockState customState = CraftEngineBlocks.getCustomBlockState(block);
        if (customState == null || customState.isEmpty()
                || customState.behavior().getFirst(FruitBasketBehavior.class) == null) {
            return;
        }
        ItemStack beforeHeld = held.clone();
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, at)
                || !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.OPEN_CONTAINER, at)) {
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(at)
                || !player.isValid() || player.isDead()
                || !beforeHeld.equals(player.getInventory().getItem(hand))) {
            return;
        }
        FruitBasketController controller = BlockControllers.interactive(at, FruitBasketController.class);
        if (controller == null) {
            return;
        }

        event.setCancelled(true);
        Item bag = VoidLunchBagContents.wrap(beforeHeld);
        List<Item> bagContents = VoidLunchBagContents.readForTransfer(bag);
        if (bagContents == null) return;

        var batch = controller.beginBatch();
        if (batch == null) return;
        boolean unloading = controller.isEmpty() && !bagContents.isEmpty();
        if (unloading) {
            for (Item stack : bagContents) {
                if (!this.platform.canFitInsideContainer(ItemStackUtils.getBukkitStack(stack))) continue;
                int placed = batch.insert(stack);
                if (placed > 0) stack.shrink(placed);
            }
            bagContents.removeIf(ItemUtils::isEmpty);
        } else {
            for (int i = 0; i < controller.slotCount(); i++) {
                Item stack = batch.get(i);
                if (!VoidLunchBagContents.canAdd(stack, this.platform)) continue;
                int moved = VoidLunchBagContents.insert(bagContents, stack);
                if (moved > 0) batch.take(i, moved);
            }
        }
        if (!batch.ready()) return;
        ItemStack prepared = VoidLunchBagContents.prepareTransfer(bag, bagContents);
        if (prepared != null && PreparedPlayerOutput.replaceHand(player, hand, beforeHeld, prepared, List.of(),
                plugin, batch::ready, batch::commit)) {
            EndPlatform.swingHand(player, hand);
            VoidLunchBagEating.playBundleSound(player, unloading ? Sound.ITEM_BUNDLE_REMOVE_ONE : Sound.ITEM_BUNDLE_DROP_CONTENTS);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player owner)
                || !Bukkit.isOwnedByCurrentRegion(owner)
                || owner.getGameMode() == GameMode.SPECTATOR) {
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

        VoidLunchBagContents.SlotForm currentForm = VoidLunchBagContents.classify(current);
        VoidLunchBagContents.SlotForm cursorForm = VoidLunchBagContents.classify(cursor);
        VoidLunchBagContents.SlotForm hotbarForm = VoidLunchBagContents.classify(hotbar);
        VoidLunchBagContents.SlotForm offhandForm = VoidLunchBagContents.classify(offhand);

        if (currentForm == VoidLunchBagContents.SlotForm.EATING
                || cursorForm == VoidLunchBagContents.SlotForm.EATING
                || hotbarForm == VoidLunchBagContents.SlotForm.EATING
                || offhandForm == VoidLunchBagContents.SlotForm.EATING) {
            event.setCancelled(true);
            this.eating.restore(owner);
            return;
        }

        // Prevent nesting Void Lunch Bag inside Shulker Boxes or vanilla Bundles (NBT bomb / chunk-ban guard).
        boolean bagInSlot = currentForm == VoidLunchBagContents.SlotForm.BAG;
        boolean bagOnCursor = cursorForm == VoidLunchBagContents.SlotForm.BAG;
        boolean bagInHotbar = hotbarForm == VoidLunchBagContents.SlotForm.BAG;
        boolean bagInOffhand = offhandForm == VoidLunchBagContents.SlotForm.BAG;
        if (!bagInSlot && !bagOnCursor && !bagInHotbar && !bagInOffhand) {
            return;
        }
        if (blocksContainerNesting(event, bagInSlot, bagOnCursor, bagInHotbar, bagInOffhand, current, cursor)) {
            event.setCancelled(true);
            return;
        }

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
        boolean extracting = ItemUtils.isEmpty(other);
        if (!extracting && !VoidLunchBagContents.canAdd(other, this.platform)) {
            return;
        }
        List<Item> contents = VoidLunchBagContents.readForTransfer(bag);
        if (contents == null) return;
        if (extracting) {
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
        } else {
            int moved = VoidLunchBagContents.insert(contents, other);
            if (moved <= 0) {
                return;
            }
            ItemStack bagStack = VoidLunchBagContents.prepareTransfer(bag, contents);
            if (bagStack == null) return;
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

    private static boolean isBundleItem(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && ContainerGuards.isContainerMaterial(stack.getType())
                && stack.getType().name().endsWith("BUNDLE");
    }

    private static boolean blocksContainerNesting(InventoryClickEvent event, boolean bagInSlot,
                                                  boolean bagOnCursor, boolean bagInHotbar,
                                                  boolean bagInOffhand, ItemStack current, ItemStack cursor) {
        Inventory top = event.getView().getTopInventory();
        Inventory clicked = event.getClickedInventory();
        if (top.getType() == InventoryType.SHULKER_BOX) {
            boolean clickingTop = clicked == top;
            if (clickingTop && (bagOnCursor || bagInHotbar || bagInOffhand)) {
                return true;
            }
            if (!clickingTop && event.isShiftClick() && bagInSlot) {
                return true;
            }
        }
        if ((bagInSlot && isBundleItem(cursor)) || (bagOnCursor && isBundleItem(current))) {
            return true;
        }
        return false;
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
        if (!player.isSneaking() || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isValid() || player.isDead()
                || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        EquipmentSlot hand = event.getHand();
        if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) {
            return;
        }
        ItemStack held = event.getItem();
        VoidLunchBagContents.SlotForm form = VoidLunchBagContents.classify(held);
        if (form == VoidLunchBagContents.SlotForm.EATING) {
            this.eating.restore(player);
            return;
        }
        if (form != VoidLunchBagContents.SlotForm.BAG || held.getAmount() != 1
                || !held.equals(player.getInventory().getItem(hand))) {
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
        VoidLunchBagContents.SlotForm oldForm = VoidLunchBagContents.classify(event.getOldCursor());
        VoidLunchBagContents.SlotForm newForm = VoidLunchBagContents.classify(event.getCursor());
        if (oldForm == VoidLunchBagContents.SlotForm.EATING
                || newForm == VoidLunchBagContents.SlotForm.EATING) {
            event.setCancelled(true);
            this.eating.restore(owner);
            return;
        }
        if (oldForm == VoidLunchBagContents.SlotForm.BAG
                || newForm == VoidLunchBagContents.SlotForm.BAG) {
            Inventory top = event.getView().getTopInventory();
            if (top.getType() == InventoryType.SHULKER_BOX) {
                int topSize = top.getSize();
                for (int rawSlot : event.getRawSlots()) {
                    if (rawSlot < topSize) {
                        event.setCancelled(true);
                        return;
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryMoveItem(InventoryMoveItemEvent event) {
        if (event.getDestination().getType() == InventoryType.SHULKER_BOX
                && VoidLunchBagContents.isAnyBagForm(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (!VoidLunchBagContents.isEatingForm(event.getItem())) {
            return;
        }
        // Paper applies an explicit event replacement AFTER finishUsingItem.
        // Clear any replacement that would overwrite the post-consumption bag with a pre-meal copy.
        ItemStack replacement = event.getReplacement();
        if (replacement != null && (replacement.equals(event.getItem())
                || VoidLunchBagContents.isAnyBagForm(replacement))) {
            event.setReplacement(null);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        ItemStack held = player.getInventory().getItem(event.getHand());
        if (VoidLunchBagContents.isEatingForm(held)) {
            event.setCancelled(true);
            this.eating.restore(player);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        Player player = event.getPlayer();
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        if (VoidLunchBagContents.isEatingForm(event.getPlayerItem())) {
            event.setCancelled(true);
            this.eating.restore(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        ItemStack stack = event.getItem().getItemStack();
        if (!VoidLunchBagContents.isEatingForm(stack)) {
            return;
        }
        Item restored = VoidLunchBagContents.toBagForm(VoidLunchBagContents.wrap(stack));
        if (!ItemUtils.isEmpty(restored)) {
            event.getItem().setItemStack(ItemStackUtils.getBukkitStack(restored));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player
                && this.eating.mayHoldEatingForm(player)
                && Bukkit.isOwnedByCurrentRegion(player)
                && !player.isHandRaised()) {
            this.eating.restore(player);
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
        Player player = event.getPlayer();
        if (this.eating.mayHoldEatingForm(player)) {
            this.eating.restore(player);
        }
        this.eating.departed(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareSmithing(PrepareSmithingEvent event) {
        ItemStack result = event.getResult();
        if (!VoidLunchBagContents.isBag(result)) {
            return;
        }
        // Fail closed even if a third-party component codec throws during conversion.
        event.setResult(null);
        Item base = VoidLunchBagContents.wrap(event.getInventory().getInputEquipment());
        event.setResult(VoidLunchBagContents.prepareSmithingResult(VoidLunchBagContents.wrap(result), base, this.platform));
    }
}
