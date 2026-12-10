package ict.minesunshineone.kaleidoscope.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.placement.FeaturePlacer;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.world.BukkitWorldManager;
import net.momirealms.craftengine.bukkit.world.gen.ConditionalFeature;
import net.momirealms.craftengine.bukkit.world.gen.CraftEngineFeatures;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.core.HolderProxy;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/** Reuses CE's parsed features and exact biome predicates, but runs them in their source decoration steps. */
public final class SourceFeatureDecoration implements AutoCloseable, Listener {
    public record Profile(Key key, int step, int slot, Supplier<String> label) {
        public Profile(String id, String step, int slot) {
            this(Key.of(id), GenerationStep.Decoration.valueOf(step).ordinal(), slot, () -> id);
        }
    }

    private final NativeFeatureWeave hook;
    private final List<Profile> profiles;
    private volatile boolean closed;
    // Keep the preceding published identities usable while CE constructs a different immutable view on reload.
    private volatile Object[][] published;

    public SourceFeatureDecoration(ClassLoader loader, List<Profile> profiles) {
        this.profiles = List.copyOf(profiles);
        this.published = new Object[][]{new Object[profiles.size()], new Object[profiles.size()]};
        this.hook = new NativeFeatureWeave(loader, this::resolve, this::decorate);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reloaded(CraftEngineReloadEvent ignored) {
        if (this.closed) {
            return;
        }
        Object[] next = new Object[this.profiles.size()];
        for (int i = 0; i < next.length; i++) {
            next[i] = registered(this.profiles.get(i));
        }
        this.published = new Object[][]{next, this.published[0]};
    }

    private static Object registered(Profile profile) {
        Object holder = BukkitWorldManager.instance().placedFeatureHolderById(profile.key);
        return holder == null ? null : HolderProxy.INSTANCE.value(holder);
    }

    private Object[] resolve(Object raw) {
        if (this.closed) {
            return null;
        }
        CraftEngineFeatures view = (CraftEngineFeatures) raw;
        if (view.features.isEmpty()) {
            return null;
        }
        Object[][] known = this.published;
        Object[] current = known[0];
        Object[] older = known[1];
        Object[] placed = null;
        ConditionalFeature[] conditions = null;
        for (int i = 0; i < this.profiles.size(); i++) {
            Object live = registered(this.profiles.get(i));
            for (ConditionalFeature entry : view.features) {
                if (entry.feature != live && entry.feature != current[i] && entry.feature != older[i]) {
                    continue;
                }
                if (placed == null) {
                    placed = new Object[this.profiles.size()];
                    conditions = new ConditionalFeature[this.profiles.size()];
                }
                placed[i] = entry.feature;
                conditions[i] = entry;
                break;
            }
        }
        return placed == null ? null : new Object[]{placed, conditions};
    }

    @SuppressWarnings("unchecked")
    private void decorate(Object[] args) {
        int step = (int) args[6];
        if (this.profiles.stream().noneMatch(profile -> profile.step == step)) {
            return;
        }
        List<FeatureSorter.StepFeatureData> featuresByStep = (List<FeatureSorter.StepFeatureData>) args[2];
        Set<?> biomes = (Set<?>) args[7];
        Object[] plan = (Object[]) args[8];
        ConditionalFeature[] conditions = (ConditionalFeature[]) plan[1];
        WorldGenLevel level = (WorldGenLevel) args[0];
        BlockPos origin = (BlockPos) args[1];
        WorldgenRandom random = (WorldgenRandom) args[3];
        FeaturePlacer placer = (FeaturePlacer) args[4];
        long chunkSeed = (long) args[5];
        boolean labeled = false;
        try {
            List<PlacedFeature> nativeFeatures = step < featuresByStep.size() ? featuresByStep.get(step).features() : List.of();
            for (int i = 0; i < conditions.length; i++) {
                ConditionalFeature entry = conditions[i];
                Profile profile = this.profiles.get(i);
                if (entry == null || profile.step != step || nativeFeatures.contains(entry.feature) || !hasBiome(entry, biomes)) {
                    continue;
                }
                // Reserve each source feature's slot even on chunks where only the other biome is present.
                // Preserve already indexed native features (including data packs); append the missing features in their own source steps.
                PlacedFeature placedFeature = (PlacedFeature) entry.feature;
                seed(level, placedFeature, random, origin, chunkSeed, nativeFeatures.size() + profile.slot, step);
                level.setCurrentlyGenerating(profile.label);
                labeled = true;
                placer.placeWithBiomeCheck(placedFeature, random, origin);
            }
        } finally {
            if (labeled) {
                level.setCurrentlyGenerating(null);
            }
        }
    }

    private static boolean hasBiome(ConditionalFeature entry, Set<?> biomes) {
        for (Object holder : biomes) {
            if (entry.isAllowedBiome(Key.of(HolderProxy.INSTANCE.getRegisteredName(holder)))) {
                return true;
            }
        }
        return false;
    }

    private static void seed(WorldGenLevel level, PlacedFeature placed, WorldgenRandom random, BlockPos origin, long population, int index, int step) {
        long custom = level.getMinecraftWorld().paperConfig().featureSeeds.features.getLong(placed.feature());
        if (custom != -1) {
            population = random.setDecorationSeed(custom, origin.getX(), origin.getZ());
        }
        random.setFeatureSeed(population, index, step);
    }

    @Override
    public void close() {
        this.closed = true;
        this.hook.close();
    }
}
