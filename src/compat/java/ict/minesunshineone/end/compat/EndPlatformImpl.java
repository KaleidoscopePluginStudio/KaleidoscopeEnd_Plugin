package ict.minesunshineone.end.compat;

import ict.minesunshineone.end.EndPlatform;
import ict.minesunshineone.end.effect.EndEffects;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.kaleidoscope.lib.compat.RegistryCompat;
import net.kaleidoscope.lib.util.compat.CapturedBlockWrite;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.damage.CraftDamageSourceProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.BlockState;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.event.CraftEventFactory;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Endermite;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Multi-version (1.21.1-26.3) NMS and ByteBuddy adapter for Kaleidoscope End. */
public final class EndPlatformImpl implements EndPlatform {
    private static final MethodHandle GOAL_SELECTOR = resolveGoalSelector();
    private static final MethodHandle GET_REMOVAL_REASON = resolveRemovalReason();
    private static final Attribute TEMPT_RANGE = RegistryCompat.attribute("tempt_range", "generic.tempt_range");

    private static MethodHandle resolveGoalSelector() {
        try {
            return MethodHandles.privateLookupIn(Mob.class, MethodHandles.lookup())
                    .findGetter(Mob.class, "goalSelector", GoalSelector.class);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native endermite temptation API changed", error);
        }
    }

    private static MethodHandle resolveRemovalReason() {
        try {
            return MethodHandles.publicLookup().unreflect(Entity.class.getMethod("getRemovalReason"))
                    .asType(MethodType.methodType(Object.class, Entity.class));
        } catch (ReflectiveOperationException absentOnOlderPaper) {
            return null;
        }
    }

    private static GoalSelector selector(Mob mob) {
        try {
            return (GoalSelector) GOAL_SELECTOR.invokeExact(mob);
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot read native mob goalSelector", error);
        }
    }

    @Override
    public Object damageCausingEntity(Object nativeDamageSource) {
        return ((net.minecraft.world.damagesource.DamageSource) nativeDamageSource).getEntity();
    }

    @Override
    public Object damageDirectEntity(Object nativeDamageSource) {
        return ((net.minecraft.world.damagesource.DamageSource) nativeDamageSource).getDirectEntity();
    }

    @Override
    public boolean isFallDamage(DamageSource source) {
        return ((net.minecraft.world.damagesource.DamageSource) CraftDamageSourceProxy.INSTANCE.getHandle(source))
                .is(DamageTypeTags.IS_FALL);
    }

    @Override
    public long levelGameTime(Object nativeLevel) {
        return ((Level) nativeLevel).getGameTime();
    }

    @Override
    public void disableFallingDrop(Object nativeFallingBlockEntity) {
        ((FallingBlockEntity) nativeFallingBlockEntity).disableDrop();
    }

    @Override
    public boolean canFitInsideContainer(ItemStack stack) {
        return ((net.minecraft.world.item.Item) ItemStackProxy.INSTANCE.getItem(ItemStackUtils.unwrap(stack)))
                .canFitInsideContainerItems();
    }

    @Override
    public ItemStack finishUsingItem(Player player, ItemStack single) {
        net.minecraft.world.item.ItemStack raw = (net.minecraft.world.item.ItemStack) ItemStackUtils.unwrap(single);
        ServerPlayer nativePlayer = (ServerPlayer) ((CraftEntity) player).getHandle();
        net.minecraft.world.item.ItemStack result = raw.finishUsingItem(
                ((net.minecraft.world.entity.Entity) nativePlayer).level(), nativePlayer);
        return ItemStackUtils.getBukkitStack(result);
    }

    @Override
    public FoodStats foodStats(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        net.minecraft.world.item.ItemStack raw = (net.minecraft.world.item.ItemStack) ItemStackUtils.unwrap(stack);
        net.minecraft.world.food.FoodProperties props = raw.get(net.minecraft.core.component.DataComponents.FOOD);
        return props == null ? null : new FoodStats(props.nutrition(), props.saturation());
    }

    @Override
    public void dropArchaeologyLoot(Location at, BlockState previous, Player actor, Direction face, Item loot) {
        Location point = at.clone().add(face.stepX() + 0.5, face.stepY() + 0.625, face.stepZ() + 0.5);
        Level level = (Level) BukkitAdaptor.adapt(at.getWorld()).minecraftWorld();
        ItemEntity entity = new ItemEntity(level, point.getX(), point.getY(), point.getZ(),
                (net.minecraft.world.item.ItemStack) loot.minecraftItem());
        entity.setDeltaMovement(Vec3.ZERO);
        ServerPlayer nativePlayer = (ServerPlayer) ((CraftEntity) actor).getHandle();
        CraftEventFactory.handleBlockDropItemEvent(at.getBlock(), previous, nativePlayer, List.of(entity));
    }

