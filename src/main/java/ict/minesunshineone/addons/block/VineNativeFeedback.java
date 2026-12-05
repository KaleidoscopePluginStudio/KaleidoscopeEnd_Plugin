package ict.minesunshineone.addons.block;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelAccessorProxy;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;

/** The source berry vines share native drops, picking feedback and growing-plant shearing. */
final class VineNativeFeedback {
    private static final Class<?> LEVEL = type("net.minecraft.world.level.Level"), ACCESS = LevelAccessorProxy.CLASS;
    private static final Class<?> POS = type("net.minecraft.core.BlockPos"), ENTITY = type("net.minecraft.world.entity.Entity");
    private static final Class<?> STATE = type("net.minecraft.world.level.block.state.BlockState"), ITEM = type("net.minecraft.world.item.ItemStack");
    private static final Class<?> ITEM_INSTANCE = type("net.minecraft.world.item.ItemInstance"), HOLDER = type("net.minecraft.core.Holder");
    private static final Class<?> SOUND = type("net.minecraft.sounds.SoundEvent"), SOURCE = type("net.minecraft.sounds.SoundSource");
    private static final Class<?> GAME_EVENT = type("net.minecraft.world.level.gameevent.GameEvent"), CONTEXT = type(GAME_EVENT.getName() + "$Context");
    private static final Class<?> CRITERIA = type("net.minecraft.advancements.triggers.CriteriaTriggers"), USED_LOCATION = type("net.minecraft.advancements.triggers.ItemUsedOnLocationTrigger");
    private static final Object CHANGED = field(GAME_EVENT, "BLOCK_CHANGE"), BLOCKS = field(SOURCE, "BLOCKS");
    private static final Class<?> SOUNDS = type("net.minecraft.sounds.SoundEvents");
    private static final Object PICK = field(SOUNDS, "CAVE_VINES_PICK_BERRIES"), CROP = field(SOUNDS, "GROWING_PLANT_CROP");
    private static final Object USED = field(CRITERIA, "ITEM_USED_ON_BLOCK");
    private static final MethodHandle SOUND_AT = link(LEVEL, "playSound", false, void.class, ENTITY, POS, SOUND, SOURCE, float.class, float.class);
    private static final MethodHandle GAME_AT = link(ACCESS, "gameEvent", false, void.class, HOLDER, POS, CONTEXT);
    private static final MethodHandle CONTEXT_OF = link(CONTEXT, "of", true, CONTEXT, ENTITY, STATE);
    private static final MethodHandle POP = link(type("net.minecraft.world.level.block.Block"), "popResource", true, void.class, LEVEL, POS, ITEM);
    private static final MethodHandle COPY = link(type("org.bukkit.craftbukkit.inventory.CraftItemStack"), "asNMSCopy", true, ITEM, ItemStack.class);
    private static final MethodHandle FLOAT = link(type("net.minecraft.util.RandomSource"), "nextFloat", false, float.class);
    private static final Class<?> PLANT_HEAD = type("net.minecraft.world.level.block.GrowingPlantHeadBlock");
    private static final MethodHandle MAX_AGE = link(PLANT_HEAD, "isMaxAge", false, boolean.class, STATE);
    private static final MethodHandle TRIGGER = link(USED_LOCATION, "trigger", false, void.class, type("net.minecraft.server.level.ServerPlayer"), POS, ITEM_INSTANCE);

    private VineNativeFeedback() {}

    static void harvested(Object level, Object pos, Player actor, Object replacement, List<ItemStack> drops) {
        try {
            for (ItemStack drop : drops) if (drop != null && !drop.isEmpty()) POP.invokeExact(level, pos, (Object) COPY.invokeExact((Object) drop));
            float pitch = .8f + (float) FLOAT.invokeExact(LevelAccessorProxy.INSTANCE.getRandom(level)) * (1.2f - .8f);
            sound(level, null, pos, PICK, pitch);
            changed(level, pos, actor, replacement);
        } catch (Throwable error) { throw new IllegalStateException("Native vine harvesting feedback failed", error); }
    }

    static void beforeShear(Player actor, Object pos, ItemStack shears) {
        try { TRIGGER.invokeExact(USED, BukkitAdaptor.adapt(actor).minecraftEntity(), pos, (Object) COPY.invokeExact((Object) shears)); }
        catch (Throwable error) { throw new IllegalStateException("Native vine shears criterion failed", error); }
    }

    static void sheared(Object level, Object pos, Player actor, Object replacement, Object visualBefore) {
        try {
            // The Nether carriers can predict this sound in the stock client. Dream berries use a
            // sugar-cane carrier, so its acting player still needs the server cue.
            Object visualBlock = BlockStateUtils.getBlockOwner(visualBefore);
            boolean predicts = PLANT_HEAD.isInstance(visualBlock) && !(boolean) MAX_AGE.invokeExact(visualBlock,visualBefore);
            sound(level, predicts ? BukkitAdaptor.adapt(actor).minecraftEntity() : null, pos, CROP, 1f);
            changed(level, pos, actor, replacement);
        } catch (Throwable error) { throw new IllegalStateException("Native vine clipping feedback failed", error); }
    }

    private static void sound(Object level, Object except, Object pos, Object sound, float pitch) throws Throwable {
        SOUND_AT.invokeExact(level, except, pos, sound, BLOCKS, 1f, pitch);
    }

    private static void changed(Object level, Object pos, Player actor, Object replacement) throws Throwable {
        Object entity = actor == null ? null : BukkitAdaptor.adapt(actor).minecraftEntity();
        var context = (Object) CONTEXT_OF.invokeExact(entity, replacement);
        GAME_AT.invokeExact(level, CHANGED, pos, context);
    }

    private static Class<?> type(String name) {
        try { return Class.forName(name); }
        catch (ClassNotFoundException error) { throw new ExceptionInInitializerError(error); }
    }

    private static Object field(Class<?> type, String name) {
        try { return type.getField(name).get(null); }
        catch (ReflectiveOperationException error) { throw new ExceptionInInitializerError(error); }
    }

    private static MethodHandle link(Class<?> owner, String name, boolean isStatic, Class<?> result, Class<?>... args) {
        try {
            var signature = MethodType.methodType(result, args);
            var lookup = MethodHandles.publicLookup();
            var handle = isStatic ? lookup.findStatic(owner, name, signature) : lookup.findVirtual(owner, name, signature);
            var erased = handle.type();
            if (!result.isPrimitive()) erased = erased.changeReturnType(Object.class);
            for (int i = 0; i < erased.parameterCount(); i++) if (!erased.parameterType(i).isPrimitive()) erased = erased.changeParameterType(i, Object.class);
            return handle.asType(erased);
        } catch (ReflectiveOperationException error) { throw new ExceptionInInitializerError(error); }
    }
}
