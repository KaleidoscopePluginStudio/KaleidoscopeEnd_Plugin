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
import ict.minesunshineone.end.item.VoidEnchantments;
import ict.minesunshineone.end.item.VoidLunchBagBehavior;
import ict.minesunshineone.end.item.VoidLunchBagContents;
import ict.minesunshineone.end.item.VoidLunchBagEating;
import ict.minesunshineone.end.item.VoidLunchBagListener;
import ict.minesunshineone.end.ui.EndRecipeGuide;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kaleidoscope.lib.block.GuardedBlockItemBehavior;
import net.kaleidoscope.lib.combat.DamageArmorHooks;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.effect.SourceFoodEffectProfiles;
import net.kaleidoscope.lib.hud.BlockHudService;
import net.kaleidoscope.lib.item.WalkerEnchantments;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.kaleidoscope.lib.world.SourceFeatureDecoration;
import net.kaleidoscope.lib.world.SourceFeatureDecoration.Profile;
import net.kaleidoscope.lib.world.TreasureTargetRegistry;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviors;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviors;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public final class KaleidoscopeEndPlugin extends AddonPlugin {
    private EndPlatform platform;
    private SourceFoodEffectProfiles foodProfiles;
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
        return 3;
    }

    @Override
    protected Set<String> additionalStations() {
        return EndRecipeGuide.stationIds();
    }

    @Override
    protected List<String> additionalRecipeDescriptions(String station) {
        return EndRecipeGuide.describe(station);
    }

    @Override
    protected void additionalStatus(CommandSender sender) {
        if (this.foodProfiles != null) {
            Set<String> unresolved = this.foodProfiles.unresolved();
            if (!unresolved.isEmpty()) {
                sender.sendMessage("尚无效果提供者：" + String.join(", ", unresolved));
            }
        }
    }

    private void consumed(LivingEntity actor, ItemStack food) {
        if (this.foodProfiles != null) {
            this.foodProfiles.apply(actor, food);
        }
    }

    private void afterConsumed(LivingEntity actor, ItemStack food) {
        if (this.foodProfiles != null) {
            this.foodProfiles.finish(actor, food);
        }
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (!isEnabled()) return;
        this.platform = EndPlatform.load();
        registerFoodsAndWorld();
        registerArchaeologyAndBlocks();
        registerCombatAndEffects();
        registerRecipeHub(
                "森罗末地",
                "kaleidoscope_end:void_conch",
                List.of("末地锻造升级、可疑方块考古与虚空海螺附魔强化"),
                EndRecipeGuide.stations()
        );
        registerRecipeHubCommand();
    }

    private void registerFoodsAndWorld() {
        this.foodProfiles = new SourceFoodEffectProfiles(this);
        registerManagedParser(this.foodProfiles);

        registerConsumption(this::consumed, (actor, food) -> {
            consumed(actor, food);
            afterConsumed(actor, food);
        });
        ConsumptionService.instance().registerAfter(this, this::afterConsumed);

        SourceFeatureDecoration plantDecoration = manage(new SourceFeatureDecoration(getClassLoader(), List.of(
                new Profile("kaleidoscope_end:suspicious_end_stone_buried", "UNDERGROUND_ORES", 0),
                new Profile("kaleidoscope_end:suspicious_end_stone_large", "UNDERGROUND_ORES", 1),
                new Profile("kaleidoscope_end:suspicious_end_stone_small", "UNDERGROUND_ORES", 2),
                new Profile("kaleidoscope_end:dream_berry", "UNDERGROUND_DECORATION", 0),
                new Profile("kaleidoscope_end:ender_mint", "VEGETAL_DECORATION", 0)
        )));
        getServer().getPluginManager().registerEvents(plantDecoration, this);

        EndermiteFarming endermites = manage(new EndermiteFarming(this, this.platform));
        getServer().getPluginManager().registerEvents(endermites, this);
        getServer().getPluginManager().registerEvents(new ChorusFlowerHarvest(), this);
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
        TreasureTargetRegistry.instance().register(this,
                (world, chunk) -> this.archaeology != null ? ArchaeologyTreasure.scan(world, chunk) : List.of());
        getServer().getPluginManager().registerEvents(new ArchaeologyAcquisition(this), this);

        DragonBreathBucketBehavior breathBucket = manage(new DragonBreathBucketBehavior(this.platform));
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
        manage(this.platform.installDragonToothSickleEnchanting(this));

        VoidLunchBagEating voidLunchBagEating = new VoidLunchBagEating(this, this.platform);
        VoidLunchBagBehavior voidLunchBagBehavior = new VoidLunchBagBehavior(voidLunchBagEating);
        ItemBehaviors.register(VoidLunchBagContents.ID_KEY, (pack, path, id, config) -> voidLunchBagBehavior);
        getServer().getPluginManager().registerEvents(new VoidLunchBagListener(this.platform, voidLunchBagEating), this);

        BlockBehaviors.register(Key.of(EnderMintBehavior.ID), EnderMintBehavior::new);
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

        WalkerEnchantments walker = manage(new WalkerEnchantments(
                this, new NamespacedKey("kaleidoscope_end", "void_walker"), WalkerEnchantments.Mode.VOID));
        getServer().getPluginManager().registerEvents(walker, this);

        manage(this.platform.installConchHook());

        // Register Void armor/magic bypass at priority 20 (after Nether Crimson armor priority 10).
        DamageArmorHooks.instance().register(this, DamageArmorHooks.Stage.ARMOR, 20, this.effects::voidBypass);
        DamageArmorHooks.instance().register(this, DamageArmorHooks.Stage.MAGIC, 20, this.effects::voidBypass);
        DamageArmorHooks.instance().setActive(this, DamageArmorHooks.Stage.ARMOR, false);
        DamageArmorHooks.instance().setActive(this, DamageArmorHooks.Stage.MAGIC, false);

        EndPlatform.ActiveHook effectHooks = manage(this.platform.installEndEffectHooks(
                this.effects::voidActive, this.effects::voidDamage, this.effects::voidNeeded));
        this.effects.onVoidUsersChanged(effectHooks::syncActive);
        EndPlatform.ActiveHook dreamHooks = manage(this.platform.installDreamHooks(
                this.effects, this.effects.dreamPlayers(), this.effects::dreamNeeded));
        this.effects.onDreamUsersChanged(dreamHooks::syncActive);
        this.effects.start();
    }

    private void registerRecipeHubCommand() {
        String cmdName = commandName() + "recipe";
        String perm = namespace() + ".recipe.browse";
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(cmdName, new BasicCommand() {
                    @Override
                    public void execute(CommandSourceStack source, String[] args) {
                        CommandSender sender = source.getSender();
                        if (!sender.hasPermission(perm)) {
                            sender.sendMessage("没有配方浏览权限");
                            return;
                        }
                        if (!(sender instanceof org.bukkit.entity.Player player)) {
                            sender.sendMessage("该命令仅限玩家使用");
                            return;
                        }
                        if (args.length > 0 && RecipeHub.hasStation(namespace(), args[0])) {
                            RecipeHub.openStation(player, namespace(), args[0]);
                        } else {
                            RecipeHub.openAddon(player, namespace());
                        }
                    }

                    @Override
                    public Collection<String> suggest(CommandSourceStack source, String[] args) {
                        if (args.length <= 1) {
                            String prefix = args.length == 0 ? "" : args[0];
                            return EndRecipeGuide.stationIds().stream()
                                    .filter(id -> id.startsWith(prefix))
                                    .sorted()
                                    .toList();
                        }
                        return List.of();
                    }

                    @Override
                    public String permission() {
                        return perm;
                    }
                }));
    }
}
