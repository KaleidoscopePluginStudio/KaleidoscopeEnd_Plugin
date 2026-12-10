package ict.minesunshineone.end.plugin;

import ict.minesunshineone.end.EndPlatform;
import ict.minesunshineone.end.block.ArchaeologyAcquisition;
import ict.minesunshineone.end.block.ArchaeologyBehavior;
import ict.minesunshineone.end.block.ArchaeologyTreasure;
import ict.minesunshineone.end.block.ChorusFlowerHarvest;
import ict.minesunshineone.end.block.DragonEggShellBehavior;
import ict.minesunshineone.end.block.DragonEggShellListener;
import ict.minesunshineone.end.block.DreamBerryBehavior;
import ict.minesunshineone.end.block.EnderMintBehavior;
import ict.minesunshineone.end.block.EnderMintSickleListener;
import ict.minesunshineone.end.effect.EndEffects;
import ict.minesunshineone.end.effect.EndFoodProfiles;
import ict.minesunshineone.end.effect.VoidCombatSettings;
import ict.minesunshineone.end.entity.EndermiteFarming;
import ict.minesunshineone.end.item.DragonBreathBucketBehavior;
import ict.minesunshineone.end.item.DragonDustBehavior;
import ict.minesunshineone.end.item.VoidEnchantments;
import net.kaleidoscope.lib.block.GuardedBlockItemBehavior;
import net.kaleidoscope.lib.block.StateBlockShape;
import net.kaleidoscope.lib.combat.DamageArmorHooks;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.item.WalkerEnchantments;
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
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Set;

public final class KaleidoscopeEndPlugin extends AddonPlugin {
    private EndPlatform platform;
    private EndFoodProfiles foodProfiles;
    private WalkerEnchantments walker;
    private AutoCloseable conchHook;
    private EndEffects effects;
    private VoidEnchantments enchantments;
    private EndermiteFarming endermites;
    private EndPlatform.ActiveHook effectHooks;
    private EndPlatform.ActiveHook dreamHooks;
    private StateBlockShape shellShape;
    private EndPlatform.ArchaeologyBrushHook archaeology;
    private StateBlockShape archaeologyEggShape;
    private StateBlockShape dreamHeadShape;
    private StateBlockShape dreamBodyShape;
    private DragonDustBehavior dragonDust;
    private DragonBreathBucketBehavior breathBucket;
    private AutoCloseable breathHook;
    private SourceFeatureDecoration plantDecoration;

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
        this.platform = EndPlatform.load();
        this.foodProfiles = new EndFoodProfiles(this);
        registerManagedParser(this.foodProfiles);

        registerConsumption(this::consumed, (actor, food) -> {
            consumed(actor, food);
            afterConsumed(actor, food);
        });
        ConsumptionService.instance().registerAfter(this, this::afterConsumed);

        this.plantDecoration = new SourceFeatureDecoration(getClassLoader(), List.of(
                new Profile("kaleidoscope_end:suspicious_end_stone_buried", "UNDERGROUND_ORES", 0),
                new Profile("kaleidoscope_end:suspicious_end_stone_large", "UNDERGROUND_ORES", 1),
                new Profile("kaleidoscope_end:suspicious_end_stone_small", "UNDERGROUND_ORES", 2),
                new Profile("kaleidoscope_end:dream_berry", "UNDERGROUND_DECORATION", 0),
                new Profile("kaleidoscope_end:ender_mint", "VEGETAL_DECORATION", 0)
        ));
        getServer().getPluginManager().registerEvents(this.plantDecoration, this);

        this.effects = new EndEffects(this, this.platform);
        VoidCombatSettings combat = new VoidCombatSettings();
        registerManagedParser(combat);
        this.enchantments = new VoidEnchantments(this, combat);
        getServer().getPluginManager().registerEvents(this.enchantments, this);

        this.walker = new WalkerEnchantments(this, new NamespacedKey("kaleidoscope_end", "void_walker"), WalkerEnchantments.Mode.VOID);
        getServer().getPluginManager().registerEvents(this.walker, this);

        this.conchHook = this.platform.installConchHook();

        this.endermites = new EndermiteFarming(this, this.platform);
        getServer().getPluginManager().registerEvents(this.endermites, this);

        getServer().getPluginManager().registerEvents(new ChorusFlowerHarvest(), this);
        getServer().getPluginManager().registerEvents(new EnderMintSickleListener(), this);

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
        this.archaeologyEggShape = new StateBlockShape("kaleidoscope_end:suspicious_dragon_egg",
                state -> new double[][]{{1, 0, 1, 15, 16, 15}}, true);
        getServer().getPluginManager().registerEvents(this.archaeologyEggShape, this);
        this.archaeologyEggShape.bind();

        this.archaeology = this.platform.installArchaeologyHook(this);
        TreasureTargetRegistry.instance().register(this,
                (world, chunk) -> this.archaeology != null ? ArchaeologyTreasure.scan(world, chunk) : List.of());
        getServer().getPluginManager().registerEvents(new ArchaeologyAcquisition(this), this);

