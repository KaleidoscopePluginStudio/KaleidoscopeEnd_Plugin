package ict.minesunshineone.end.item;

import org.bukkit.inventory.EquipmentSlot;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Suppresses the companion air-use packet in the actor tick that already settled a pour. */
public final class DragonBreathPourFence {
    private record Hand(UUID actor, EquipmentSlot slot) { }
    private record Pour(UUID world, int selectedSlot, int actorTick) { }
    private final ConcurrentMap<Hand, Pour> recent = new ConcurrentHashMap<>();

    public void settled(UUID actor, UUID world, EquipmentSlot hand, int selectedSlot, int actorTick) {
        recent.put(new Hand(actor, hand), new Pour(world, selectedSlot, actorTick));
    }

    public boolean suppress(UUID actor, UUID world, EquipmentSlot hand, int selectedSlot, int actorTick) {
        var key = new Hand(actor, hand);
        var previous = recent.get(key);
        if (previous == null) return false;
        if (!previous.world.equals(world) || previous.actorTick != actorTick) {
            recent.remove(key, previous);
            return false;
        }
        return previous.selectedSlot == selectedSlot;
    }

    public void departed(UUID actor) {
        recent.remove(new Hand(actor, EquipmentSlot.HAND));
        recent.remove(new Hand(actor, EquipmentSlot.OFF_HAND));
    }
    public void unloaded(UUID world) { recent.entrySet().removeIf(e -> e.getValue().world.equals(world)); }
    public void clear() { recent.clear(); }
}
