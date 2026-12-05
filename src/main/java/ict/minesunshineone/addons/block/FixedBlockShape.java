package ict.minesunshineone.addons.block;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.event.*;
import java.util.*;

/** Server geometry shared by fixed-shape appliances; client carrier geometry is independent. */
public class FixedBlockShape implements BlockShape, Listener, AutoCloseable {
    private record Binding(BlockShape original, List<Object> states) { }
    private final Map<DelegatingBlock, Binding> bindings = new IdentityHashMap<>();
    private final Key id;
    private final Object shape;
    protected FixedBlockShape(String id, double[][] boxes) {
        this.id = Key.of(id);
        shape = Arrays.stream(boxes).map(box -> ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(
                box[0] / 16, box[1] / 16, box[2] / 16, box[3] / 16, box[4] / 16, box[5] / 16)))
                .reduce((first, second) -> ShapesProxy.INSTANCE.or(first, second)).orElseThrow();
    }
    @EventHandler public void reload(CraftEngineReloadEvent event) { bind(); }
    public void bind() {
        close(); var block = CraftEngineBlocks.byId(id); if (block == null) return;
        for (var state : block.getPossibleStates(new CompoundTag())) {
            Object raw = state.customBlockState().minecraftState(); Object owner = BlockStateUtils.getBlockOwner(raw);
            if (!(owner instanceof DelegatingBlock delegate)) throw new IllegalStateException("CE block cannot delegate its shape: " + id);
            bindings.computeIfAbsent(delegate, ignored -> new Binding(delegate.shapeDelegate().value(), new ArrayList<>())).states.add(raw);
            delegate.shapeDelegate().bindValue(this); ShapeStateCache.rebuildGeometry(raw);
        }
    }
    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object context) { return shape; }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) { return shape; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return shape; }
    @Override public void close() {
        bindings.forEach((block, binding) -> {
            // Reload can install a replacement delegate before the old listener is called.
            if (block.shapeDelegate().value() != this) return;
            block.shapeDelegate().bindValue(binding.original); binding.states.forEach(ShapeStateCache::rebuildGeometry);
        });
        bindings.clear();
    }
}
