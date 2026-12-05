package ict.minesunshineone.kaleidoscope.worldgen;

import it.unimi.dsi.fastutil.objects.Reference2LongMap;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.world.BukkitWorldManager;
import net.momirealms.craftengine.bukkit.world.gen.ConditionalFeature;
import net.momirealms.craftengine.bukkit.world.gen.CraftEngineFeatures;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.core.HolderProxy;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/** Reuses CE's parsed features and exact biome predicates, but runs them in their source decoration steps. */
public final class SourceFeatureDecoration implements AutoCloseable, Listener {
    public record Profile(Key key, int step, int slot, Supplier<String> label) {
        public Profile(String id, String step, int slot) {
            this(Key.of(id), stage(step), slot, () -> id);
        }
    }
    private static final String LEVEL = "net.minecraft.world.level.WorldGenLevel";
    private static final String POSITION = "net.minecraft.core.BlockPos";
    private static final String PLACED = "net.minecraft.world.level.levelgen.placement.PlacedFeature";
    private static final String WORLD_RANDOM = "net.minecraft.world.level.levelgen.WorldgenRandom";
    private static final MethodHandle FEATURES = method("net.minecraft.world.level.biome.FeatureSorter$StepFeatureData", "features", List.class);
    private static final MethodHandle PLACE = method("net.minecraft.world.level.levelgen.placement.FeaturePlacer", "placeWithBiomeCheck", boolean.class,
            type(PLACED), type("net.minecraft.util.RandomSource"), type(POSITION));
    private static final MethodHandle CURRENT = method(LEVEL, "setCurrentlyGenerating", void.class, Supplier.class);
    private static final MethodHandle SERVER_LEVEL = method(LEVEL, "getMinecraftWorld", Object.class);
    private static final MethodHandle CONFIG = method("net.minecraft.server.level.ServerLevel", "paperConfig", Object.class);
    private static final MethodHandle SEEDS = field("io.papermc.paper.configuration.WorldConfiguration", "featureSeeds");
    private static final MethodHandle SEED_VALUES = field("io.papermc.paper.configuration.WorldConfiguration$FeatureSeeds", "features");
    private static final MethodHandle CONFIGURED_HOLDER = method(PLACED, "feature", Object.class);
    private static final MethodHandle DECORATION_SEED = method(WORLD_RANDOM, "setDecorationSeed", long.class, long.class, int.class, int.class);
    private static final MethodHandle FEATURE_SEED = method(WORLD_RANDOM, "setFeatureSeed", void.class, long.class, int.class, int.class);
    private static final MethodHandle X = method(POSITION, "getX", int.class), Z = method(POSITION, "getZ", int.class);

    private final NativeFeatureWeave hook;
    private final List<Profile> profiles;
    private volatile boolean closed;
    // Keep the preceding published identities usable while CE constructs a different immutable view on reload.
    private volatile Object[][] published;

