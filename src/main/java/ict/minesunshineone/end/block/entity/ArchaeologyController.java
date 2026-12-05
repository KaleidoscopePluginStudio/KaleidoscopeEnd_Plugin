package ict.minesunshineone.end.block.entity;

import ict.minesunshineone.end.block.ArchaeologyBehavior;
import ict.minesunshineone.end.block.ArchaeologyNative;
import ict.minesunshineone.end.block.ArchaeologyDrops;

import ict.minesunshineone.addons.block.entity.render.ItemDisplaySlots;
import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.util.*;
import net.momirealms.craftengine.core.world.*;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.inventory.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.lang.invoke.*;
import java.util.*;
import java.util.function.Consumer;

/** Only active brushing/decay schedules a native block tick; loot rolls once and survives unload/reload. */
public final class ArchaeologyController extends BlockEntityController {
    private static final String DATA="kaleidoscope_end:archaeology";
    private static final MethodHandle TIME;
    static{try{TIME=MethodHandles.publicLookup().findVirtual(Class.forName("net.minecraft.world.level.Level"),"getGameTime",MethodType.methodType(long.class)).asType(MethodType.methodType(long.class,Object.class));}catch(ReflectiveOperationException error){throw new IllegalStateException("Native archaeology clock changed",error);}}
    private final ArchaeologyBehavior behavior;
    private final ItemDisplaySlots display;
    private int brushes;private long resetAt,cooldown,scheduledAt;private boolean rolled,loaded;
    private Direction face;private Item loot=Item.empty();private Object adapter;
    private ItemDisplaySlots.Appearance appearance;
    public ArchaeologyController(BlockEntity entity,ArchaeologyBehavior behavior){super(entity);this.behavior=behavior;display=new ItemDisplaySlots(behavior.plugin,entity.pos,1);}
    public Location location(){return new Location((org.bukkit.World)blockEntity.world.world().platformWorld(),blockEntity.pos.x(),blockEntity.pos.y(),blockEntity.pos.z());}
    private Object level(){return blockEntity.world.world().minecraftWorld();}
    private long time(){try{return (long)TIME.invokeExact(level());}catch(Throwable error){throw new IllegalStateException("Cannot read archaeology clock",error);}}
    public int brushes(){return brushes;}
    public Item loot(){return loot.copy();}
    public boolean rolled(){return rolled;}
    public static int stage(int count){return count==0?0:count<3?1:count<6?2:3;}
    private boolean valid(){return loaded&&behavior.plugin.isEnabled()&&blockEntity.world!=null&&Bukkit.isOwnedByCurrentRegion(location())&&CraftEngineBlocks.getCustomBlockState(location().getBlock())==blockEntity.blockState;}
    private void changed(){blockEntity.world.blockEntityChanged(blockEntity.pos);}
    private void schedule(int delay){long due=time()+Math.max(1,delay);if(scheduledAt!=0&&scheduledAt<=due)return;scheduledAt=due;LevelAccessorProxy.INSTANCE.scheduleTick$0(level(),LocationUtils.toBlockPos(blockEntity.pos),BlockStateUtils.getBlockOwner(blockEntity.blockState.customBlockState().minecraftState()),Math.max(1,delay));}
    public Object adapter(ArchaeologyNative nativeHook){if(!valid())return null;if(adapter==null)adapter=nativeHook.adapter(LocationUtils.toBlockPos(blockEntity.pos),this::nativeBrush);return adapter;}
    private Boolean nativeBrush(Object[] args){
        var entity=EntityProxy.INSTANCE.getBukkitEntity(args[2]);if(!(entity instanceof Player actor))return false;
        return brush((Long)args[0],actor,Direction.values()[((Enum<?>)args[3]).ordinal()],ItemStackUtils.asCraftMirror(args[4]));
    }
    private boolean unchanged(Player actor,Location before,ImmutableBlockState expected,ItemStack tool){
        if(!valid()||blockEntity.blockState!=expected||!Bukkit.isOwnedByCurrentRegion(actor)||!actor.isValid()||actor.isDead()||actor.getWorld()!=location().getWorld()||actor.getGameMode()==GameMode.SPECTATOR||actor.getGameMode()==GameMode.ADVENTURE||actor.getLocation().distanceSquared(before)!=0)return false;
        Object raw=ItemStackUtils.wrap(tool).minecraftItem();return ItemStackUtils.wrap(actor.getInventory().getItemInMainHand()).minecraftItem()==raw||ItemStackUtils.wrap(actor.getInventory().getItemInOffHand()).minecraftItem()==raw;
    }
    public boolean brush(long now,Player actor,Direction direction,ItemStack tool){
        if(!valid()||!Bukkit.isOwnedByCurrentRegion(actor)||tool.getType()!=Material.BRUSH||actor.getWorld()!=location().getWorld())return false;
        var expected=blockEntity.blockState;var before=actor.getLocation();var at=location();
        if(!unchanged(actor,before,expected,tool)||actor.getEyeLocation().distanceSquared(at.clone().add(.5,.5,.5))>64)return false;
        if(!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.BREAK,at)||!unchanged(actor,before,expected,tool)
            ||!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.INTERACT,at)||!unchanged(actor,before,expected,tool))return false;
        if(face==null){face=direction;appearance=null;}resetAt=now+40;
        if(now<cooldown){if(!behavior.egg())schedule((int)Math.max(1,resetAt-time()));return false;}cooldown=now+10;
        int next=brushes+1;boolean complete=next>=10;
        var proposed=complete?behavior.turnsInto.createBlockData():CraftEngineBlocks.getBukkitBlockData(expected.with(expected.<Integer>getProperty("dusted"),stage(next)));
        if(complete||stage(brushes)!=stage(next)){
            var event=new EntityChangeBlockEvent(actor,at.getBlock(),proposed);
            if(!event.callEvent()||!unchanged(actor,before,expected,tool)){changed();if(!behavior.egg())schedule((int)Math.max(1,resetAt-time()));return false;}
        }
        if(!rolled){
            var cePlayer=BukkitAdaptor.adapt(actor);var world=blockEntity.world.world();
            var holder=ContextHolder.builder().withParameter(DirectContextParameters.POSITION,new WorldPosition(world,at.getX()+.5,at.getY()+.5,at.getZ()+.5))
                .withParameter(DirectContextParameters.WORLD,world).withOptionalParameter(DirectContextParameters.PLAYER,cePlayer).withParameter(DirectContextParameters.ITEM_IN_HAND,ItemStackUtils.wrap(tool)).build();
            var items=behavior.loot.getRandomItems(holder,world,cePlayer);if(items.size()>1)throw new IllegalStateException("Archaeology table must produce at most one stack");
            loot=items.isEmpty()?Item.empty():items.getFirst().copy();rolled=true;changed();
        }
        if(!unchanged(actor,before,expected,tool))return false;
        if(complete){
            // The native adapter reports completion only after the block transaction committed.
            var previous=at.getBlock().getState();
            at.getBlock().setBlockData(proposed,true);
            if(!loot.isEmpty())ArchaeologyDrops.drop(at,previous,actor,face,loot);
            at.getWorld().playSound(at,Sound.ITEM_BRUSH_BRUSHING_SAND_COMPLETE,SoundCategory.BLOCKS,1,1);
            return true;
        }
        brushes=next;sync();changed();if(!behavior.egg())schedule((int)Math.max(1,resetAt-time()));
        return false;
    }
    public void decay(){
        scheduledAt=0;if(!valid()||brushes==0)return;
        long now=time();if(now>=resetAt){brushes=Math.max(0,brushes-2);resetAt=now+4;sync();changed();}
        if(brushes==0){face=null;cooldown=resetAt=0;display.publish(List.of());}else schedule((int)Math.max(1,resetAt-now));
    }
    private void sync(){
        var state=blockEntity.blockState;var property=state.<Integer>getProperty("dusted");int dust=stage(brushes);
        if(state.get(property)==dust)return;
        var next=state.with(property,dust);if(!CraftEngineBlocks.place(location(),next,false))throw new IllegalStateException("Cannot update archaeology dust state");blockEntity.setBlockState(next);
        render();
    }
    private void render(){
        int dust=stage(brushes);
        if(dust==0||loot.isEmpty()||face==null){display.publish(List.of());return;}
        if(appearance==null)appearance=new ItemDisplaySlots.Appearance(loot.copyWithCount(1),new Vector3f(.5f),new Quaternionf().rotationY((float)Math.toRadians(face.axis()==Direction.Axis.X?176:86)),(byte)8,-1);
        display.publish(List.of(new ItemDisplaySlots.Draw(appearance,previewOffset(face,dust))));
    }
    public static Vector3f previewOffset(Direction face,int dust){
        float offset=dust/10f*.75f;
        return switch(face){case EAST->new Vector3f(.23f+offset,0,0);case WEST->new Vector3f(-.25f-offset,0,0);case UP->new Vector3f(0,.25f+offset,0);case DOWN->new Vector3f(0,-.23f-offset,0);case NORTH->new Vector3f(0,0,-.25f-offset);case SOUTH->new Vector3f(0,0,.23f+offset);};
    }
    @Override public boolean hasElement(){return true;}
    @Override public void gatherElements(Consumer<BlockEntityElement> consumer){consumer.accept(display);}
    @Override public void onLoad(){loaded=true;long now=time();resetAt=Math.min(resetAt,now+40);cooldown=Math.min(cooldown,now+10);display.activate();render();if(brushes>0&&!behavior.egg())schedule(1);}
    @Override public void onUnload(){loaded=false;scheduledAt=0;display.deactivate();}
    @Override public void onRemove(){onUnload();}
    @Override public void saveCustomData(CompoundTag tag){var data=new CompoundTag();data.putInt("version",1);data.putInt("brushes",brushes);data.putBoolean("rolled",rolled);data.putLong("reset_at",resetAt);data.putLong("cooldown",cooldown);data.putInt("face",face==null?-1:face.ordinal());if(!loot.isEmpty())data.putString("loot",Base64.getEncoder().encodeToString(ItemStackUtils.getBukkitStack(loot).serializeAsBytes()));tag.put(DATA,data);}
    @Override public void loadCustomData(CompoundTag tag){
        var data=tag.getCompound(DATA);if(data==null)return;int count=data.getInt("brushes",0),direction=data.getInt("face",-1);boolean wasRolled=data.getBoolean("rolled",false);String encoded=data.getString("loot","");
        if(data.getInt("version",1)!=1||count<0||count>9||direction< -1||direction>=Direction.values().length||encoded.length()>131072||!wasRolled&&!encoded.isEmpty()||count>0&&(!wasRolled||direction<0)||data.getLong("reset_at",0)<0||data.getLong("cooldown",0)<0)throw new IllegalArgumentException("Invalid archaeology saved state");
        Item value=encoded.isEmpty()?Item.empty():ItemStackUtils.wrap(ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded)));
        if(!value.isEmpty()&&(value.count()<1||value.count()>64))throw new IllegalArgumentException("Invalid archaeology loot count");
        brushes=count;face=direction<0?null:Direction.values()[direction];rolled=wasRolled;loot=value;appearance=null;resetAt=data.getLong("reset_at",0);cooldown=data.getLong("cooldown",0);
    }
    public static ArchaeologyController at(Location at){if(!at.getWorld().isChunkLoaded(at.getBlockX()>>4,at.getBlockZ()>>4)||!Bukkit.isOwnedByCurrentRegion(at))return null;var state=CraftEngineBlocks.getCustomBlockState(at.getBlock());if(ArchaeologyBehavior.from(state)==null)return null;var entity=BukkitAdaptor.adapt(at.getWorld()).storageWorld().getBlockEntityAtIfLoaded(new BlockPos(at.getBlockX(),at.getBlockY(),at.getBlockZ()),true);return entity==null?null:entity.controller.get(ArchaeologyController.class,0);}
}
