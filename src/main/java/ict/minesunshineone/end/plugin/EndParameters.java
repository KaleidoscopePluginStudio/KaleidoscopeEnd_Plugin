package ict.minesunshineone.end.plugin;

import java.util.logging.Logger;
import net.kaleidoscope.lib.plugin.ConfigValues;
import org.bukkit.configuration.ConfigurationSection;

/** Immutable, per-plugin gameplay values. Missing keys reset; invalid overrides keep the last good value. */
public record EndParameters(
        double mintMultiplier,
        double dreamFactor,
        boolean mintMagicOnly,
        boolean preventDeath,
        boolean bypassArmor,
        boolean bypassResistance,
        int voidMaxTicks) {
    public static final EndParameters DEFAULTS = new EndParameters(.2, .06, false, true, true, true, 0);

    EndParameters reload(ConfigurationSection config, Logger log) {
        return new EndParameters(
                ConfigValues.number(config, log, "passives.mint-damage-multiplier", DEFAULTS.mintMultiplier, mintMultiplier, 0, 1),
                ConfigValues.number(config, log, "passives.dream-vertical-factor", DEFAULTS.dreamFactor, dreamFactor, 0, 1),
                ConfigValues.flag(config, log, "passives.mint-magic-only", DEFAULTS.mintMagicOnly, mintMagicOnly),
                ConfigValues.flag(config, log, "passives.void-erosion.prevent-death", DEFAULTS.preventDeath, preventDeath),
                ConfigValues.flag(config, log, "passives.void-erosion.bypass-armor", DEFAULTS.bypassArmor, bypassArmor),
                ConfigValues.flag(config, log, "passives.void-erosion.bypass-resistance", DEFAULTS.bypassResistance, bypassResistance),
                ConfigValues.integer(config, log, "passives.void-erosion.max-ticks", DEFAULTS.voidMaxTicks, voidMaxTicks, 0, Integer.MAX_VALUE));
    }
}