    @Override
    public boolean boneMealTransactionAvailable(Object nativeServerLevel) {
        return !VersionHelper.hasFoliaPatch || CapturedBlockWrite.isTransactionIdle(nativeServerLevel);
    }

    @Override
    public Object useItemOn(Object nativeItemStack, Object nativeUseOnContext) {
        return ((net.minecraft.world.item.ItemStack) nativeItemStack).useOn((UseOnContext) nativeUseOnContext);
    }

    @Override
    public boolean hasKeyCooldown(Player player, String namespacedKey, Material fallbackMaterial) {
        return ItemCompat.hasKeyCooldown(player, namespacedKey, fallbackMaterial);
    }

    @Override
    public void setKeyCooldown(Player player, String namespacedKey, Material fallbackMaterial, int ticks) {
        ItemCompat.setKeyCooldown(player, namespacedKey, fallbackMaterial, ticks);
    }

    @Override
    public void setCloudOwner(AreaEffectCloud cloud, Object nativeOwner) {
        ((net.minecraft.world.entity.AreaEffectCloud) BukkitAdaptor.adapt(cloud).minecraftEntity())
                .setOwner((net.minecraft.world.entity.LivingEntity) nativeOwner);
    }

    @Override
    public Object attachEndermiteTemptGoal(Endermite mob, BooleanSupplier enabled) {
        Attribute range = TEMPT_RANGE;
        // 1.21.1 TemptGoal has a fixed 10-block range; its attribute does not exist yet.
        if (range == null && VersionHelper.isOrAbove1_21_2) {
            throw new IllegalStateException("Missing native temptation range attribute");
        }
        if (range != null && mob.getAttribute(range) == null) {
            mob.registerAttribute(range);
            mob.getAttribute(range).setBaseValue(10);
        }
        PathfinderMob raw = (PathfinderMob) BukkitAdaptor.adapt(mob).minecraftEntity();
        TemptGoal goal = new TemptGoal(
                raw,
                1.25d,
                stack -> enabled.getAsBoolean()
                        && stack.getItem() == Items.AMETHYST_SHARD
                        && net.kaleidoscope.lib.item.Items.id(ItemStackUtils.asCraftMirror(stack)).equals("minecraft:amethyst_shard"),
                false
        );
        selector(raw).addGoal(3, goal);
        return goal;
    }

    @Override
    public void removeEndermiteTemptGoal(Endermite mob, Object goal) {
        Mob raw = (Mob) BukkitAdaptor.adapt(mob).minecraftEntity();
        selector(raw).removeGoal((Goal) goal);
    }

    @Override
    public boolean isChangedDimensionRemoval(Entity entity) {
        if (GET_REMOVAL_REASON != null) {
            try {
                Object reason = GET_REMOVAL_REASON.invokeExact(entity);
                return reason instanceof Enum<?> value && value.name().equals("CHANGED_DIMENSION");
            } catch (Throwable error) {
                throw new IllegalStateException("Cannot read entity removal reason", error);
            }
        }
        return ((CraftEntity) entity).getHandle().getRemovalReason()
                == net.minecraft.world.entity.Entity.RemovalReason.CHANGED_DIMENSION;
    }

    @Override
    public ArchaeologyBrushHook installArchaeologyHook(JavaPlugin plugin) {
        return new ArchaeologyNative(plugin);
    }

    @Override
    public AutoCloseable installConchHook(boolean doubleRoll, java.util.List<String> bonusIds) {
        ConchEnchantingCompat enchanting = new ConchEnchantingCompat(doubleRoll, bonusIds);
        return new ConchMenuHook(enchanting::modify);
    }

    @Override
    public AutoCloseable installDragonBreathBucketHook(BiFunction<Object, Object, Boolean> collectCallback) {
        return new DragonBreathBucketHook(collectCallback);
    }

    @Override
    public ActiveHook installEndEffectHooks(Predicate<UUID> voidActive, Predicate<Object> voidDamage, BooleanSupplier voidNeeded) {
        return new EndEffectHooks(voidActive, voidDamage, voidNeeded);
    }

    @Override
    public ActiveHook installDreamHooks(EndEffects effects, java.util.Set<UUID> dreamPlayers, BooleanSupplier dreamActive) {
        return new DreamHooks(effects, dreamPlayers, dreamActive);
    }

    @Override
    public AutoCloseable installDragonToothSickleEnchanting(JavaPlugin plugin, boolean conchActive) {
        return new DragonToothSickleEnchantCompat(plugin, conchActive);
    }
}