    public SourceFeatureDecoration(ClassLoader loader, List<Profile> profiles) {
        this.profiles = List.copyOf(profiles);
        published = new Object[][]{new Object[profiles.size()], new Object[profiles.size()]};
        hook = new NativeFeatureWeave(loader, this::resolve, this::decorate);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reloaded(CraftEngineReloadEvent ignored) {
        if (closed) return;
        var next = new Object[profiles.size()];
        for (int i = 0; i < next.length; i++) next[i] = registered(profiles.get(i));
        published = new Object[][]{next, published[0]};
    }

    private static Object registered(Profile profile) {
        var holder = BukkitWorldManager.instance().placedFeatureHolderById(profile.key);
        return holder == null ? null : HolderProxy.INSTANCE.value(holder);
    }

    private Object[] resolve(Object raw) {
        if (closed) return null;
        var view = (CraftEngineFeatures) raw;
        if (view.features.isEmpty()) return null;
        var known = published;
        var current = known[0];
        var older = known[1];
        Object[] placed = null;
        ConditionalFeature[] conditions = null;
        for (int i = 0; i < profiles.size(); i++) {
            Object live = registered(profiles.get(i));
            for (ConditionalFeature entry : view.features) {
                if (entry.feature != live && entry.feature != current[i] && entry.feature != older[i]) continue;
                if (placed == null) {
                    placed = new Object[profiles.size()];
                    conditions = new ConditionalFeature[profiles.size()];
                }
                placed[i] = entry.feature;
                conditions[i] = entry;
                break;
            }
        }
        return placed == null ? null : new Object[]{placed, conditions};
    }

    private void decorate(Object[] args) {
        int step = (int) args[6];
        if (profiles.stream().noneMatch(profile -> profile.step == step)) return;
        var featuresByStep = (List<?>) args[2];
        var biomes = (Set<?>) args[7];
        var plan = (Object[]) args[8];
        var conditions = (ConditionalFeature[]) plan[1];
        Object level = args[0], origin = args[1], random = args[3], placer = args[4];
        long chunkSeed = (long) args[5];
        boolean labeled = false;
        try {
            List<?> nativeFeatures = step < featuresByStep.size() ? (List<?>) FEATURES.invokeExact(featuresByStep.get(step)) : List.of();
            for (int i = 0; i < conditions.length; i++) {
                var entry = conditions[i];
                var profile = profiles.get(i);
                if (entry == null || profile.step != step || nativeFeatures.contains(entry.feature) || !hasBiome(entry, biomes)) continue;
                // Reserve each source feature's slot even on chunks where only the other biome is present.
                // Preserve already indexed native features (including data packs); append the missing features in their own source steps.
                seed(level, entry.feature, random, origin, chunkSeed, nativeFeatures.size() + profile.slot, step);
                CURRENT.invokeExact(level, profile.label);
                labeled = true;
                boolean ignored = (boolean) PLACE.invokeExact(placer, entry.feature, random, origin);
            }
        } catch (Throwable error) {
            throw new IllegalStateException("Native source feature decoration failed in step " + step, error);
        } finally {
            if (labeled) try { CURRENT.invokeExact(level, (Supplier<?>) null); }
            catch (Throwable error) { throw new IllegalStateException("Cannot clear decoration diagnostic label", error); }
        }
    }

    private static boolean hasBiome(ConditionalFeature entry, Set<?> biomes) {
        for (Object holder : biomes) {
            if (entry.isAllowedBiome(Key.of(HolderProxy.INSTANCE.getRegisteredName(holder)))) return true;
        }
        return false;
    }

    private static void seed(Object level, Object placed, Object random, Object origin, long population, int index, int step) throws Throwable {
        Object server = SERVER_LEVEL.invokeExact(level), config = CONFIG.invokeExact(server);
        Object features = SEEDS.invokeExact(config), holder = CONFIGURED_HOLDER.invokeExact(placed);
        long custom = ((Reference2LongMap<?>) (Object) SEED_VALUES.invokeExact(features)).getLong(holder);
        if (custom != -1) population = (long) DECORATION_SEED.invokeExact(random, custom, (int) X.invokeExact(origin), (int) Z.invokeExact(origin));
        FEATURE_SEED.invokeExact(random, population, index, step);
    }

    private static int stage(String name) {
        try { return ((Enum<?>) type("net.minecraft.world.level.levelgen.GenerationStep$Decoration").getField(name).get(null)).ordinal(); }
        catch (ReflectiveOperationException error) { throw new ExceptionInInitializerError(error); }
    }
    private static Class<?> type(String name) {
        try { return Class.forName(name); }
        catch (ClassNotFoundException error) { throw new ExceptionInInitializerError(error); }
    }
    private static MethodHandle field(String owner, String name) {
        try { return MethodHandles.publicLookup().unreflectGetter(type(owner).getField(name)).asType(MethodType.methodType(Object.class, Object.class)); }
        catch (ReflectiveOperationException error) { throw new ExceptionInInitializerError(error); }
    }
    private static MethodHandle method(String owner, String name, Class<?> result, Class<?>... parameters) {
        try {
            var handle = MethodHandles.publicLookup().unreflect(type(owner).getMethod(name, parameters));
            var signature = handle.type().changeReturnType(result);
            for (int i = 0; i < signature.parameterCount(); i++) if (!signature.parameterType(i).isPrimitive() && signature.parameterType(i) != Supplier.class) signature = signature.changeParameterType(i, Object.class);
            return handle.asType(signature);
        } catch (ReflectiveOperationException error) { throw new ExceptionInInitializerError(error); }
    }

    @Override public void close() {
        closed = true;
        hook.close();
    }
}
