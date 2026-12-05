package ict.minesunshineone.addons.effect;

import ict.minesunshineone.addons.plugin.BinaryAddonPlugin;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.*;
import net.momirealms.craftengine.core.plugin.config.lifecycle.*;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import ict.minesunshineone.addons.util.SourceItems;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/** Explicitly owns configured source effects; ungraded native potion effects stay in CE. */
public final class EffectProfiles extends IdSectionConfigParser {
    public record Effect(String id, int ticks, int amplifier, double probability) { }
    private record Profile(List<Effect> effects, List<String> declared, boolean sourceQuality) { }
    private static final int INFINITE_TICKS = -1;
    private static final String DISH_QUALITY = "kaleidoscopecookery:dish_quality";
    private static final double[] RATIOS = {1.2, .9, .6, .3};
    private final BinaryAddonPlugin plugin;
    private final LoadingStage stage;
    private final Map<String, Profile> pending = new LinkedHashMap<>();
    private volatile Map<String, Profile> profiles = Map.of();
    private final Set<String> missing = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private boolean failed;
    public EffectProfiles(BinaryAddonPlugin plugin) { this.plugin = plugin; stage = new LoadingStage(plugin.namespace() + " binary food effects"); }
    @Override public Key type() { return Key.of(plugin.namespace() + ":food_effects"); }
    @Override public String[] sectionId() { return new String[]{type().asString()}; }
    @Override public LoadingStage loadingStage() { return stage; }
    @Override public List<LoadingStage> dependencies() { return List.of(LoadingStages.ITEM); }
    @Override public int count() { return pending.size(); }
    @Override public void preProcess() { pending.clear(); clearIdToPath(); failed = false; }
    @Override public void setErrorHandler(Consumer<ResourceException> handler) { super.setErrorHandler(error -> { failed = true; handler.accept(error); }); }
    @Override protected void parseSection(Pack pack, Path path, Key id, ConfigSection section) {
        boolean sourceQuality = section.getBoolean("source_quality", false);
        List<Effect> values = section.getList("effects", entry -> {
            var data = entry.getAsSection(); int ticks = data.getInt("duration", 1), amplifier = data.getInt("amplifier", 0);
            double chance = data.getDouble("probability", 1); String effect = data.getNonNullIdentifier("id").asString();
            // Only a native, source-quality profile may declare vanilla infinite duration.
            if (!validDuration(ticks, sourceQuality, effect) || amplifier < 0 || amplifier > 255 || !Double.isFinite(chance) || chance < 0 || chance > 1 ||
                    effect.startsWith("minecraft:") && (!sourceQuality || Registry.EFFECT.get(NamespacedKey.fromString(effect)) == null))
                throw new IllegalArgumentException("Invalid source food effect profile");
            return new Effect(effect, ticks, amplifier, chance);
        });
        if (values.size() > 128) throw new IllegalArgumentException("Too many food effects");
        List<String> declared = section.get("declared_effects") == null ? values.stream().map(Effect::id).toList()
                : section.getList("declared_effects", entry -> entry.getAsIdentifier().asString());
        if (declared.size() > 128) throw new IllegalArgumentException("Too many declared food effects");
        pending.put(id.asString(), new Profile(List.copyOf(values), List.copyOf(declared), sourceQuality));
    }
    @Override public void postProcess() {
        if (!failed) { profiles = Map.copyOf(pending); missing.clear(); }
        else plugin.getLogger().warning("Food effects reload failed; retaining previous snapshot.");
    }
    public void apply(LivingEntity actor, ItemStack food) {
        Profile profile = profiles.get(SourceItems.id(food));
        if (profile == null) return;
        int quality = -1;
        if (profile.sourceQuality && ItemStackUtils.wrap(food).getSparrowTag(DISH_QUALITY) instanceof CompoundTag stamp)
            quality = stamp.getInt("quality", -1);
        apply(actor, profile, quality);
    }
    /** A raw ID has no source quality; kept for independent native QA readers. */
    public void apply(LivingEntity actor, String food) {
        Profile profile = profiles.get(food);
        if (profile != null) apply(actor, profile, -1);
    }
    static boolean validDuration(int ticks, boolean sourceQuality, String effect) {
        return ticks > 0 || ticks == INFINITE_TICKS && sourceQuality && effect.startsWith("minecraft:");
    }
    static int qualityDuration(int ticks, double chance, int quality) {
        if (quality < 0 || quality >= RATIOS.length) return ticks;
        // Source QualityUtils retains only guaranteed effects on stamped items.
        return ticks == INFINITE_TICKS || chance < 1 ? 0 : (int) Math.min(Integer.MAX_VALUE, Math.round(RATIOS[quality] * ticks));
    }
    private void apply(LivingEntity actor, Profile profile, int quality) {
        for (var effect : profile.effects) {
            int duration = qualityDuration(effect.ticks, effect.probability, quality);
            if ((duration < 1 && duration != INFINITE_TICKS) || ThreadLocalRandom.current().nextDouble() >= effect.probability) continue;
            if (effect.id.startsWith("minecraft:")) {
                var type = Registry.EFFECT.get(NamespacedKey.fromString(effect.id));
                if (type != null) actor.addPotionEffect(new PotionEffect(type, duration, effect.amplifier));
                continue;
            }
            var local = plugin.effects();
            if (local != null && local.supportedIds().contains(effect.id)) local.apply(actor, effect.id, duration, effect.amplifier);
            else if (!CEEffectFunctions.apply(actor, effect.id, duration, effect.amplifier) && missing.add(effect.id)) plugin.getLogger().warning("Custom food effect has no active provider: " + effect.id);
        }
    }
    public void finish(LivingEntity actor, org.bukkit.inventory.ItemStack food) {
        Profile profile = profiles.get(ict.minesunshineone.addons.util.SourceItems.id(food));
        if (profile != null) FoodPreservation.declaredEffects(actor, food, profile.declared);
    }
    public Set<String> unresolved() {
        var own = plugin.effects() == null ? Set.<String>of() : plugin.effects().supportedIds();
        Set<String> ids = new TreeSet<>();
        profiles.values().forEach(profile -> profile.effects.forEach(effect -> { if (!effect.id.startsWith("minecraft:") && !own.contains(effect.id) && !CEEffectFunctions.registered(effect.id)) ids.add(effect.id); }));
        return Set.copyOf(ids);
    }
}
