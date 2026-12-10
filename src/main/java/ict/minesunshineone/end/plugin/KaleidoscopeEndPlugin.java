package ict.minesunshineone.end.plugin;

import ict.minesunshineone.kaleidoscope.worldgen.SourceFeatureDecoration;
import ict.minesunshineone.kaleidoscope.worldgen.SourceFeatureDecoration.Profile;

import ict.minesunshineone.addons.plugin.BinaryAddonPlugin;
import ict.minesunshineone.end.effect.EndEffects;
import ict.minesunshineone.end.effect.EndEffectHooks;
import ict.minesunshineone.end.effect.DreamHooks;
import java.util.UUID;
import java.util.function.Predicate;

public final class KaleidoscopeEndPlugin extends BinaryAddonPlugin implements java.util.function.Function<String, Object> {
    private final java.util.function.BiFunction<org.bukkit.World, Long, java.util.List<net.momirealms.craftengine.core.world.BlockPos>> archaeologyTargets =
            (world, chunk) -> isEnabled() && this.archaeology != null
                    ? ict.minesunshineone.end.block.ArchaeologyTreasure.scan(world, chunk) : java.util.List.of();
    @Override public Object apply(String name) { if("ictEndVoid".equals(name))return ictEndVoid();if("ictEndArchaeologyTargets".equals(name))return isEnabled()?archaeologyTargets:null;if("ictEndVoidDamage".equals(name))return isEnabled()&&effects!=null&&effects.voidNeeded()?voidDamageCallback:null;if("ictWalker".equals(name))return isEnabled()&&walker!=null&&walker.active()?walkerCallback:null;return "ictConchEnchanting".equals(name)?(isEnabled()?conchCallback:null):"ictDragonBreathBucket".equals(name)?(isEnabled()?breathCollect:null):"ictEndDream".equals(name) ? ictEndDream() : nativeCallback(name); }
    private ict.minesunshineone.addons.item.WalkerEnchantments walker;
    private java.util.function.BiFunction<Object,Object,Object> walkerCallback;
    private java.util.function.BiFunction<Object,Object[],Object> conchCallback;
    private ict.minesunshineone.end.item.ConchMenuHook conchHook;
    private EndEffects effects;
    private ict.minesunshineone.end.item.VoidEnchantments enchantments;
    private ict.minesunshineone.end.entity.EndermiteFarming endermites;
    private EndEffectHooks hooks;
    private DreamHooks dreamHooks;
    private ict.minesunshineone.addons.block.StateBlockShape shellShape;
    private ict.minesunshineone.end.block.ArchaeologyNative archaeology;
    private ict.minesunshineone.addons.block.StateBlockShape archaeologyEggShape;
    private ict.minesunshineone.addons.block.StateBlockShape dreamHeadShape,dreamBodyShape;
    private ict.minesunshineone.end.item.DragonDustBehavior dragonDust;
    private ict.minesunshineone.end.item.DragonBreathBucketBehavior breathBucket;
    private ict.minesunshineone.end.item.DragonBreathBucketHook breathHook;
    private java.util.function.BiFunction<Object,Object,Object> breathCollect;
    private java.util.function.BiFunction<Object, Object[], Object> dreamCallback;
    private Predicate<UUID> voidCallback;
    private Predicate<Object> voidDamageCallback;
    @Override public EndEffects effects() { return effects; }
    public Predicate<UUID> ictEndVoid() { return isEnabled() && effects != null && effects.voidNeeded() ? voidCallback : null; }
    public java.util.function.BiFunction<Object, Object[], Object> ictEndDream() { return isEnabled() && effects != null && effects.dreamNeeded() ? dreamCallback : null; }
    public String namespace() { return "kaleidoscope_end"; }
    public String command() { return "ke"; }
    private SourceFeatureDecoration plantDecoration;

