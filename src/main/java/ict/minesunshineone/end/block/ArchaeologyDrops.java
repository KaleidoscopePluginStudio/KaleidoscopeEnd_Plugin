package ict.minesunshineone.end.block;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import org.bukkit.Location;
import org.bukkit.block.BlockState;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.event.CraftEventFactory;
import org.bukkit.entity.Player;

import java.util.List;

/** Native unspawned item and BlockDropItemEvent keep cancellation/replacement behavior. */
public final class ArchaeologyDrops {
    private ArchaeologyDrops() {
    }

    public static void drop(Location at, BlockState previous, Player actor, Direction face, Item loot) {
        Location point = at.clone().add(face.stepX() + 0.5, face.stepY() + 0.625, face.stepZ() + 0.5);
        Level level = (Level) BukkitAdaptor.adapt(at.getWorld()).minecraftWorld();
        ItemEntity entity = new ItemEntity(level, point.getX(), point.getY(), point.getZ(), (ItemStack) loot.minecraftItem());
        entity.setDeltaMovement(Vec3.ZERO);
        ServerPlayer nativePlayer = (ServerPlayer) ((CraftEntity) actor).getHandle();
        CraftEventFactory.handleBlockDropItemEvent(at.getBlock(), previous, nativePlayer, List.of(entity));
    }
}
