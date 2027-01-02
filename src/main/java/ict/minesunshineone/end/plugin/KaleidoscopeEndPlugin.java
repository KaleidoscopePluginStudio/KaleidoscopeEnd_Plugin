package ict.minesunshineone.end.plugin;

import ict.minesunshineone.end.EndPlatform;
import ict.minesunshineone.end.block.ArchaeologyAcquisition;
import ict.minesunshineone.end.block.ArchaeologyBehavior;
import ict.minesunshineone.end.block.ArchaeologyTreasure;
import ict.minesunshineone.end.block.ChorusFlowerHarvest;
import ict.minesunshineone.end.block.DragonEggShellBehavior;
import ict.minesunshineone.end.block.DragonEggShellListener;
import ict.minesunshineone.end.block.DreamBerryBehavior;
import ict.minesunshineone.end.block.EndBlockHud;
import ict.minesunshineone.end.block.EnderMintBehavior;
import ict.minesunshineone.end.block.EnderMintSickleListener;
import ict.minesunshineone.end.effect.EndEffects;
import ict.minesunshineone.end.effect.VoidCombatSettings;
import ict.minesunshineone.end.entity.EndermiteFarming;
import ict.minesunshineone.end.item.DragonBreathBucketBehavior;
import ict.minesunshineone.end.item.DragonDustBehavior;
import ict.minesunshineone.end.item.DragonToothSickleAnvilListener;
import ict.minesunshineone.end.item.VoidConchSettings;
import ict.minesunshineone.end.item.VoidEnchantments;
import ict.minesunshineone.end.item.VoidLunchBagBehavior;
import ict.minesunshineone.end.item.VoidLunchBagContents;
import ict.minesunshineone.end.item.VoidLunchBagEating;
import ict.minesunshineone.end.item.VoidLunchBagListener;
import ict.minesunshineone.end.ui.EndRecipeGuide;
import net.kaleidoscope.lib.block.GuardedBlockItemBehavior;
import net.kaleidoscope.lib.combat.DamageArmorHooks;
import net.kaleidoscope.lib.effect.SourceFoodEffectProfiles;
import net.kaleidoscope.lib.hook.ActiveHook;
import net.kaleidoscope.lib.hud.BlockHudService;
import net.kaleidoscope.lib.item.WalkerEnchantments;
import net.kaleidoscope.lib.block.CropRegistry;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.kaleidoscope.lib.world.SourceFeatureDecoration;
import net.kaleidoscope.lib.world.SourceFeatureDecoration.Profile;
import net.kaleidoscope.lib.world.TreasureTargetRegistry;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviors;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviors;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.NamespacedKey;

import java.util.List;
import java.util.Set;

public final class KaleidoscopeEndPlugin extends AddonPlugin {
    private volatile EndParameters parameters = EndParameters.DEFAULTS;

    public EndParameters parameters() { return parameters; }

    @Override
    public void reloadConfig() {
        super.reloadConfig();
        var previous = parameters;
        parameters = previous.reload(getConfig(), getLogger());
        if (effects != null && previous.voidMaxTicks() != parameters.voidMaxTicks()) effects.reloadLimits();
    }

    private VoidConchSettings conch = VoidConchSettings.OFF;
    private EndPlatform platform;
    private EndEffects effects;
    private EndPlatform.ArchaeologyBrushHook archaeology;

    @Override
    public String namespace() {
        return "kaleidoscope_end";
    }

    @Override
    public String commandName() {
        return "ke";
    }

    @Override
    public EndEffects effects() {
        return this.effects;
    }

    public EndPlatform platform() {
        return this.platform;
    }

    @Override
    protected boolean useManagedContentInstaller() {
        return true;
    }

    @Override
    protected boolean registerWorkstationSystem() {
        return false;
    }

    @Override
    protected boolean registerSourceLootSystem() {
        return true;
    }

    @Override
    protected boolean registerNativeItemUses() {
        return true;
    }

    @Override
    protected java.util.List<String> requiredBlockPaths() {
        return java.util.List.of("end_stove", "end_salad", "void_tea", "suspicious_end_stone", "ender_mint");
    }

    @Override
    protected int requiredLibApiLevel() {
        return 18;
    }

    @Override
    protected int bstatsPluginId() {
        return 36053;
    }

    @Override
    protected net.kaleidoscope.lib.plugin.KaleidoscopeUpdateChecker.ReleaseTarget updateCheckTarget() {
        return new net.kaleidoscope.lib.plugin.KaleidoscopeUpdateChecker.ReleaseTarget(
                "森罗物语 · 末地",
                "KaleidoscopePluginStudio/KaleidoscopeEnd_Plugin",
                "https://www.minebbs.com/resources/kaleidoscope-end.19366/");
    }

