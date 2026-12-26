package ict.minesunshineone.end.block;

import io.papermc.paper.event.block.DragonEggFormEvent;
import net.kaleidoscope.lib.combat.RangedActors;
import net.kaleidoscope.lib.item.Items;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Paper's egg-formation event replaces the source Mixin; inventory work follows the killer's region. */
public final class ArchaeologyAcquisition implements Listener {
    public static final String EGG = "kaleidoscope_end:suspicious_dragon_egg";
    private final JavaPlugin plugin;
    private final BooleanSupplier generation;
    private final BooleanSupplier inventoryConversion;

    public ArchaeologyAcquisition(JavaPlugin plugin) {
        this(plugin, () -> true);
    }

    public ArchaeologyAcquisition(JavaPlugin plugin, BooleanSupplier enabled) {
        this(plugin, enabled, enabled);
    }

    public ArchaeologyAcquisition(JavaPlugin plugin, BooleanSupplier generation, BooleanSupplier inventoryConversion) {
        this.plugin = plugin;
        this.generation = Objects.requireNonNull(generation);
        this.inventoryConversion = Objects.requireNonNull(inventoryConversion);
    }

    private boolean inventoryConversionActive() {
        return this.plugin.isEnabled() && this.inventoryConversion.getAsBoolean();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void egg(DragonEggFormEvent event) {
        if (!this.plugin.isEnabled() || !this.generation.getAsBoolean()
                || event.getNewState().getType() != Material.DRAGON_EGG
                || !Bukkit.isOwnedByCurrentRegion(event.getBlock().getLocation())) {
            return;
        }
        BlockDefinition block = CraftEngineBlocks.byId(Key.of(EGG));
        if (block != null) {
            event.getNewState().setBlockData(CraftEngineBlocks.getBukkitBlockData(block.defaultState()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void dragon(EntityDeathEvent event) {
        if (event.getEntityType() != EntityType.ENDER_DRAGON
                || !inventoryConversionActive()
                || !(RangedActors.attacker(event.getDamageSource()) instanceof Player actor)) {
            return;
        }
        Runnable convert = () -> {
            if (!inventoryConversionActive() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid() || actor.isDead()) {
                return;
            }
            PlayerInventory inventory = actor.getInventory();
            int size = inventory.getStorageContents().length;
            for (int slot = 0; slot < size; slot++) {
                if (!Bukkit.isOwnedByCurrentRegion(actor)) {
                    return;
                }
                ItemStack original = inventory.getItem(slot);
                if (original == null
                        || original.getType() != Material.DRAGON_EGG
                        || original.hasItemMeta()
                        || !Items.key(original).equals(Key.of("minecraft:dragon_egg"))) {
                    continue;
                }
                original = original.clone();
                ItemStack replacement = Items.create(EGG, original.getAmount());
                if (replacement != null && inventoryConversionActive()
                        && Bukkit.isOwnedByCurrentRegion(actor)
                        && Objects.equals(inventory.getItem(slot), original)) {
                    inventory.setItem(slot, replacement);
                }
            }
        };
        if (Bukkit.isOwnedByCurrentRegion(actor)) {
            convert.run();
        } else {
            actor.getScheduler().run(this.plugin, task -> convert.run(), null);
        }
    }
}