    @Override public void onEnable() {
        super.onEnable();
        plantDecoration = new SourceFeatureDecoration(getClassLoader(), java.util.List.of(
                new Profile("kaleidoscope_end:suspicious_end_stone_buried", "UNDERGROUND_ORES", 0),
                new Profile("kaleidoscope_end:suspicious_end_stone_large", "UNDERGROUND_ORES", 1),
                new Profile("kaleidoscope_end:suspicious_end_stone_small", "UNDERGROUND_ORES", 2),
                new Profile("kaleidoscope_end:dream_berry", "UNDERGROUND_DECORATION", 0),
                new Profile("kaleidoscope_end:ender_mint", "VEGETAL_DECORATION", 0)));
        getServer().getPluginManager().registerEvents(plantDecoration, this);
        effects = new EndEffects(this); voidCallback = effects::voidActive;voidDamageCallback=effects::voidDamage;
        var combat=new ict.minesunshineone.end.effect.VoidCombatSettings();registerParser(combat);
        enchantments=new ict.minesunshineone.end.item.VoidEnchantments(this,combat);getServer().getPluginManager().registerEvents(enchantments,this);
        walker=new ict.minesunshineone.addons.item.WalkerEnchantments(this,false);walkerCallback=walker::modify;getServer().getPluginManager().registerEvents(walker,this);
        var conch=new ict.minesunshineone.end.item.ConchEnchanting();conchCallback=conch::modify;conchHook=new ict.minesunshineone.end.item.ConchMenuHook();
        endermites=new ict.minesunshineone.end.entity.EndermiteFarming(this);getServer().getPluginManager().registerEvents(endermites,this);
        getServer().getPluginManager().registerEvents(new ict.minesunshineone.end.block.ChorusFlowerHarvest(),this);
        if(getServer().getPluginManager().isPluginEnabled("KaleidoscopeCookeryPlugin"))getServer().getPluginManager().registerEvents(new ict.minesunshineone.end.block.EnderMintSickleListener(),this);
        ict.minesunshineone.end.block.ArchaeologyBehavior.registerEnchantLoot();
        net.momirealms.craftengine.core.block.behavior.BlockBehaviors.register(net.momirealms.craftengine.core.util.Key.of(ict.minesunshineone.end.block.ArchaeologyBehavior.TYPE),
                (block,section)->new ict.minesunshineone.end.block.ArchaeologyBehavior(block,section,this));
        for(String name:java.util.List.of("suspicious_end_stone","suspicious_purpur_block","suspicious_dragon_egg")){
            var id=net.momirealms.craftengine.core.util.Key.of("kaleidoscope_end:"+name);
            net.momirealms.craftengine.core.item.behavior.ItemBehaviors.register(id,(pack,path,item,section)->new ict.minesunshineone.addons.item.GuardedBlockItemBehavior(item,id){
                @Override protected net.momirealms.craftengine.core.block.ImmutableBlockState updateBlockStateProperties(net.momirealms.craftengine.core.block.ImmutableBlockState state,net.momirealms.craftengine.core.item.Item stack){return state;}
            });
        }
        archaeologyEggShape=new ict.minesunshineone.addons.block.StateBlockShape("kaleidoscope_end:suspicious_dragon_egg",state->new double[][]{{1,0,1,15,16,15}},true); // shortcut: client collision uses the vanilla egg carrier; revisit when CE has a matching client shape.
        getServer().getPluginManager().registerEvents(archaeologyEggShape,this);archaeologyEggShape.bind();
        archaeology=new ict.minesunshineone.end.block.ArchaeologyNative(this);
        getServer().getPluginManager().registerEvents(new ict.minesunshineone.end.block.ArchaeologyAcquisition(this),this);
        breathBucket=new ict.minesunshineone.end.item.DragonBreathBucketBehavior();breathCollect=breathBucket::collect;
        net.momirealms.craftengine.core.item.behavior.ItemBehaviors.register(net.momirealms.craftengine.core.util.Key.of(ict.minesunshineone.end.item.DragonBreathBucketBehavior.ID),(pack,path,id,config)->breathBucket);
        getServer().getPluginManager().registerEvents(breathBucket,this);breathHook=new ict.minesunshineone.end.item.DragonBreathBucketHook();
        for(String id:java.util.List.of(ict.minesunshineone.end.block.DreamBerryBehavior.HEAD,ict.minesunshineone.end.block.DreamBerryBehavior.BODY))
            net.momirealms.craftengine.core.block.behavior.BlockBehaviors.register(net.momirealms.craftengine.core.util.Key.of(id),(block,section)->new ict.minesunshineone.end.block.DreamBerryBehavior(block,id.equals(ict.minesunshineone.end.block.DreamBerryBehavior.HEAD)));
        net.momirealms.craftengine.core.item.behavior.ItemBehaviors.register(net.momirealms.craftengine.core.util.Key.of(ict.minesunshineone.end.block.DreamBerryBehavior.FRUIT),(pack,path,id,section)->new ict.minesunshineone.addons.item.GuardedBlockItemBehavior(id,net.momirealms.craftengine.core.util.Key.of(ict.minesunshineone.end.block.DreamBerryBehavior.HEAD)));
        dreamHeadShape=new ict.minesunshineone.addons.block.StateBlockShape(ict.minesunshineone.end.block.DreamBerryBehavior.HEAD,state->new double[][]{{1,0,1,15,16,15}},false);
        dreamBodyShape=new ict.minesunshineone.addons.block.StateBlockShape(ict.minesunshineone.end.block.DreamBerryBehavior.BODY,state->new double[][]{{1,0,1,15,16,15}},false);
        getServer().getPluginManager().registerEvents(dreamHeadShape,this);dreamHeadShape.bind();getServer().getPluginManager().registerEvents(dreamBodyShape,this);dreamBodyShape.bind();
        dragonDust=new ict.minesunshineone.end.item.DragonDustBehavior(this);
        net.momirealms.craftengine.core.item.behavior.ItemBehaviors.register(net.momirealms.craftengine.core.util.Key.of(ict.minesunshineone.end.item.DragonDustBehavior.ID),(pack,path,id,config)->dragonDust);
        getServer().getPluginManager().registerEvents(dragonDust,this);
        net.momirealms.craftengine.core.block.behavior.BlockBehaviors.register(
                net.momirealms.craftengine.core.util.Key.of(ict.minesunshineone.end.block.EnderMintBehavior.ID),
                ict.minesunshineone.end.block.EnderMintBehavior::new);
        net.momirealms.craftengine.core.block.behavior.BlockBehaviors.register(
                net.momirealms.craftengine.core.util.Key.of(ict.minesunshineone.end.block.DragonEggShellBehavior.ID),
                (block,config)->new ict.minesunshineone.end.block.DragonEggShellBehavior(block,this));
        shellShape=new ict.minesunshineone.addons.block.StateBlockShape(ict.minesunshineone.end.block.DragonEggShellBehavior.ID,state->new double[][]{{1,0,1,15,11,15}},true);
        getServer().getPluginManager().registerEvents(shellShape,this);
        getServer().getPluginManager().registerEvents(new ict.minesunshineone.end.block.DragonEggShellListener(),this);
        dreamCallback = effects::dreamOverride;
        hooks = new EndEffectHooks(); dreamHooks = new DreamHooks(); effects.start();
    }
    @Override public void onDisable(){try{if(walker!=null)walker.close();}finally{walkerCallback=null;try{if(conchHook!=null)conchHook.close();}finally{conchCallback=null;try{if(enchantments!=null)enchantments.close();}finally{try{if(endermites!=null)endermites.close();}finally{closeArchaeology();}}}}}
    private void closeArchaeology() { try{if(archaeology!=null)archaeology.close();}finally{try{if(archaeologyEggShape!=null)archaeologyEggShape.close();}finally{try { if(breathHook!=null)breathHook.close(); } finally { breathCollect=null;if(breathBucket!=null)breathBucket.close();closeDream(); } }} }
    private void closeDream() { try { if(dreamHeadShape!=null)dreamHeadShape.close(); } finally { try { if(dreamBodyShape!=null)dreamBodyShape.close(); } finally { try { if(shellShape!=null)shellShape.close(); } finally { try { if (dreamHooks != null) dreamHooks.close(); } finally {
        dreamCallback = null; try { if (hooks != null) hooks.close(); } finally {
            try { if (plantDecoration != null) plantDecoration.close(); } finally { super.onDisable(); }
        }
    } } } } }
}
