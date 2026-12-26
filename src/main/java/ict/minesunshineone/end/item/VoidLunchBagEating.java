package ict.minesunshineone.end.item;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import net.kaleidoscope.lib.item.Items;
import ict.minesunshineone.end.EndPlatform;
import ict.minesunshineone.end.effect.EndEffects;
import ict.minesunshineone.end.plugin.KaleidoscopeEndPlugin;
import net.kaleidoscope.cookery.recipe.DishCarriers;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Handles Void Lunch Bag eating/drinking lifecycle, 25% non-consumption roll,
 * container remainders, and Void Erosion stacking (strictly Folia region-safe).
 */
public final class VoidLunchBagEating {
    private static final float KEEP_FOOD_CHANCE = 0.25f;
    private static final float TICKS_PER_NUTRITION = 0.2f;
    private static final float TICKS_PER_SATURATION = 0.3f;
    private static final int MAX_EAT_PER_STACK = 64;
    private static final int MAX_TOTAL_CONSUMED_PER_MEAL = 64;
    private static final int START_GRACE_TICKS = 20;
    private static final int MAX_GROUND_DROPS_PER_DUMP = 32;

    private final KaleidoscopeEndPlugin plugin;
    private final EndPlatform platform;
    private final ThreadLocal<HashSet<UUID>> active = ThreadLocal.withInitial(HashSet::new);
    private final Set<UUID> eatingFormHolders = ConcurrentHashMap.newKeySet();

    public VoidLunchBagEating(KaleidoscopeEndPlugin plugin, EndPlatform platform) {
        this.plugin = plugin;
        this.platform = platform;
        ConsumptionService.instance().registerReplacement(plugin, 90, this::consume);
    }

    public boolean begin(Player player, InteractionHand hand, Item bag) {
        if (!ItemPolicy.consumable(VoidLunchBagContents.ID)) return false;
        List<Item> contents = VoidLunchBagContents.read(bag);
        VoidLunchBagContents.UseMode mode = VoidLunchBagContents.useMode(contents);
        if (mode == VoidLunchBagContents.UseMode.NONE) {
            return false;
        }
        Item eating = VoidLunchBagContents.toEatingForm(bag, mode);
        if (ItemUtils.isEmpty(eating)) {
            return false;
        }
        player.setItemInHand(hand, eating);
        org.bukkit.entity.Player bukkitPlayer = (org.bukkit.entity.Player) player.platformPlayer();
        this.eatingFormHolders.add(bukkitPlayer.getUniqueId());
        SafeScheduler.runEntityDelayed(this.plugin, bukkitPlayer, () -> cancelIfNotEating(bukkitPlayer), START_GRACE_TICKS);
        return true;
    }

    public boolean mayHoldEatingForm(org.bukkit.entity.Player player) {
        return !this.eatingFormHolders.isEmpty() && this.eatingFormHolders.contains(player.getUniqueId());
    }

    public void departed(org.bukkit.entity.Player player) {
        this.eatingFormHolders.remove(player.getUniqueId());
    }

    public boolean isConsuming(org.bukkit.entity.Player player) {
        HashSet<UUID> actors = this.active.get();
        boolean result = actors.contains(player.getUniqueId());
        if (actors.isEmpty()) {
            this.active.remove();
        }
        return result;
    }

