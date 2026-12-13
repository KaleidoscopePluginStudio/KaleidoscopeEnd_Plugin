package ict.minesunshineone.end;

import ict.minesunshineone.end.effect.EndEffectRules;
import ict.minesunshineone.end.effect.VoidCombatSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure-JVM unit and pack contract verification for KaleidoscopeEnd. */
public final class EndContractsTest {
    private static final double EPS = 1e-6;

    public static void main(String[] args) throws Exception {
        ict.minesunshineone.end.entity.EndermiteSearchTest.main(args);
        verifyEffectRules();
        verifyVoidCombatSettings();
        if (args.length > 0) {
            verifyPackContracts(Path.of(args[0]));
        }
        System.out.println("EndContractsTest PASSED");
    }

    private static void verifyEffectRules() {
        assertNear(0.06, EndEffectRules.dreamLookVelocity(0.0, 1.0), "dreamLookVelocity(0, 1)");
        assertNear(0.5, EndEffectRules.dreamLookVelocity(0.5, 0.5), "dreamLookVelocity steady");

        EndEffectRules.PreDamage mint = EndEffectRules.mint(10.0, 4.0);
        assertNear(2.0, mint.reduced(), "mint reduced");
        assertNear(2.0, mint.absorbed(), "mint absorbed");

        EndEffectRules.PreDamage mintCapped = EndEffectRules.mint(25.0, 3.0);
        assertNear(5.0, mintCapped.reduced(), "mint capped reduced");
        assertNear(3.0, mintCapped.absorbed(), "mint capped absorbed");
    }

    private static void verifyVoidCombatSettings() {
        VoidCombatSettings.Settings defaults = VoidCombatSettings.DEFAULTS;
        // echoDamage(10, 1) = 10 * 0.4 + 2 = 6.0
        assertNear(6.0, defaults.echoDamage(10.0, 1), "echoDamage level 1");
        // echoDamage(10, 4) = 10 * (0.4 + 3*0.15) + (2 + 3*1) = 8.5 + 5 = 13.5
        assertNear(13.5, defaults.echoDamage(10.0, 4), "echoDamage level 4");

        boolean rejected = false;
        try {
            new VoidCombatSettings.Settings(Set.of(), 1.5, 1, 0.15, 1, 0.25, 0.4, 0.15, 2, 1, 4);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        assertTrue(rejected, "VoidCombatSettings must reject assaultChance > 1.0");
    }

    private static void verifyPackContracts(Path packDir) throws IOException {
        // BS-P0-1: Zero quality property/variants in dish blocks
        for (String rel : List.of("compat/dish-blocks.yml", "configuration/block/dish_blocks.yml")) {
            String yaml = Files.readString(packDir.resolve(rel));
            assertTrue(!yaml.contains("        quality:"), rel + " must not declare quality blockstate property");
            assertTrue(!yaml.contains(",quality="), rel + " must not contain quality variant keys");
        }

        // BS-P0-1: Collapsed teacup cups property (tea_count <= cup_count)
        Pattern pairPattern = Pattern.compile("cups=(\\d+)_(\\d+)");
        for (String rel : List.of("compat/tea-blocks.yml", "configuration/block/tea_blocks.yml")) {
            String yaml = Files.readString(packDir.resolve(rel));
            assertTrue(!yaml.contains("cup_count"), rel + " must not contain legacy cup_count");
            assertTrue(!yaml.contains("tea_count"), rel + " must not contain legacy tea_count");
            assertTrue(yaml.contains("        cups:"), rel + " must declare collapsed cups property");
            Matcher matcher = pairPattern.matcher(yaml);
            int matches = 0;
            while (matcher.find()) {
                int c = Integer.parseInt(matcher.group(1));
                int t = Integer.parseInt(matcher.group(2));
                assertTrue(t >= 1 && t <= c, rel + " contains impossible cup/tea state: " + c + "_" + t);
                matches++;
            }
            // 3 blocks * 40 states + 1 block (ender_dragon_tea) * 84 states = 204 variants
            assertEquals(204, matches, rel + " total valid teacup variants");
        }

        // BS-P1-5: Shared transparent sugar_cane auto_state ID
        for (String rel : List.of("configuration/crop/ender_mint.yml", "configuration/crop/dream_berry.yml")) {
            String yaml = Files.readString(packDir.resolve(rel));
            assertTrue(yaml.contains("id: kaleidoscope/hidden_plant_dry"), rel + " must use shared hidden_plant_dry");
            assertTrue(!yaml.contains("id: kaleidoscope_end/crop_hidden"), rel + " must not use private crop_hidden");
            assertTrue(!yaml.contains("id: kaleidoscope_end/dream_vine_dry"), rel + " must not use private dream_vine_dry");
        }

        // Option 1 state slimming: dragon_egg_shell (no facing) & suspicious_dragon_egg (single state)
        String shellYaml = Files.readString(packDir.resolve("configuration/furniture/dragon_egg_shell.yml"));
        assertTrue(!shellYaml.contains("        facing:") && !shellYaml.contains("facing="),
                "dragon_egg_shell.yml must keep facing in BE");
        String archYaml = Files.readString(packDir.resolve("configuration/block/archaeology.yml"));
        int eggSection = archYaml.indexOf("kaleidoscope_end:suspicious_dragon_egg:");
        assertTrue(eggSection >= 0, "archaeology.yml must define suspicious_dragon_egg");
        String eggBlock = archYaml.substring(eggSection);
        assertTrue(!eggBlock.contains("dusted"), "suspicious_dragon_egg must not declare dusted property");

        // CP-P3-3: Version-gated 1.21.2+/1.21.5+ item components
        for (String rel : List.of("configuration/item/items.yml", "compat/kitchen-items.yml")) {
            String yaml = Files.readString(packDir.resolve(rel));
            assertTrue(yaml.contains("        $$>=1.21.2:\n          minecraft:enchantable:")
                    || yaml.contains("        $$>=1.21.2:\r\n          minecraft:enchantable:"),
                    rel + " must gate minecraft:enchantable with $$>=1.21.2");
            assertTrue(yaml.contains("        $$>=1.21.5:\n          minecraft:weapon:")
                    || yaml.contains("        $$>=1.21.5:\r\n          minecraft:weapon:"),
                    rel + " must gate minecraft:weapon with $$>=1.21.5");
            assertTrue(yaml.contains("        $$<1.21.2:\n          minecraft:fire_resistant: {}")
                    || yaml.contains("        $$<1.21.2:\r\n          minecraft:fire_resistant: {}"),
                    rel + " must provide $$<1.21.2 fire_resistant fallback");
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertEquals(int expected, int actual, String label) {
        if (expected != actual) {
            throw new AssertionError(label + ": expected " + expected + " but got " + actual);
        }
    }

    private static void assertNear(double expected, double actual, String label) {
        if (Math.abs(expected - actual) > EPS) {
            throw new AssertionError(label + ": expected " + expected + " but got " + actual);
        }
    }
}
