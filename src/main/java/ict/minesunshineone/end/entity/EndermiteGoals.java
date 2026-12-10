package ict.minesunshineone.end.entity;

import ict.minesunshineone.addons.util.SourceItems;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.item.Items;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Endermite;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.function.BooleanSupplier;

/** Native TemptGoal supplies source movement without a plugin player scan or idle timer. */
final class EndermiteGoals {
    private static final MethodHandle GOAL_SELECTOR = resolveGoalSelector();

    private static MethodHandle resolveGoalSelector() {
        try {
            return MethodHandles.privateLookupIn(Mob.class, MethodHandles.lookup())
                    .findGetter(Mob.class, "goalSelector", GoalSelector.class);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native endermite temptation API changed", error);
        }
    }

    private static GoalSelector selector(Mob mob) {
        try {
            return (GoalSelector) GOAL_SELECTOR.invokeExact(mob);
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot read native mob goalSelector", error);
        }
    }

    Object attach(Endermite mob, BooleanSupplier enabled) {
        Attribute range = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("tempt_range"));
        if (range == null) {
            throw new IllegalStateException("Missing native temptation range attribute");
        }
        if (mob.getAttribute(range) == null) {
            mob.registerAttribute(range);
            mob.getAttribute(range).setBaseValue(10);
        }
        PathfinderMob raw = (PathfinderMob) BukkitAdaptor.adapt(mob).minecraftEntity();
        TemptGoal goal = new TemptGoal(
                raw,
                1.25d,
                stack -> enabled.getAsBoolean()
                        && stack.getItem() == Items.AMETHYST_SHARD
                        && SourceItems.id(ItemStackUtils.asCraftMirror(stack)).equals("minecraft:amethyst_shard"),
                false
        );
        selector(raw).addGoal(3, goal);
        return goal;
    }

    void remove(Endermite mob, Object goal) {
        Mob raw = (Mob) BukkitAdaptor.adapt(mob).minecraftEntity();
        selector(raw).removeGoal((Goal) goal);
    }
}