    ItemStack consume(LivingEntity entity, ItemStack stack) {
        Item bag = VoidLunchBagContents.wrap(stack);
        if (!VoidLunchBagContents.isEatingForm(bag)) {
            return null;
        }
        if (!(entity instanceof org.bukkit.entity.Player player) || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isValid()) {
            return stack;
        }
        if (player.isDead()) {
            return ItemStack.empty();
        }
        HashSet<UUID> executing = this.active.get();
        if (!executing.add(player.getUniqueId())) {
            return stack;
        }
        EquipmentSlot hand = player.getActiveItemHand();
        AutoCloseable containerScope = ConsumptionService.instance().beginContainerManaged(player);
        try {
            ItemStack held = player.getInventory().getItem(hand);
            if (!stack.equals(held)) {
                return held;
            }
            List<Item> contents = VoidLunchBagContents.read(bag);
            if (contents.isEmpty() || !ItemPolicy.consumable(VoidLunchBagContents.ID)) {
                return ItemStackUtils.getBukkitStack(VoidLunchBagContents.toBagForm(bag, contents));
            }

            boolean foodFull = false;
            int totalConsumed = 0;
            for (Item stored : contents) {
                if (totalConsumed >= MAX_TOTAL_CONSUMED_PER_MEAL) {
                    break;
                }
                if (ItemUtils.isEmpty(stored)) {
                    continue;
                }
                if (!ItemPolicy.consumable(stored.id().asString())) {
                    continue;
                }
                ItemStack sample = ItemStackUtils.getBukkitStack(stored);
                EndPlatform.FoodStats foodStats = this.platform.foodStats(sample);
                if (foodStats != null) {
                    if (foodFull) {
                        continue;
                    }
                    int eatenTimes = 0;
                    while (!ItemUtils.isEmpty(stored) && eatenTimes < MAX_EAT_PER_STACK && totalConsumed < MAX_TOTAL_CONSUMED_PER_MEAL) {
                        if (player.isDead()) {
                            return finishAfterDeath(player, hand, bag, contents);
                        }
                        if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid()) {
                            return ItemStackUtils.getBukkitStack(VoidLunchBagContents.toBagForm(bag, contents));
                        }
                        ConsumeOutcome outcome = consumeOne(player, hand, bag, contents, stored);
                        if (outcome == ConsumeOutcome.DEAD) {
                            return finishAfterDeath(player, hand, bag, contents);
                        }
                        if (outcome == ConsumeOutcome.SLOT_CHANGED) {
                            return player.getInventory().getItem(hand);
                        }
                        if (outcome == ConsumeOutcome.ABORTED) {
                            return ItemStackUtils.getBukkitStack(VoidLunchBagContents.toBagForm(bag, contents));
                        }
                        if (outcome == ConsumeOutcome.CANCELLED) {
                            break;
                        }
                        addVoidErosion(player, foodStats);
                        eatenTimes++;
                        totalConsumed++;
                        if (player.getFoodLevel() >= 20) {
                            foodFull = true;
                            break;
                        }
                    }
                } else if (VoidLunchBagContents.POTION_KEY.equals(stored.vanillaId())
                        || VoidLunchBagContents.isCustomDrink(stored)) {
                    int cap = VoidLunchBagContents.POTION_KEY.equals(stored.vanillaId()) ? MAX_EAT_PER_STACK : 1;
                    for (int eatenTimes = 0; !ItemUtils.isEmpty(stored) && eatenTimes < cap && totalConsumed < MAX_TOTAL_CONSUMED_PER_MEAL; eatenTimes++) {
                        if (player.isDead()) {
                            return finishAfterDeath(player, hand, bag, contents);
                        }
                        if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid()) {
                            return ItemStackUtils.getBukkitStack(VoidLunchBagContents.toBagForm(bag, contents));
                        }
                        ConsumeOutcome outcome = consumeOne(player, hand, bag, contents, stored);
                        if (outcome == ConsumeOutcome.DEAD) {
                            return finishAfterDeath(player, hand, bag, contents);
                        }
                        if (outcome == ConsumeOutcome.SLOT_CHANGED) {
                            return player.getInventory().getItem(hand);
                        }
                        if (outcome == ConsumeOutcome.ABORTED) {
                            return ItemStackUtils.getBukkitStack(VoidLunchBagContents.toBagForm(bag, contents));
                        }
                        if (outcome == ConsumeOutcome.CANCELLED) {
                            break;
                        }
                        totalConsumed++;
                    }
                }
            }

