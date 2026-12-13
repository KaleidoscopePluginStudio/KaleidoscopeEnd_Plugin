package ict.minesunshineone.end.item;

import ict.minesunshineone.end.EndPlatform;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import net.kaleidoscope.cookery.block.behavior.FruitBasketBehavior;
import net.kaleidoscope.cookery.block.entity.FruitBasketController;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.world.BukkitWorldManager;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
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
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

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
        CEWorld ceWorld = BukkitWorldManager.instance().getWorld(block.getWorld().getUID()).storageWorld();
        BlockEntity blockEntity = ceWorld.getBlockEntityAtIfLoaded(new BlockPos(block.getX(), block.getY(), block.getZ()));
        if (blockEntity == null || !blockEntity.isValid()) {
            return;
        }
        FruitBasketController controller = blockEntity.controller.get(FruitBasketController.class, 0);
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
            for (int i = 0; i < slots; i++) {
                Item stack = controller.getSlot(i);
                if (!ItemUtils.isEmpty(stack) && VoidLunchBagContents.canAdd(stack, this.platform)) {
                    VoidLunchBagContents.insert(bagContents, stack);
                    controller.setSlot(i, Item.empty());
                }
            }
            VoidLunchBagContents.write(bag, bagContents);
            player.getInventory().setItem(hand, ItemStackUtils.getBukkitStack(bag));
            swingHand(player, hand);
            VoidLunchBagEating.playBundleSound(player, Sound.ITEM_BUNDLE_DROP_CONTENTS);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player owner) || !Bukkit.isOwnedByCurrentRegion(owner)) {
            return;
        }
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();

        if (VoidLunchBagContents.isEatingForm(current) || VoidLunchBagContents.isEatingForm(cursor)) {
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
        InventoryType.SlotType slotType = event.getSlotType();
        if (event.getClickedInventory() == null
                || (slotType != InventoryType.SlotType.CONTAINER && slotType != InventoryType.SlotType.QUICKBAR)) {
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
            VoidLunchBagContents.insert(contents, other);
            VoidLunchBagContents.write(bag, contents);
            ItemStack bagStack = ItemStackUtils.getBukkitStack(bag);
            if (bagInSlot) {
                event.setCurrentItem(bagStack);
                event.getView().setCursor(null);
            } else {
                event.getView().setCursor(bagStack);
                event.setCurrentItem(null);
            }
            VoidLunchBagEating.playBundleSound(owner, Sound.ITEM_BUNDLE_INSERT);
        }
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
    public void onDrop(PlayerDropItemEvent event) {
        if (VoidLunchBagContents.isEatingForm(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            this.eating.restore(event.getPlayer());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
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
