package ict.minesunshineone.end.plugin;

import java.util.logging.Logger;
import net.kaleidoscope.lib.plugin.ConfigValues;
import org.bukkit.configuration.ConfigurationSection;

/** Immutable, per-plugin gameplay values. Missing keys reset; invalid overrides keep the last good value. */
public record EndParameters(
        double mintMultiplier,
        double dreamFactor) {
    public static final EndParameters DEFAULTS = new EndParameters(.2, .06);

    EndParameters reload(ConfigurationSection config, Logger log) {
        return new EndParameters(
                ConfigValues.number(config, log, "passives.mint-damage-multiplier", DEFAULTS.mintMultiplier, mintMultiplier, 0, 1),
                ConfigValues.number(config, log, "passives.dream-vertical-factor", DEFAULTS.dreamFactor, dreamFactor, 0, 1));
    }
}