            if (player.isDead()) {
                return finishAfterDeath(player, hand, bag, contents);
            }
            if (Bukkit.isOwnedByCurrentRegion(player) && player.isValid()) {
                ItemStack currentHand = player.getInventory().getItem(hand);
                if (!VoidLunchBagContents.isEatingForm(currentHand)) {
                    return currentHand == null || currentHand.isEmpty() ? ItemStack.empty() : currentHand;
                }
            }
            return ItemStackUtils.getBukkitStack(VoidLunchBagContents.toBagForm(bag, contents));
        } finally {
            try {
                containerScope.close();
            } catch (Exception ignored) {
                // Local ThreadLocal cleanup does not throw.
            }
            executing.remove(player.getUniqueId());
            if (executing.isEmpty()) {
                this.active.remove();
            }
            this.eatingFormHolders.remove(player.getUniqueId());
        }
    }

    private static ItemStack finishAfterDeath(org.bukkit.entity.Player player, EquipmentSlot hand,
                                              Item bag, List<Item> contents) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            return ItemStack.empty();
        }
        ItemStack currentHand = player.getInventory().getItem(hand);
        if (VoidLunchBagContents.isEatingForm(currentHand)) {
            return ItemStackUtils.getBukkitStack(VoidLunchBagContents.toBagForm(bag, contents));
        }
        return currentHand == null || currentHand.isEmpty() ? ItemStack.empty() : currentHand;
    }

    private enum ConsumeOutcome {
        CONSUMED,
        CANCELLED,
        SLOT_CHANGED,
        DEAD,
        ABORTED
    }

    private ConsumeOutcome consumeOne(org.bukkit.entity.Player player, EquipmentSlot hand,
                                      Item bag, List<Item> contents, Item stored) {
        Item one = stored.copyWithCount(1);
        ItemStack before = player.getInventory().getItem(hand).clone();
        PlayerItemConsumeEvent event = new PlayerItemConsumeEvent(player, ItemStackUtils.getBukkitStack(one), hand);
        Bukkit.getPluginManager().callEvent(event);
        if (player.isDead()) {
            return ConsumeOutcome.DEAD;
        }
        if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid()) {
            return ConsumeOutcome.ABORTED;
        }
        if (!before.equals(player.getInventory().getItem(hand))) {
            return ConsumeOutcome.SLOT_CHANGED;
        }
        if (event.isCancelled() || !ItemPolicy.consumable(event.getItem())) {
            return ConsumeOutcome.CANCELLED;
        }

        ItemStack eaten = event.getItem().asOne();
        ItemStack eventReplacement = event.getReplacement();
        boolean selfReturning = eventReplacement != null
                && !eventReplacement.isEmpty()
                && Items.id(eventReplacement).equals(Items.id(eaten));
        boolean keepFood = !selfReturning && ThreadLocalRandom.current().nextFloat() < KEEP_FOOD_CHANCE;
        if (!keepFood) {
            stored.shrink(1);
        }
        VoidLunchBagContents.write(bag, contents, false);
        ItemStack updatedHand = ItemStackUtils.getBukkitStack(bag);
        ItemStack expectedHand = updatedHand.clone();
        player.getInventory().setItem(hand, updatedHand);

        ItemStack result = this.platform.finishUsingItem(player, eaten);
        if (player.isDead()) {
            return ConsumeOutcome.DEAD;
        }
        if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid()) {
            return ConsumeOutcome.ABORTED;
        }
        if (!expectedHand.equals(player.getInventory().getItem(hand))) {
            return ConsumeOutcome.SLOT_CHANGED;
        }

        if (!keepFood) {
            ItemStack remainder = eventReplacement != null ? eventReplacement : result;
            if ((remainder == null || remainder.isEmpty()) && eventReplacement == null) {
                Key carrier = DishCarriers.of(Items.key(eaten));
                if (carrier != null) {
                    Item built = Item.byId(carrier);
                    if (!ItemUtils.isEmpty(built)) {
                        remainder = ItemStackUtils.getBukkitStack(built.copyWithCount(1));
                    }
                }
            }
            if (remainder != null && !remainder.isEmpty() && player.getGameMode() != GameMode.CREATIVE) {
                give(player, remainder, hand);
            }
        }
        return ConsumeOutcome.CONSUMED;
    }

    private void addVoidErosion(org.bukkit.entity.Player player, EndPlatform.FoodStats foodStats) {
        if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead()) {
            return;
        }
        float saturation = foodStats.nutrition() * foodStats.saturation() * 2.0f;
        int ticks = Math.round(foodStats.nutrition() * TICKS_PER_NUTRITION + saturation * TICKS_PER_SATURATION);
        if (ticks <= 0) {
            return;
        }
        EndEffects effects = this.plugin.effects();
        if (effects == null) {
            return;
        }
        int remaining = effects.remaining(player, EndEffects.VOID);
        int currentAmp = effects.amplifier(player, EndEffects.VOID);
        int amplifier = remaining > 0 && currentAmp >= 0 ? currentAmp : 0;
        int duration = (int) Math.min(Integer.MAX_VALUE, (long) remaining + ticks);
        effects.apply(player, EndEffects.VOID, duration, amplifier);
    }

    public void restore(org.bukkit.entity.Player bukkitPlayer) {
        if (!Bukkit.isOwnedByCurrentRegion(bukkitPlayer)) {
            return;
        }
        PlayerInventory inventory = bukkitPlayer.getInventory();
        ItemStack[] contents = inventory.getContents();
        boolean changed = false;

        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack stack = contents[slot];
            if (stack == null || stack.getType() != Material.PAPER) {
                continue;
            }
            Item wrapped = BukkitItemManager.instance().wrap(stack);
            if (!VoidLunchBagContents.isEatingForm(wrapped)) {
                continue;
            }
            Item bag = VoidLunchBagContents.toBagForm(wrapped);
            if (ItemUtils.isEmpty(bag)) {
                continue;
            }
            inventory.setItem(slot, ItemStackUtils.getBukkitStack(bag));
            changed = true;
        }

        ItemStack cursor = bukkitPlayer.getItemOnCursor();
        if (VoidLunchBagContents.isEatingForm(cursor)) {
            Item bag = VoidLunchBagContents.toBagForm(VoidLunchBagContents.wrap(cursor));
            if (!ItemUtils.isEmpty(bag)) {
                bukkitPlayer.setItemOnCursor(ItemStackUtils.getBukkitStack(bag));
                changed = true;
            }
        }

        this.eatingFormHolders.remove(bukkitPlayer.getUniqueId());
        if (changed) {
            bukkitPlayer.updateInventory();
        }
    }

    private void cancelIfNotEating(org.bukkit.entity.Player bukkitPlayer) {
        if (bukkitPlayer.isOnline() && Bukkit.isOwnedByCurrentRegion(bukkitPlayer) && !bukkitPlayer.isHandRaised()) {
            restore(bukkitPlayer);
        }
    }

    public void dropContents(org.bukkit.entity.Player bukkitPlayer, EquipmentSlot hand, Item bag) {
        if (!Bukkit.isOwnedByCurrentRegion(bukkitPlayer) || !bukkitPlayer.isValid()
                || bukkitPlayer.isDead() || bukkitPlayer.getGameMode() == GameMode.SPECTATOR
                || bag.count() != 1) {
            return;
        }
        List<Item> contents = VoidLunchBagContents.removeAll(bag);
        if (contents.isEmpty()) {
            return;
        }
        bukkitPlayer.getInventory().setItem(hand, ItemStackUtils.getBukkitStack(bag));
        List<Item> retained = new ArrayList<>();
        int groundDrops = 0;
        for (Item item : contents) {
            ItemStack leftover = tryInsertInventory(bukkitPlayer, ItemStackUtils.getBukkitStack(item), hand);
            if (leftover == null || leftover.isEmpty()) {
                continue;
            }
            if (groundDrops < MAX_GROUND_DROPS_PER_DUMP) {
                bukkitPlayer.getWorld().dropItemNaturally(bukkitPlayer.getLocation(), leftover);
                groundDrops++;
            } else {
                Item wrapped = VoidLunchBagContents.wrap(leftover);
                if (!ItemUtils.isEmpty(wrapped)) {
                    retained.add(wrapped);
                }
            }
        }
        if (!retained.isEmpty()) {
            ItemStack currentHand = bukkitPlayer.getInventory().getItem(hand);
            if (VoidLunchBagContents.isBag(currentHand) && currentHand.getAmount() == 1) {
                Item currentBag = VoidLunchBagContents.wrap(currentHand);
                List<Item> merged = VoidLunchBagContents.read(currentBag);
                List<Item> overflow = new ArrayList<>();
                for (Item item : retained) {
                    List<Item> snapshot = new ArrayList<>(merged.size());
                    for (Item existing : merged) {
                        if (!ItemUtils.isEmpty(existing)) {
                            snapshot.add(existing.copyWithCount(existing.count()));
                        }
                    }
                    int moved = VoidLunchBagContents.insert(merged, item);
                    if (moved > 0) {
                        Item probe = currentBag.copyWithCount(1);
                        VoidLunchBagContents.write(probe, merged, false);
                        if (VoidLunchBagContents.exceedsSerializedBudget(ItemStackUtils.getBukkitStack(probe))) {
                            merged = snapshot;
                            overflow.add(item);
                            continue;
                        }
                    }
                    if (moved < item.count()) {
                        overflow.add(item.copyWithCount(item.count() - moved));
                    }
                }
                VoidLunchBagContents.write(currentBag, merged);
                bukkitPlayer.getInventory().setItem(hand, ItemStackUtils.getBukkitStack(currentBag));
                for (Item extra : overflow) {
                    give(bukkitPlayer, ItemStackUtils.getBukkitStack(extra), hand);
                }
            } else {
                // Never re-give a detached bag copy when hand was modified; deliver retained items directly.
                for (Item item : retained) {
                    give(bukkitPlayer, ItemStackUtils.getBukkitStack(item), null);
                }
            }
        }
        playBundleSound(bukkitPlayer, Sound.ITEM_BUNDLE_DROP_CONTENTS);
    }

    public static void playBundleSound(org.bukkit.entity.Player player, Sound sound) {
        float pitch = 0.8f + ThreadLocalRandom.current().nextFloat() * 0.4f;
        player.playSound(player.getLocation(), sound, 0.8f, pitch);
    }

    public static void give(org.bukkit.entity.Player player, ItemStack value, EquipmentSlot reservedHand) {
        ItemStack leftover = tryInsertInventory(player, value, reservedHand);
        if (leftover != null && !leftover.isEmpty()) {
            player.getWorld().dropItemNaturally(player.getLocation(), leftover);
        }
    }

    private static ItemStack tryInsertInventory(org.bukkit.entity.Player player, ItemStack value, EquipmentSlot reservedHand) {
        if (value == null || value.isEmpty()) {
            return ItemStack.empty();
        }
        ItemStack remaining = value.clone();
        int reserved = reservedHand == EquipmentSlot.HAND ? player.getInventory().getHeldItemSlot() : -1;
        for (int slot = 0; slot < 36 && remaining.getAmount() > 0; slot++) {
            if (slot == reserved) {
                continue;
            }
            ItemStack current = player.getInventory().getItem(slot);
            if (current != null && current.isSimilar(remaining)) {
                int max = Math.min(current.getMaxStackSize(), player.getInventory().getMaxStackSize());
                int moved = Math.min(remaining.getAmount(), Math.max(0, max - current.getAmount()));
                if (moved > 0) {
                    current.setAmount(current.getAmount() + moved);
                    player.getInventory().setItem(slot, current);
                    remaining.setAmount(remaining.getAmount() - moved);
                }
            }
        }
        for (int slot = 0; slot < 36 && remaining.getAmount() > 0; slot++) {
            if (slot == reserved) {
                continue;
            }
            ItemStack current = player.getInventory().getItem(slot);
            if (current == null || current.isEmpty()) {
                player.getInventory().setItem(slot, remaining);
                return ItemStack.empty();
            }
        }
        return remaining.getAmount() > 0 ? remaining : ItemStack.empty();
    }
}
