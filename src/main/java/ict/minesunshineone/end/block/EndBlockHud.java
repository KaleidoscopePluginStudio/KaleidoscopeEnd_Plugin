package ict.minesunshineone.end.block;

import ict.minesunshineone.end.block.entity.ArchaeologyController;
import ict.minesunshineone.end.block.entity.DragonEggShellController;
import java.util.List;
import net.kaleidoscope.lib.hud.BlockHudAccess;
import net.kaleidoscope.lib.hud.BlockHudSnapshot;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Look-at BlockHUD provider for Kaleidoscope End interactive blocks. */
public final class EndBlockHud {
    private static final int ACCENT_VOID = 0xFFB455E6;
    private static final int COLOR_MUTED = 0xFFA6A0B8;
    private static final int MAX_SLOTS = 8;

    private EndBlockHud() {
    }

    public static BlockHudSnapshot provide(Player player, Block block, BlockFace face, Location hitLocation) {
        BlockHudAccess access = BlockHudAccess.target(player, block);
        var entity = access == null ? null : access.entity();
        if (entity == null) return null;
        DragonEggShellController shell = entity.controller.get(DragonEggShellController.class, 0);
        if (shell != null) {
            return provideDragonEggShell(player, shell);
        }
        ArchaeologyController archaeology = entity.controller.get(ArchaeologyController.class, 0);
        if (archaeology != null && ArchaeologyBehavior.from(entity.blockState) != null && archaeology.brushes() > 0) {
            return provideArchaeology(block, archaeology);
        }
        return null;
    }

    private static BlockHudSnapshot provideDragonEggShell(Player player, DragonEggShellController shell) {
        List<ItemStack> items = shell.snapshotItems();
        int usedSlots = items.size();
        int totalCount = 0;
        for (ItemStack stack : items) {
            totalCount += stack.getAmount();
        }
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder(
                        BlockHudSnapshot.tr("block.kaleidoscope_end.dragon_egg_shell", "龙蛋壳"))
                .accentColor(ACCENT_VOID)
                .bottomCounter(usedSlots + " / " + MAX_SLOTS);
        if (items.isEmpty()) {
            builder.line("空", COLOR_MUTED);
        } else {
            builder.subtitle(totalCount + " 件物品");
            boolean compact = items.size() > 4;
            for (ItemStack stack : items) {
                if (compact) {
                    builder.gridItem(player, stack);
                } else {
                    builder.item(player, stack);
                }
            }
        }
        return builder.build();
    }

    private static BlockHudSnapshot provideArchaeology(Block block, ArchaeologyController archaeology) {
        ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(block);
        String key = "block.kaleidoscope_end.suspicious_end_stone";
        String fallback = "可疑的末地石";
        if (state != null && !state.isEmpty()) {
            String path = state.owner().value().id().value();
            key = "block.kaleidoscope_end." + path;
            fallback = switch (path) {
                case "suspicious_purpur_block" -> "可疑的紫珀块";
                case "suspicious_dragon_egg" -> "可疑的龙蛋";
                default -> "可疑的末地石";
            };
        }
        int brushes = archaeology.brushes();
        return BlockHudSnapshot.builder(BlockHudSnapshot.tr(key, fallback))
                .accentColor(ACCENT_VOID)
                .bar("刷扫进度", brushes / 10.0f, ACCENT_VOID, brushes + " / 10")
                .build();
    }
}
