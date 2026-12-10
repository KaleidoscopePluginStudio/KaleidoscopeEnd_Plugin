package ict.minesunshineone.addons.block;

import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** The source berry vines share native drops, picking feedback and growing-plant shearing. */
final class VineNativeFeedback {
    private VineNativeFeedback() {
    }

    static void harvested(Object level, Object pos, Player actor, Object replacement, List<ItemStack> drops) {
        Level nativeLevel = (Level) level;
        BlockPos nativePos = (BlockPos) pos;
        for (ItemStack drop : drops) {
            if (drop != null && !drop.isEmpty()) {
                Block.popResource(nativeLevel, nativePos, CraftItemStack.asNMSCopy(drop));
            }
        }
        float pitch = 0.8f + nativeLevel.getRandom().nextFloat() * (1.2f - 0.8f);
        sound(nativeLevel, null, nativePos, SoundEvents.CAVE_VINES_PICK_BERRIES, pitch);
        changed(nativeLevel, nativePos, actor, (BlockState) replacement);
    }

    static void beforeShear(Player actor, Object pos, ItemStack shears) {
        CriteriaTriggers.ITEM_USED_ON_BLOCK.trigger(
                (ServerPlayer) BukkitAdaptor.adapt(actor).minecraftEntity(),
                (BlockPos) pos,
                CraftItemStack.asNMSCopy(shears)
        );
    }

    static void sheared(Object level, Object pos, Player actor, Object replacement, Object visualBefore) {
        // The Nether carriers can predict this sound in the stock client. Dream berries use a
        // sugar-cane carrier, so its acting player still needs the server cue.
        BlockState beforeState = (BlockState) visualBefore;
        boolean predicts = beforeState.getBlock() instanceof GrowingPlantHeadBlock head && !head.isMaxAge(beforeState);
        Entity except = predicts ? (Entity) BukkitAdaptor.adapt(actor).minecraftEntity() : null;
        Level nativeLevel = (Level) level;
        BlockPos nativePos = (BlockPos) pos;
        sound(nativeLevel, except, nativePos, SoundEvents.GROWING_PLANT_CROP, 1f);
        changed(nativeLevel, nativePos, actor, (BlockState) replacement);
    }

    private static void sound(Level level, Entity except, BlockPos pos, SoundEvent sound, float pitch) {
        level.playSound(except, pos, sound, SoundSource.BLOCKS, 1f, pitch);
    }

    private static void changed(LevelAccessor level, BlockPos pos, Player actor, BlockState replacement) {
        Entity entity = actor == null ? null : (Entity) BukkitAdaptor.adapt(actor).minecraftEntity();
        level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(entity, replacement));
    }
}