    @Override
    protected Set<String> additionalStations() {
        return EndRecipeGuide.stationIds(conch);
    }

    @Override
    protected List<String> additionalRecipeDescriptions(String station) {
        return EndRecipeGuide.describe(station, conch);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (!isEnabled()) return;
        manage(net.kaleidoscope.lib.block.ClientShapes.instance().register(this,
                EnderMintBehavior.class, DreamBerryBehavior.class, DragonEggShellBehavior.class));
        this.platform = EndPlatform.load();
        registerFoodsAndWorld();
        registerArchaeologyAndBlocks();
        registerCombatAndEffects();
        registerRecipeHub(
                "森罗末地",
                "kaleidoscope_end:void_conch",
                List.of(conch.active() ? "末地锻造升级、可疑方块考古与虚空海螺附魔强化" : "末地锻造升级与可疑方块考古"),
                EndRecipeGuide.stations(conch)
        );
        registerRecipeBrowser();
    }

    private void registerFoodsAndWorld() {
        registerSourceFoods(new SourceFoodEffectProfiles(this), null, null);

        SourceFeatureDecoration archaeologyDecoration = manage(new SourceFeatureDecoration(getClassLoader(), List.of(
                new Profile("kaleidoscope_end:suspicious_end_stone_buried", "UNDERGROUND_ORES", 0),
                new Profile("kaleidoscope_end:suspicious_end_stone_large", "UNDERGROUND_ORES", 1),
                new Profile("kaleidoscope_end:suspicious_end_stone_small", "UNDERGROUND_ORES", 2)
        ), features().bind("suspicious-block-worldgen")));
        getServer().getPluginManager().registerEvents(archaeologyDecoration, this);
        SourceFeatureDecoration plantDecoration = manage(new SourceFeatureDecoration(getClassLoader(), List.of(
                new Profile("kaleidoscope_end:dream_berry", "UNDERGROUND_DECORATION", 0),
                new Profile("kaleidoscope_end:ender_mint", "VEGETAL_DECORATION", 0)
        ), features().bind("special-plant-worldgen")));
        getServer().getPluginManager().registerEvents(plantDecoration, this);

        EndermiteFarming endermites = manage(new EndermiteFarming(this, this.platform));
        getServer().getPluginManager().registerEvents(endermites, this);
        getServer().getPluginManager().registerEvents(new ChorusFlowerHarvest(features().bind("chorus-flower-shearing")), this);
        getServer().getPluginManager().registerEvents(new EnderMintSickleListener(), this);
    }

    private void registerArchaeologyAndBlocks() {
        ArchaeologyBehavior.registerEnchantLoot();
        BlockBehaviors.register(Key.of(ArchaeologyBehavior.TYPE),
                (block, section) -> new ArchaeologyBehavior(block, section, this, this.platform));
        for (String name : List.of("suspicious_end_stone", "suspicious_purpur_block", "suspicious_dragon_egg")) {
            Key id = Key.of("kaleidoscope_end:" + name);
            ItemBehaviors.register(id, (pack, path, item, section) -> new GuardedBlockItemBehavior(item, id) {
                @Override
                protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state, Item stack) {
                    return state;
                }
            });
        }
        registerBlockShape("kaleidoscope_end:suspicious_dragon_egg",
                state -> new double[][]{{1, 0, 1, 15, 16, 15}}, true);

        this.archaeology = manage(this.platform.installArchaeologyHook(this));
        getServer().getPluginManager().registerEvents(ArchaeologyBehavior.fallingStateListener(this), this);
        TreasureTargetRegistry.instance().register(this,
                (world, chunk) -> this.archaeology != null ? ArchaeologyTreasure.scan(world, chunk) : List.of());
        // Each missing egg switch inherits the pre-split setting, including after a reload.
        var legacyEggSwitch = features().bind("suspicious-block-worldgen");
        getServer().getPluginManager().registerEvents(new ArchaeologyAcquisition(this,
                () -> features().enabled("suspicious-dragon-egg-generation", legacyEggSwitch.getAsBoolean()),
                () -> features().enabled("suspicious-dragon-egg-inventory-conversion", legacyEggSwitch.getAsBoolean())), this);

        DragonBreathBucketBehavior breathBucket = manage(new DragonBreathBucketBehavior());
        ItemBehaviors.register(Key.of(DragonBreathBucketBehavior.ID), (pack, path, id, config) -> breathBucket);
        getServer().getPluginManager().registerEvents(breathBucket, this);
        manage(this.platform.installDragonBreathBucketHook(breathBucket::collect));