        this.breathBucket = new DragonBreathBucketBehavior(this.platform);
        ItemBehaviors.register(Key.of(DragonBreathBucketBehavior.ID), (pack, path, id, config) -> this.breathBucket);
        getServer().getPluginManager().registerEvents(this.breathBucket, this);
        this.breathHook = this.platform.installDragonBreathBucketHook(this.breathBucket::collect);

        for (String id : List.of(DreamBerryBehavior.HEAD, DreamBerryBehavior.BODY)) {
            BlockBehaviors.register(Key.of(id), (block, section) -> new DreamBerryBehavior(block, id.equals(DreamBerryBehavior.HEAD)));
        }
        ItemBehaviors.register(Key.of(DreamBerryBehavior.FRUIT),
                (pack, path, id, section) -> new GuardedBlockItemBehavior(id, Key.of(DreamBerryBehavior.HEAD)));
        this.dreamHeadShape = new StateBlockShape(DreamBerryBehavior.HEAD, state -> new double[][]{{1, 0, 1, 15, 16, 15}}, false);
        this.dreamBodyShape = new StateBlockShape(DreamBerryBehavior.BODY, state -> new double[][]{{1, 0, 1, 15, 16, 15}}, false);
        getServer().getPluginManager().registerEvents(this.dreamHeadShape, this);
        this.dreamHeadShape.bind();
        getServer().getPluginManager().registerEvents(this.dreamBodyShape, this);
        this.dreamBodyShape.bind();

        this.dragonDust = new DragonDustBehavior(this, this.platform);
        ItemBehaviors.register(Key.of(DragonDustBehavior.ID), (pack, path, id, config) -> this.dragonDust);
        getServer().getPluginManager().registerEvents(this.dragonDust, this);

        BlockBehaviors.register(Key.of(EnderMintBehavior.ID), EnderMintBehavior::new);
        BlockBehaviors.register(Key.of(DragonEggShellBehavior.ID),
                (block, config) -> new DragonEggShellBehavior(block, this, this.platform));
        this.shellShape = new StateBlockShape(DragonEggShellBehavior.ID, state -> new double[][]{{1, 0, 1, 15, 11, 15}}, true);
        getServer().getPluginManager().registerEvents(this.shellShape, this);
        getServer().getPluginManager().registerEvents(new DragonEggShellListener(), this);

        // Register Void armor/magic bypass at priority 20 (after Nether Crimson armor priority 10).
        DamageArmorHooks.instance().register(this, DamageArmorHooks.Stage.ARMOR, 20, this.effects::voidBypass);
        DamageArmorHooks.instance().register(this, DamageArmorHooks.Stage.MAGIC, 20, this.effects::voidBypass);
        DamageArmorHooks.instance().setActive(this, DamageArmorHooks.Stage.ARMOR, false);
        DamageArmorHooks.instance().setActive(this, DamageArmorHooks.Stage.MAGIC, false);

        this.effectHooks = this.platform.installEndEffectHooks(this.effects::voidActive, this.effects::voidDamage, this.effects::voidNeeded);
        this.effects.onVoidUsersChanged(this.effectHooks::syncActive);
        this.dreamHooks = this.platform.installDreamHooks(this.effects::dreamOverride, this.effects::dreamNeeded);
        this.effects.onDreamUsersChanged(this.dreamHooks::syncActive);
        this.effects.start();
    }

    @Override
    public void onDisable() {
        try {
            if (this.walker != null) {
                this.walker.close();
            }
        } finally {
            try {
                closeQuietly(this.conchHook);
            } finally {
                try {
                    if (this.enchantments != null) {
                        this.enchantments.close();
                    }
                } finally {
                    try {
                        if (this.endermites != null) {
                            this.endermites.close();
                        }
                    } finally {
                        closeArchaeology();
                    }
                }
            }
        }
    }

    private void closeArchaeology() {
        try {
            if (this.archaeology != null) {
                this.archaeology.close();
            }
        } finally {
            try {
                if (this.archaeologyEggShape != null) {
                    this.archaeologyEggShape.close();
                }
            } finally {
                try {
                    closeQuietly(this.breathHook);
                } finally {
                    if (this.breathBucket != null) {
                        this.breathBucket.close();
                    }
                    closeDream();
                }
            }
        }
    }

    private void closeDream() {
        try {
            if (this.dreamHeadShape != null) {
                this.dreamHeadShape.close();
            }
        } finally {
            try {
                if (this.dreamBodyShape != null) {
                    this.dreamBodyShape.close();
                }
            } finally {
                try {
                    if (this.shellShape != null) {
                        this.shellShape.close();
                    }
                } finally {
                    try {
                        closeQuietly(this.dreamHooks);
                    } finally {
                        try {
                            closeQuietly(this.effectHooks);
                        } finally {
                            try {
                                if (this.effects != null) {
                                    this.effects.close();
                                }
                            } finally {
                                try {
                                    if (this.plantDecoration != null) {
                                        this.plantDecoration.close();
                                    }
                                } finally {
                                    super.onDisable();
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static void closeQuietly(AutoCloseable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Exception error) {
            throw new IllegalStateException("Failed to close native hook", error);
        }
    }
}
