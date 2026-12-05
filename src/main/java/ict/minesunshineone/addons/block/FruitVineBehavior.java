package ict.minesunshineone.addons.block;

import ict.minesunshineone.addons.util.SourceItems;
import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.bukkit.block.behavior.AbstractCanSurviveBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.*;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.util.RandomSourceProxy;
import net.momirealms.craftengine.proxy.minecraft.core.BlockPosProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.*;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.SupportTypeProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import java.lang.invoke.*;
import java.util.*;

/** Constant-work native random ticks; no vine-height scan and no per-plant task. */
public class FruitVineBehavior extends AbstractCanSurviveBlockBehavior implements RandomTickBlock,BonemealableBlock {
    public record Profile(String head,String body,String fruit,Direction growth,boolean cave) {}
    private final Profile profile;
    private final boolean head;
    private static final MethodHandle INT=random("nextInt",int.class,int.class),FLOAT=random("nextFloat",float.class),DOUBLE=random("nextDouble",double.class);
    private static final MethodHandle SPREAD=spread();
    public FruitVineBehavior(BlockDefinition block,boolean head,Profile profile){super(block,1);this.head=head;this.profile=profile;}
    private static MethodHandle random(String name,Class<?> result,Class<?>... arguments){
        try{return MethodHandles.publicLookup().findVirtual(RandomSourceProxy.CLASS,name,MethodType.methodType(result,arguments)).asType(MethodType.methodType(result,java.util.stream.Stream.concat(java.util.stream.Stream.of(Object.class),Arrays.stream(arguments)).toArray(Class<?>[]::new)));}
        catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}
    }
    private static int age(Object level){try{return (int)INT.invokeExact(LevelAccessorProxy.INSTANCE.getRandom(level),25);}catch(Throwable error){throw new IllegalStateException("Vine random age failed",error);}}
    private static MethodHandle spread(){try{return MethodHandles.publicLookup().findStatic(Class.forName("org.bukkit.craftbukkit.event.CraftEventFactory"),"handleBlockSpreadEvent",MethodType.methodType(boolean.class,Class.forName("net.minecraft.world.level.LevelAccessor"),Class.forName("net.minecraft.core.BlockPos"),Class.forName("net.minecraft.core.BlockPos"),Class.forName("net.minecraft.world.level.block.state.BlockState"),int.class)).asType(MethodType.methodType(boolean.class,Object.class,Object.class,Object.class,Object.class,int.class));}catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}}
    public static FruitVineBehavior from(ImmutableBlockState state){return state==null?null:state.behavior().getFirst(FruitVineBehavior.class);}
    private static Object relative(Object pos,Direction direction){return BlockPosProxy.INSTANCE.relative(pos,DirectionUtils.toNMSDirection(direction));}
    private static boolean berry(ImmutableBlockState state){return state.get(state.<Boolean>getProperty("berries"));}
    private static ImmutableBlockState berries(ImmutableBlockState state,boolean value){return state.with(state.<Boolean>getProperty("berries"),value);}
    private ImmutableBlockState part(boolean head,boolean berries,Object level){var block=CraftEngineBlocks.byId(Key.of(head?profile.head:profile.body));if(block==null)return null;var state=berries(block.defaultState(),berries);return head?state.with(state.<Integer>getProperty("age"),age(level)):state;}
    private boolean vine(Object raw){var state=BlockStateUtils.getNullableCustomBlockState(raw);return state!=null&&(state.owner().value().id().asString().equals(profile.head)||state.owner().value().id().asString().equals(profile.body));}
    public static boolean known(Location at){return at.getBlockY()>=at.getWorld().getMinHeight()&&at.getBlockY()<at.getWorld().getMaxHeight()&&at.getWorld().isChunkLoaded(at.getBlockX()>>4,at.getBlockZ()>>4)&&Bukkit.isOwnedByCurrentRegion(at);}
    private static Location location(Object level,Object pos){var p=LocationUtils.fromBlockPos(pos);return new Location(LevelProxy.INSTANCE.getWorld(level),p.x(),p.y(),p.z());}
    private static boolean ready(Object level,Object pos,ImmutableBlockState expected){return known(location(level,pos))&&BlockStateUtils.getNullableCustomBlockState(BlockGetterProxy.INSTANCE.getBlockState(level,pos))==expected;}
    @Override public void onPlace(Object block,Object[] args){} // Source only schedules a survival check after losing its support.
    @Override protected boolean canSurvive(Object block,Object state,Object level,Object pos){
        Object support=relative(pos,profile.growth.opposite()),raw=BlockGetterProxy.INSTANCE.getBlockState(level,support);
        return vine(raw)||BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isFaceSturdy(raw,level,support,DirectionUtils.toNMSDirection(profile.growth),SupportTypeProxy.FULL);
    }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context,ImmutableBlockState state){
        Object level=context.getLevel().minecraftWorld(),pos=LocationUtils.toBlockPos(context.getClickedPos());
        if(!known(location(level,pos)))return null;
        return part(!vine(BlockGetterProxy.INSTANCE.getBlockState(level,relative(pos,profile.growth))),false,level);
    }
    @Override public Object updateShape(Object block,Object[] args){
        var state=BlockStateUtils.getNullableCustomBlockState(args[0]);if(from(state)!=this)return args[0];
        var direction=DirectionUtils.fromNMSDirection(args[updateShape$direction]);Object level=args[updateShape$level],pos=args[updateShape$blockPos];
        if(direction==profile.growth.opposite()&&!canSurvive(block,args[0],level,pos))LevelAccessorProxy.INSTANCE.scheduleTick$0(level,pos,block,1);
        if(direction==profile.growth&&head==vine(args[updateShape$neighborState])){
            var converted=part(!head,profile.cave&&berry(state),level);if(converted!=null)return converted.customBlockState().minecraftState();
        }
        return args[0];
    }
    @Override public boolean canRandomlyTick(ImmutableBlockState state){return head&&state.get(state.<Integer>getProperty("age"))<25;}
    @Override public void randomTick(Object block,Object[] args){
        var state=BlockStateUtils.getNullableCustomBlockState(args[0]);if(from(state)!=this||!canRandomlyTick(state)||!ready(args[1],args[2],state))return;
        try{
            if((double)DOUBLE.invokeExact(args[3])>=.1)return;
            Object target=relative(args[2],profile.growth);if(!known(location(args[1],target))||!BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isAir(BlockGetterProxy.INSTANCE.getBlockState(args[1],target)))return;
            boolean fruit=profile.cave?(float)FLOAT.invokeExact(LevelAccessorProxy.INSTANCE.getRandom(args[1]))<.11f:berry(state);var next=berries(state,fruit).with(state.<Integer>getProperty("age"),state.get(state.<Integer>getProperty("age"))+1);
            if(!(boolean)SPREAD.invokeExact(args[1],args[2],target,next.customBlockState().minecraftState(),UpdateFlags.UPDATE_ALL))return;
        }catch(Throwable error){throw new IllegalStateException("Fruit vine native random growth failed",error);}
    }
    @Override public boolean isValidBonemealTarget(Object block,Object[] args){var state=BlockStateUtils.getNullableCustomBlockState(args[2]);return from(state)==this&&(!profile.cave||!berry(state));}
    @Override public boolean isBonemealSuccess(Object block,Object[] args){return true;}
    @Override public void performBonemeal(Object block,Object[] args){
        var state=BlockStateUtils.getNullableCustomBlockState(args[3]);if(from(state)!=this||!ready(args[0],args[2],state))return;
        boolean harvest=berry(state);if(harvest&&profile.cave)return;
        var next=berries(state,!harvest).customBlockState().minecraftState();
        if(!LevelWriterProxy.INSTANCE.setBlock(args[0],args[2],next,UpdateFlags.UPDATE_CLIENTS))return;
        if(harvest){
            var fruit=SourceItems.create(profile.fruit,1);
            // The source fertilizer path has no player in its game event, even when a player used the fertilizer.
            VineNativeFeedback.harvested(args[0],args[2],null,next,fruit==null?List.of():List.of(fruit));
        }
    }
    @Override public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext context,ImmutableBlockState state){return head&&canRandomlyTick(state)&&context.getItem().id().asString().equals("minecraft:shears");}
    @Override public InteractionResult useOnBlock(UseOnContext context,ImmutableBlockState state){
        if(context.getPlayer()==null)return InteractionResult.PASS;
        var actor=(Player)context.getPlayer().platformPlayer();Object level=context.getLevel().minecraftWorld(),pos=LocationUtils.toBlockPos(context.getClickedPos());
        if(!Bukkit.isOwnedByCurrentRegion(actor)||!ready(level,pos,state)||actor.isDead()||!actor.isValid()||actor.getGameMode()==GameMode.SPECTATOR)return InteractionResult.FAIL;
        var slot=context.getHand()==InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;
        var at=location(level,pos);var before=actor.getLocation();var held=actor.getInventory().getItem(slot).clone();
        boolean secondary=actor.isSneaking()&&(!actor.getInventory().getItemInMainHand().isEmpty()||!actor.getInventory().getItemInOffHand().isEmpty());
        boolean shear=head&&SourceItems.id(held).equals("minecraft:shears")&&canRandomlyTick(state)&&(secondary||context.getHand()==InteractionHand.OFF_HAND||!berry(state));
        if(!shear&&(context.getHand()!=InteractionHand.MAIN_HAND||secondary))return InteractionResult.PASS;
        if(!shear&&!berry(state))return InteractionResult.PASS;
        if(!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.INTERACT,at)||!same(actor,at,before,held,slot,state))return InteractionResult.FAIL;
        if(shear){
            VineNativeFeedback.beforeShear(actor,pos,held);
            if(!same(actor,at,before,held,slot,state))return InteractionResult.FAIL;
            var next=state.with(state.<Integer>getProperty("age"),25);
            if(!CraftEngineBlocks.place(at,next,false))return InteractionResult.FAIL;
            VineNativeFeedback.sheared(level,pos,actor,next.customBlockState().minecraftState(),state.visualBlockState().minecraftState());
            context.getItem().hurtAndBreak(1,context.getPlayer(),context.getHand()==InteractionHand.MAIN_HAND?net.momirealms.craftengine.core.entity.EquipmentSlot.MAINHAND:net.momirealms.craftengine.core.entity.EquipmentSlot.OFFHAND);
        }else{
            var fruit=SourceItems.create(profile.fruit,1);if(fruit==null)return InteractionResult.FAIL;
            var event=new PlayerHarvestBlockEvent(actor,at.getBlock(),EquipmentSlot.HAND,new ArrayList<>(List.of(fruit)));event.callEvent();
            if(event.isCancelled()||!same(actor,at,before,held,slot,state))return InteractionResult.FAIL;
            var next=berries(state,false);
            if(!CraftEngineBlocks.place(at,next,false))return InteractionResult.FAIL;
            VineNativeFeedback.harvested(level,pos,actor,next.customBlockState().minecraftState(),event.getItemsHarvested());
        }
        return InteractionResult.SUCCESS_AND_CANCEL;
    }
    private static boolean same(Player actor,Location at,Location before,ItemStack held,EquipmentSlot slot,ImmutableBlockState state){return Bukkit.isOwnedByCurrentRegion(actor)&&known(at)&&actor.isValid()&&!actor.isDead()&&actor.getGameMode()!=GameMode.SPECTATOR&&actor.getWorld()==at.getWorld()&&actor.getLocation().distanceSquared(before)==0&&actor.getInventory().getItem(slot).equals(held)&&CraftEngineBlocks.getCustomBlockState(at.getBlock())==state;}
    @Override public InteractionResult useWithoutItem(UseOnContext context,ImmutableBlockState state){return useOnBlock(context,state);}
}
