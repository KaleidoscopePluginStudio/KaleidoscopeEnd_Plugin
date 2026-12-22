package ict.minesunshineone.end;

import ict.minesunshineone.end.effect.EndEffects;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import org.bukkit.Location;
import org.bukkit.block.BlockState;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Endermite;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Strongly typed boundary between Paper-1.21.1-clean End main code and multi-version NMS/ByteBuddy compat adapters.
 */
public interface EndPlatform {
    interface ActiveHook extends AutoCloseable {
        void syncActive();

        @Override
        void close();
    }

    interface ArchaeologyBrushHook extends AutoCloseable {
        Object createAdapter(Object blockPos, Function<Object[], Boolean> brushCallback);

        @Override
        void close();
    }

    record FoodStats(int nutrition, float saturation) { }

    static EndPlatform load() {
        try {
            return (EndPlatform) Class.forName("ict.minesunshineone.end.compat.EndPlatformImpl")
                    .getDeclaredConstructor()
                    .newInstance();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot load End multi-version compat adapter", error);
        }
    }

    Object damageCausingEntity(Object nativeDamageSource);

    Object damageDirectEntity(Object nativeDamageSource);

    boolean isFallDamage(DamageSource source);

    long levelGameTime(Object nativeLevel);

    void disableFallingDrop(Object nativeFallingBlockEntity);

    boolean canFitInsideContainer(ItemStack stack);

    ItemStack finishUsingItem(Player player, ItemStack single);

    FoodStats foodStats(ItemStack stack);

    void dropArchaeologyLoot(Location at, BlockState previous, Player actor, Direction face, Item loot);

    boolean boneMealTransactionAvailable(Object nativeServerLevel);

    Object useItemOn(Object nativeItemStack, Object nativeUseOnContext);

    boolean hasKeyCooldown(Player player, String namespacedKey, org.bukkit.Material fallbackMaterial);

    void setKeyCooldown(Player player, String namespacedKey, org.bukkit.Material fallbackMaterial, int ticks);

    void setCloudOwner(AreaEffectCloud cloud, Object nativeOwner);

    Object attachEndermiteTemptGoal(Endermite mob, BooleanSupplier enabled);

    void removeEndermiteTemptGoal(Endermite mob, Object goal);

    boolean isChangedDimensionRemoval(Entity entity);

    ArchaeologyBrushHook installArchaeologyHook(JavaPlugin plugin);

    AutoCloseable installConchHook(boolean doubleRoll, java.util.List<String> bonusIds);

    AutoCloseable installDragonBreathBucketHook(BiFunction<Object, Object, Boolean> collectCallback);

    ActiveHook installEndEffectHooks(Predicate<UUID> voidActive, Predicate<Object> voidDamage, BooleanSupplier voidNeeded);

    ActiveHook installDreamHooks(EndEffects effects, java.util.Set<UUID> dreamPlayers, BooleanSupplier dreamActive);

    AutoCloseable installDragonToothSickleEnchanting(JavaPlugin plugin, boolean conchActive);
}
