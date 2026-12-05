package ict.minesunshineone.addons.block.entity.render;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.momirealms.craftengine.bukkit.entity.data.DisplayData;
import net.momirealms.craftengine.bukkit.util.EntityUtils;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.*;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityTypesProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.Vec3Proxy;
import org.bukkit.plugin.Plugin;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** CE owns tracking; block owners publish immutable frames and viewers only receive cached packets. */
public final class ItemDisplaySlots implements BlockEntityElement {
    public record Appearance(Item item, Vector3f scale, Quaternionf rotation, byte context, int brightness) {
        public Appearance { scale = new Vector3f(scale); rotation = new Quaternionf(rotation); }
    }
    public record Draw(Appearance appearance, Vector3f translation) {
        public Draw { translation = new Vector3f(translation); }
    }
    private record Slot(Draw draw, Object spawn, Object full, Object motion, long version, long appearanceVersion) { }
    private record Viewer(Player player, long[] frames, long[] appearances) { }
    private static final Map<UUID, Set<ItemDisplaySlots>> BY_PLAYER = new ConcurrentHashMap<>();
    private static final Map<Plugin, Set<ItemDisplaySlots>> BY_OWNER = new ConcurrentHashMap<>();
    private final Plugin owner;
    private volatile BlockPos pos;
    private final int[] ids;
    private final UUID[] uuids;
    private final Object[] remove;
    private final Object removeAll;
    private final long[] generations, appearances;
    private volatile boolean active;
    private final float viewRange;
    private final Map<UUID, Viewer> viewers = new ConcurrentHashMap<>();
    private volatile Slot[] frame;

    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size) {
        this(owner,pos,size,1f);
    }
    public ItemDisplaySlots(Plugin owner, BlockPos pos, int size,float viewRange) {
        if(!Float.isFinite(viewRange)||viewRange<=0)throw new IllegalArgumentException("View range must be positive and finite");
        this.owner = owner; this.pos = pos;this.viewRange=viewRange; ids = new int[size]; uuids = new UUID[size]; remove = new Object[size]; frame = new Slot[size];
        generations = new long[size]; appearances = new long[size];
        IntArrayList all = new IntArrayList();
        for (int i = 0; i < size; i++) {
            ids[i] = EntityUtils.ENTITY_COUNTER.incrementAndGet(); uuids[i] = UUID.randomUUID(); all.add(ids[i]);
            IntArrayList single = new IntArrayList(); single.add(ids[i]);
            remove[i] = ClientboundRemoveEntitiesPacketProxy.INSTANCE.newInstance(single);
        }
        removeAll = ClientboundRemoveEntitiesPacketProxy.INSTANCE.newInstance(all);
        activate();
    }
    public boolean hasViewers() { return !viewers.isEmpty(); }
    /** Moving owners rebase infrequently so display translations retain precision far from spawn. */
    public synchronized void relocate(BlockPos target) {
        BlockPos before=pos;if(before.equals(target))return;Slot[] previous=frame,next=new Slot[ids.length];pos=target;
        for(int i=0;i<next.length;i++)if(previous[i]!=null){var old=previous[i];var translation=new Vector3f(old.draw.translation).add(before.x()-target.x(),before.y()-target.y(),before.z()-target.z());var draw=new Draw(old.draw.appearance,translation);
            next[i]=new Slot(draw,spawn(i),metadata(i,draw,true),metadata(i,draw,false),++generations[i],++appearances[i]);}
        frame=next;
        for(UUID id:viewers.keySet())viewers.computeIfPresent(id,(key,viewer)->{viewer.player.sendPacket(removeAll,false);send(viewer,true);return viewer;});
    }
    private Object spawn(int index) {
        return ClientboundAddEntityPacketProxy.INSTANCE.newInstance(ids[index], uuids[index], pos.x() + 0.5, pos.y() + 0.5, pos.z() + 0.5,
                0, 0, EntityTypesProxy.ITEM_DISPLAY, 0, Vec3Proxy.ZERO, 0);
    }
    private Object metadata(int index, Draw draw, boolean full) {
        List<Object> data = new ArrayList<>();
        if (full) {
            Appearance appearance = draw.appearance;
            DisplayData.ItemDisplayData.ItemStack.addEntityData(appearance.item.minecraftItem(), data);
            DisplayData.ItemDisplayData.ItemTransform.addEntityData(appearance.context, data);
            DisplayData.ItemDisplayData.BrightnessOverride.addEntityData(appearance.brightness, data);
            DisplayData.ItemDisplayData.ViewRange.addEntityData(viewRange,data);
        }
        DisplayData.ItemDisplayData.Scale.addEntityData(draw.appearance.scale, data);
        DisplayData.ItemDisplayData.LeftRotation.addEntityData(draw.appearance.rotation, data);
        DisplayData.ItemDisplayData.Translation.addEntityData(draw.translation, data);
        DisplayData.ItemDisplayData.TransformationInterpolationDuration.addEntityData(3, data);
        DisplayData.ItemDisplayData.TransformationInterpolationDelay.addEntityData(0, data);
        return ClientboundSetEntityDataPacketProxy.INSTANCE.newInstance(ids[index], data);
    }
    public void publish(List<Draw> draws) {
        if (draws.size() > ids.length) throw new IllegalArgumentException("Too many display slots");
        Slot[] previous = frame, next = new Slot[ids.length];
        for (int i = 0; i < next.length; i++) {
            Draw draw = i < draws.size() ? draws.get(i) : null;
            Slot old = previous[i];
            if (draw == null) { if (old != null) generations[i]++; continue; }
            if (old != null && old.draw.equals(draw)) { next[i] = old; continue; }
            long version = ++generations[i];
            Appearance a = old == null ? null : old.draw.appearance, b = draw.appearance;
            long appearance = a == null || !Objects.equals(a.item, b.item) || a.context != b.context || a.brightness != b.brightness ? ++appearances[i] : appearances[i];
            next[i] = new Slot(draw, old == null ? spawn(i) : old.spawn, metadata(i, draw, true), metadata(i, draw, false), version, appearance);
        }
        frame = next;
        for (UUID id : viewers.keySet()) viewers.computeIfPresent(id, (key, viewer) -> { send(viewer, false); return viewer; });
    }
    private void send(Viewer viewer, boolean force) {
        Slot[] current = frame;
        List<Object> packets = new ArrayList<>();
        for (int i = 0; i < current.length; i++) {
            Slot slot = current[i];
            if (slot == null) {
                if (viewer.frames[i] != 0) packets.add(remove[i]);
                viewer.frames[i] = viewer.appearances[i] = 0;
            } else if (force || viewer.frames[i] != slot.version) {
                boolean spawned = force || viewer.frames[i] == 0;
                if (spawned) packets.add(slot.spawn);
                packets.add(spawned || viewer.appearances[i] != slot.appearanceVersion ? slot.full : slot.motion);
                viewer.frames[i] = slot.version; viewer.appearances[i] = slot.appearanceVersion;
            }
        }
        if (!packets.isEmpty()) viewer.player.sendPackets(packets, false);
    }
    @Override public synchronized void show(Player player) {
        if (!active || !owner.isEnabled()) return;
        viewers.compute(player.uuid(), (id, ignored) -> {
            Viewer viewer = new Viewer(player, new long[ids.length], new long[ids.length]);
            send(viewer, true); BY_PLAYER.computeIfAbsent(id, key -> ConcurrentHashMap.newKeySet()).add(this); return viewer;
        });
    }
    @Override public void update(Player player) { viewers.computeIfPresent(player.uuid(), (id, viewer) -> { if (viewer.player == player) send(viewer, false); return viewer; }); }
    private void forgetReverse(UUID id) {
        BY_PLAYER.computeIfPresent(id, (key, sets) -> { sets.remove(this); return sets.isEmpty() ? null : sets; });
    }
    @Override public void hide(Player player) {
        viewers.computeIfPresent(player.uuid(), (id, viewer) -> {
            if (viewer.player != player) return viewer;
            viewer.player.sendPacket(removeAll, false); forgetReverse(id); return null;
        });
    }
    @Override public synchronized void activate() {
        if (!owner.isEnabled()) return;
        active = true; BY_OWNER.computeIfAbsent(owner, key -> ConcurrentHashMap.newKeySet()).add(this);
    }
    @Override public synchronized void deactivate() {
        active = false;
        for (UUID id : viewers.keySet()) {
            viewers.computeIfPresent(id, (key, viewer) -> { viewer.player.sendPacket(removeAll, false); forgetReverse(id); return null; });
        }
        BY_OWNER.computeIfPresent(owner, (key, sets) -> { sets.remove(this); return sets.isEmpty() ? null : sets; });
    }
    public static void forget(UUID id, org.bukkit.entity.Player session) {
        Set<ItemDisplaySlots> slots = BY_PLAYER.get(id);
        if (slots != null) new ArrayList<>(slots).forEach(value -> value.viewers.computeIfPresent(id, (key, viewer) -> {
            if (viewer.player.platformPlayer() != session) return viewer;
            value.forgetReverse(id); return null;
        }));
    }
    public static void close(Plugin owner) {
        Set<ItemDisplaySlots> slots = BY_OWNER.remove(owner);
        if (slots != null) new ArrayList<>(slots).forEach(ItemDisplaySlots::deactivate);
    }
}
