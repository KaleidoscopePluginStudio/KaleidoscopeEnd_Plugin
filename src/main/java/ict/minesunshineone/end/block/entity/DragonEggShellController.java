package ict.minesunshineone.end.block.entity;

import ict.minesunshineone.addons.block.entity.render.ItemDisplaySlots;
import ict.minesunshineone.addons.util.SourceItems;
import ict.minesunshineone.end.block.DragonEggShellBehavior;
import ict.minesunshineone.end.plugin.KaleidoscopeEndPlugin;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.lang.invoke.*;
import java.util.*;
import java.util.function.Consumer;

/** Eight stored stacks, no container automation or ticker in the source block. */
public final class DragonEggShellController extends BlockEntityController {
    private final KaleidoscopeEndPlugin plugin;
    private final ItemStack[] items=new ItemStack[8];
    private final ItemDisplaySlots display;
    private boolean removed,unloaded,suppressDrops,creativeShell;
    private long breakRevision;
    private static final MethodHandle FITS;
    static{try{FITS=MethodHandles.publicLookup().unreflect(Class.forName("net.minecraft.world.item.Item").getMethod("canFitInsideContainerItems")).asType(MethodType.methodType(boolean.class,Object.class));}
        catch(ReflectiveOperationException error){throw new IllegalStateException("Native container nesting API changed",error);}}
    public DragonEggShellController(BlockEntity entity,KaleidoscopeEndPlugin plugin){super(entity);this.plugin=plugin;Arrays.setAll(items,i->ItemStack.empty());display=new ItemDisplaySlots(plugin,entity.pos,8);}
    private World world(){return (World)blockEntity.world.world().platformWorld();}
    private Location location(){return new Location(world(),blockEntity.pos.x(),blockEntity.pos.y(),blockEntity.pos.z());}
    private boolean owned(){return plugin.isEnabled()&&!removed&&!unloaded&&blockEntity.world!=null&&Bukkit.isOwnedByCurrentRegion(location());}
    private static boolean fits(ItemStack stack){
        if(SourceItems.id(stack).equals("kaleidoscopecookery:fruit_basket"))return false;
        try{return (boolean)FITS.invokeExact(ItemStackProxy.INSTANCE.getItem(ItemStackUtils.unwrap(stack)));}catch(Throwable error){throw new IllegalStateException("Cannot test shell item nesting",error);}
    }
    public boolean interact(Player actor){
        if(!owned()||!Bukkit.isOwnedByCurrentRegion(actor)||actor.getWorld()!=world()||!actor.isValid()||actor.isDead()||actor.getGameMode()==GameMode.SPECTATOR)return false;
        if(actor.isSneaking()){
            for(int slot=0;slot<8;slot++)if(!items[slot].isEmpty()){
                ItemStack give=items[slot];items[slot]=ItemStack.empty();changed();
                actor.getInventory().addItem(give).values().forEach(left->world().dropItem(actor.getLocation(),left));
                world().playSound(location(),Sound.ENTITY_ITEM_FRAME_REMOVE_ITEM,1,1);break;
            }
            return true;
        }
        ItemStack held=actor.getInventory().getItemInMainHand();if(held.isEmpty())return false;
        if(!fits(held))return true;
        int remaining=held.getAmount();
        // ItemHandlerHelper.insertItemStacked merges all existing stacks before filling holes.
        for(int slot=0;slot<8&&remaining>0;slot++)if(!items[slot].isEmpty()&&items[slot].isSimilar(held)){
            int amount=Math.min(remaining,Math.max(0,Math.min(64,items[slot].getMaxStackSize())-items[slot].getAmount()));items[slot].add(amount);remaining-=amount;
        }
        for(int slot=0;slot<8&&remaining>0;slot++)if(items[slot].isEmpty()){
            int amount=Math.min(remaining,Math.min(64,held.getMaxStackSize()));items[slot]=held.asQuantity(amount);remaining-=amount;
        }
        if(remaining!=held.getAmount()){
            held.setAmount(remaining);changed();world().playSound(location(),Sound.ENTITY_ITEM_FRAME_ADD_ITEM,1,1);
        }
        return true;
    }
    private void changed(){blockEntity.world.blockEntityChanged(blockEntity.pos);render(blockEntity.blockState);}
    private void render(ImmutableBlockState state){
        Direction facing=state.get(state.<Direction>getProperty("facing"));float angle=switch(facing){case SOUTH->0;case WEST->90;case NORTH->180;case EAST->270;default->throw new IllegalStateException("Invalid shell facing");};
        var rotation=new Quaternionf().rotateY((float)Math.toRadians(-angle));var itemRotation=new Quaternionf(rotation).rotateY(-(float)Math.PI/2).rotateX((float)Math.PI/6);
        var draws=new ArrayList<ItemDisplaySlots.Draw>();
        for(int row=0;row<2;row++){
            float x=.1f;
            for(int column=0;column<4;column++){
                int slot=row*4+column;if(items[slot].isEmpty())continue;x+=.15f;
                var offset=new Vector3f(x-.5f,-.2f,.35f+row*.32f+(slot%2==0?-.01f:.01f)-.5f).rotate(rotation);
                draws.add(new ItemDisplaySlots.Draw(new ItemDisplaySlots.Appearance(ItemStackUtils.wrap(items[slot].asOne()),new Vector3f(.375f),itemRotation,(byte)8,-1),offset));
            }
        }
        display.publish(draws);
    }
    @Override public boolean hasElement(){return true;}
    @Override public void gatherElements(Consumer<BlockEntityElement> consumer){consumer.accept(display);}
    @Override public void onLoad(){unloaded=false;display.activate();render(blockEntity.blockState);}
    @Override public void onUnload(){unloaded=true;display.deactivate();}
    @Override public void preBlockStateChange(ImmutableBlockState state){if(owned())render(state);}
    public void drops(boolean allowed){
        suppressDrops=!allowed;long revision=++breakRevision;
        Bukkit.getRegionScheduler().run(plugin,location(),task->{if(!removed&&revision==breakRevision)suppressDrops=false;});
    }
    public void playerBreak(Player actor){if(owned()&&Bukkit.isOwnedByCurrentRegion(actor))creativeShell=actor.getGameMode()==GameMode.CREATIVE;}
    @Override public void onRemove(){
        if(removed)return;removed=true;display.deactivate();var contents=items.clone();Arrays.setAll(items,i->ItemStack.empty());
        if(suppressDrops||blockEntity.world==null||!Boolean.TRUE.equals(world().getGameRuleValue(GameRules.BLOCK_DROPS)))return;
        var at=location().add(.5,.5,.5);
        for(var stack:contents)if(!stack.isEmpty())world().dropItem(at,stack);
        if(creativeShell)world().dropItem(at,SourceItems.create(DragonEggShellBehavior.ID,1));
    }
    @Override public void saveCustomData(CompoundTag tag){
        var data=new CompoundTag();data.putInt("version",1);
        for(int slot=0;slot<8;slot++)if(!items[slot].isEmpty())data.putString("slot_"+slot,Base64.getEncoder().encodeToString(items[slot].serializeAsBytes()));
        tag.put(DragonEggShellBehavior.ID,data);
    }
    @Override public void loadCustomData(CompoundTag tag){
        var data=tag.getCompound(DragonEggShellBehavior.ID);if(data==null)return;
        if(data.getInt("version",1)!=1)throw new IllegalArgumentException("Unsupported dragon shell inventory version");
        var prepared=new ItemStack[8];
        for(int slot=0;slot<8;slot++){
            String encoded=data.getString("slot_"+slot,"");if(encoded.length()>2_800_000)throw new IllegalArgumentException("Oversized dragon shell stack");
            ItemStack stack;try{stack=encoded.isEmpty()?ItemStack.empty():ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded));}
            catch(RuntimeException error){throw new IllegalArgumentException("Invalid saved dragon shell item in slot "+slot,error);}
            if(!stack.isEmpty()&&(stack.getAmount()<1||stack.getAmount()>Math.min(64,stack.getMaxStackSize())||!fits(stack)))throw new IllegalArgumentException("Invalid dragon shell stack");prepared[slot]=stack;
        }
        System.arraycopy(prepared,0,items,0,8);
    }
}
