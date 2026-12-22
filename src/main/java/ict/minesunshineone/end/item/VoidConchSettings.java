package ict.minesunshineone.end.item;

import java.util.List;
import net.kaleidoscope.lib.plugin.FeatureSwitches;

/** Startup snapshot shared by the enchanting table and the recipe browser. */
public record VoidConchSettings(boolean doubleRoll, List<String> bonusIds) {
    public static final VoidConchSettings OFF = new VoidConchSettings(false, List.of());
    private static final List<String> CANDIDATES = List.of("void_assault", "void_echo", "void_shot", "void_walker");

    public VoidConchSettings {
        bonusIds = List.copyOf(bonusIds);
    }

    public static VoidConchSettings from(FeatureSwitches features) {
        if (!features.enabled("custom-enchantments")) return OFF;
        List<String> pool = features.enabled("void-conch-extra-enchantment")
                ? CANDIDATES.stream().filter(id -> features.enabled("enchantment:kaleidoscope_end:" + id)).toList()
                : List.of();
        return new VoidConchSettings(features.enabled("void-conch-double-roll"), pool);
    }

    public boolean active() { return doubleRoll || !bonusIds.isEmpty(); }
}