        for (String id : List.of(DreamBerryBehavior.HEAD, DreamBerryBehavior.BODY)) {
            BlockBehaviors.register(Key.of(id), (block, section) -> new DreamBerryBehavior(block, id.equals(DreamBerryBehavior.HEAD)));
            registerBlockShape(id, state -> new double[][]{{1, 0, 1, 15, 16, 15}}, false);
        }
        ItemBehaviors.register(Key.of(DreamBerryBehavior.FRUIT),
                (pack, path, id, section) -> new GuardedBlockItemBehavior(id, Key.of(DreamBerryBehavior.HEAD)));

        DragonDustBehavior dragonDust = new DragonDustBehavior(this, this.platform);
        ItemBehaviors.register(Key.of(DragonDustBehavior.ID), (pack, path, id, config) -> dragonDust);
        getServer().getPluginManager().registerEvents(dragonDust, this);

        getServer().getPluginManager().registerEvents(new DragonToothSickleAnvilListener(), this);

        VoidLunchBagEating voidLunchBagEating = new VoidLunchBagEating(this, this.platform);
        VoidLunchBagBehavior voidLunchBagBehavior = new VoidLunchBagBehavior(voidLunchBagEating);
        ItemBehaviors.register(VoidLunchBagContents.ID_KEY, (pack, path, id, config) -> voidLunchBagBehavior);
        getServer().getPluginManager().registerEvents(new VoidLunchBagListener(this, voidLunchBagEating), this);

        CropRegistry.registerAge(this, EnderMintBehavior.ID, 7, true, true,
                net.kaleidoscope.lib.hud.BlockHudSnapshot.tr("item.kaleidoscope_end.ender_mint", "末影薄荷"));
        BlockBehaviors.register(Key.of(EnderMintBehavior.ID), EnderMintBehavior::new);
        // The mint cross texture stops at 11 px even when fully grown.
        int[] mintHeights = {4, 4, 8, 9, 10, 11, 11, 11};
        registerBlockShape(EnderMintBehavior.ID, state -> new double[][]{
                {0, 0, 0, 16, mintHeights[state.get(state.<Integer>getProperty("age"))], 16}}, false);
        BlockBehaviors.register(Key.of(DragonEggShellBehavior.ID),
                (block, config) -> new DragonEggShellBehavior(block, this, this.platform));
        registerBlockShape(DragonEggShellBehavior.ID, state -> new double[][]{{1, 0, 1, 15, 11, 15}}, true);
        getServer().getPluginManager().registerEvents(new DragonEggShellListener(), this);
        BlockHudService.instance().register(this, EndBlockHud::provide);
    }

    private void registerCombatAndEffects() {
        this.effects = manage(new EndEffects(this, this.platform));
        VoidCombatSettings combat = new VoidCombatSettings();
        registerManagedParser(combat);
        VoidEnchantments enchantments = manage(new VoidEnchantments(this, combat));
        getServer().getPluginManager().registerEvents(enchantments, this);

        if (features().enabled("enchantment:kaleidoscope_end:void_walker")) {
            WalkerEnchantments walker = manage(new WalkerEnchantments(
                    this, new NamespacedKey("kaleidoscope_end", "void_walker"), WalkerEnchantments.Mode.VOID));
            getServer().getPluginManager().registerEvents(walker, this);
        }

        conch = VoidConchSettings.from(features());
        if (conch.active()) manage(this.platform.installConchHook(conch.doubleRoll(), conch.bonusIds()));
        if (features().enabled("enchantment:kaleidoscope_cookery:sweep")) {
            manage(this.platform.installDragonToothSickleEnchanting(this, conch.active()));
        }

        // Complete penetration takes precedence over partial armor modifiers.
        DamageArmorHooks.instance().register(this, DamageArmorHooks.Stage.ARMOR, 0, this.effects::voidBypass);
        DamageArmorHooks.instance().register(this, DamageArmorHooks.Stage.MAGIC, 0, this.effects::voidMagicBypass);
        DamageArmorHooks.instance().setActive(this, DamageArmorHooks.Stage.ARMOR, false);
        DamageArmorHooks.instance().setActive(this, DamageArmorHooks.Stage.MAGIC, false);

        ActiveHook effectHooks = manage(this.platform.installEndEffectHooks(
                this.effects::preventsDeath, this.effects::voidMagicDamage, this.effects.voidNeeded()));
        this.effects.onVoidUsersChanged(() -> effectHooks.setActive(this.effects.voidNeeded()));
        ActiveHook dreamHooks = manage(this.platform.installDreamHooks(
                this.effects, this.effects.dreamPlayers(), this.effects.dreamNeeded()));
        this.effects.onDreamUsersChanged(() -> dreamHooks.setActive(this.effects.dreamNeeded()));
        this.effects.start();
    }
}
