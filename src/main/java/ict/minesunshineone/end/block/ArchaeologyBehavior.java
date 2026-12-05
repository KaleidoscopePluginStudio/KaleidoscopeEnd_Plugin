package ict.minesunshineone.end.block;

import ict.minesunshineone.end.block.entity.ArchaeologyController;

import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.bukkit.block.behavior.*;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.loot.LootTable;
import net.momirealms.craftengine.core.loot.function.LootFunctions;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelAccessorProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.FallingBlockProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.bukkit.plugin.injector.FallingBlockEntityGenerator;
import java.lang.invoke.*;
import org.bukkit.*;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.plugin.java.JavaPlugin;

public final class ArchaeologyBehavior extends BukkitBlockBehavior implements EntityBlock,BukkitFallableBlock {
    public static final String NS="kaleidoscope_end:",TYPE=NS+"archaeology";
    public final JavaPlugin plugin;public final Material turnsInto;public final LootTable loot;
    private static final MethodHandle DISABLE_DROP;
    static{try{DISABLE_DROP=MethodHandles.publicLookup().findVirtual(Class.forName("net.minecraft.world.entity.item.FallingBlockEntity"),"disableDrop",MethodType.methodType(void.class)).asType(MethodType.methodType(void.class,Object.class));}catch(ReflectiveOperationException error){throw new IllegalStateException("Native archaeology falling API changed",error);}}
    public ArchaeologyBehavior(BlockDefinition block,ConfigSection section,JavaPlugin plugin){
        super(block);this.plugin=plugin;turnsInto=Material.matchMaterial(section.getNonEmptyString("turns_into"));
        if(!(block.<Integer>getProperty("dusted") instanceof net.momirealms.craftengine.core.block.property.IntegerProperty dusted)||dusted.min!=0||dusted.max!=3)throw new IllegalArgumentException("Archaeology requires dusted 0..3");
        if(turnsInto!=Material.END_STONE&&turnsInto!=Material.PURPUR_BLOCK&&turnsInto!=Material.DRAGON_EGG)throw new IllegalArgumentException("Unknown archaeology substrate");
        loot=LootTable.fromConfig(section.getNonNullSection("brush_loot"));
    }
    public static ArchaeologyBehavior from(ImmutableBlockState state){return state==null?null:state.behavior().getFirst(ArchaeologyBehavior.class);}
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context,ImmutableBlockState state){return state.with(state.<Integer>getProperty("dusted"),0);}
    @Override public void initControllerId(int id){}
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity){return new ArchaeologyController(entity,this);}
    public boolean egg(){return turnsInto==Material.DRAGON_EGG;}
    private void schedule(Object block,Object level,Object pos){LevelAccessorProxy.INSTANCE.scheduleTick$0(level,pos,block,egg()?5:2);}
    @Override public void onPlace(Object block,Object[] args){schedule(block,args[1],args[2]);}
    @Override public Object updateShape(Object block,Object[] args){schedule(block,args[updateShape$level],args[updateShape$blockPos]);return args[0];}
    @Override public void tick(Object block,Object[] args){
        var pos=LocationUtils.fromBlockPos(args[2]);var world=LevelProxy.INSTANCE.getWorld(args[1]);var at=new Location(world,pos.x(),pos.y(),pos.z());
        if(!plugin.isEnabled()||!Bukkit.isOwnedByCurrentRegion(at))return;
        var controller=ArchaeologyController.at(at);if(controller!=null&&!egg())controller.decay();
        var current=CraftEngineBlocks.getCustomBlockState(at.getBlock());if(from(current)!=this||pos.y()<world.getMinHeight())return;
        Object below=BlockGetterProxy.INSTANCE.getBlockState(args[1],LocationUtils.toBlockPos(pos.x(),pos.y()-1,pos.z()));
        boolean free=FallingBlockProxy.INSTANCE.isFree(below);
        if(egg())free=free||at.clone().add(0,-1,0).getBlock().isReplaceable();
        if(!free)return;
        Object falling=FallingBlockEntityGenerator.fall(args[1],args[2],current.customBlockState().minecraftState());
        if(!egg())try{DISABLE_DROP.invokeExact(falling);}catch(Throwable error){throw new IllegalStateException("Cannot disable archaeology falling drops",error);}
    }
    @Override public void onBrokenAfterFall(Object block,Object[] args){var world=LevelProxy.INSTANCE.getWorld(args[0]);var entity=EntityProxy.INSTANCE.getBukkitEntity(args[2]);if(Bukkit.isOwnedByCurrentRegion(entity)){world.playEffect(entity.getLocation(),Effect.STEP_SOUND,turnsInto);world.sendGameEvent(entity,GameEvent.BLOCK_DESTROY,entity.getLocation().toVector());}}
    @Override public void attack(Object block,Object[] args){if(!egg())return;var entity=EntityProxy.INSTANCE.getBukkitEntity(args[3]);if(entity instanceof org.bukkit.entity.Player actor){var pos=LocationUtils.fromBlockPos(args[2]);ArchaeologyEggTeleport.move(actor,new Location(LevelProxy.INSTANCE.getWorld(args[1]),pos.x(),pos.y(),pos.z()));}}
    public static void registerEnchantLoot(){
        LootFunctions.register(Key.of(NS+"archaeology_enchantment"),section->{
            var key=section.getNonNullIdentifier("enchantment");var enchantment=Registry.ENCHANTMENT.get(NamespacedKey.fromString(key.asString()));
            if(enchantment==null)throw new IllegalArgumentException("Unknown archaeology enchantment "+key);
            var level=section.getNonNullNumber("level");
            return (Item item,net.momirealms.craftengine.core.loot.LootContext context)->{
                var stack=ItemStackUtils.getBukkitStack(item);if(!(stack.getItemMeta() instanceof EnchantmentStorageMeta meta))throw new IllegalArgumentException("Archaeology enchantment requires a stored-enchantment item");
                int value=level.getInt(context);if(value<1||value>255)throw new IllegalArgumentException("Invalid archaeology enchantment level");
                meta.addStoredEnchant(enchantment,value,true);stack.setItemMeta(meta);return ItemStackUtils.wrap(stack);
            };
        });
    }
}
