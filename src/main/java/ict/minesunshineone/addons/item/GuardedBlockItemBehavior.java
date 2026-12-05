package ict.minesunshineone.addons.item;

import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.*;
import org.bukkit.*;
import org.bukkit.block.BlockState;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import java.util.List;

public class GuardedBlockItemBehavior extends BlockItemBehavior {
    private record Placement(BlockPlaceContext context,ItemStack held) {}
    private final ThreadLocal<Placement> active=new ThreadLocal<>();
    private static final class Rejected extends RuntimeException {}
    private final String itemId;
    public GuardedBlockItemBehavior(Key item,Key block) { super(block);itemId=item.asString(); }
    private static boolean known(Location at) { return at.getWorld().isChunkLoaded(at.getBlockX()>>4,at.getBlockZ()>>4)&&Bukkit.isOwnedByCurrentRegion(at); }
    private boolean known(UseOnContext context,BlockPos pos) { return known(new Location((World)context.getLevel().platformWorld(),pos.x(),pos.y(),pos.z())); }
    @Override public InteractionResult useOnBlock(UseOnContext context) {
        if(!known(context,context.getClickedPos())||!known(context,context.getClickedPos().relative(context.getClickedFace())))return InteractionResult.FAIL;
        return super.useOnBlock(context);
    }
    @Override public InteractionResult place(BlockPlaceContext context) {
        if(!known(context,context.getClickedPos())||!known(context,context.getAgainstPos())||context.getPlayer()==null)return InteractionResult.FAIL;
        var actor=(org.bukkit.entity.Player)context.getPlayer().platformPlayer();
        var pos=context.getClickedPos();var at=new Location((World)context.getLevel().platformWorld(),pos.x(),pos.y(),pos.z());
        if(!Bukkit.isOwnedByCurrentRegion(actor)||actor.getWorld()!=at.getWorld()||!actor.isValid()||actor.isDead()||actor.getGameMode()==GameMode.SPECTATOR
            ||!context.getItem().id().asString().equals(itemId)||!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.PLACE,at))return InteractionResult.FAIL;
        var previous=active.get();active.set(new Placement(context,ItemStackUtils.getBukkitStack(context.getItem()).clone()));
        try{return super.place(context);}catch(Rejected rejected){return InteractionResult.FAIL;}
        finally{if(previous==null)active.remove();else active.set(previous);}
    }
    @Override protected boolean placeBlock(Location at,ImmutableBlockState state,List<BlockState> revert) {
        var placement=active.get();if(placement==null)throw new IllegalStateException("Placement context missing");
        var context=placement.context();var actor=(org.bukkit.entity.Player)context.getPlayer().platformPlayer();var slot=context.getHand()==net.momirealms.craftengine.core.entity.player.InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;
        if(!Bukkit.isOwnedByCurrentRegion(actor)||!known(at)||actor.getWorld()!=at.getWorld()||!actor.isValid()||actor.isDead()||actor.getGameMode()==GameMode.SPECTATOR
            ||!context.getLevel().getBlock(context.getClickedPos()).canBeReplaced(context)||!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.PLACE,at)
            ||!Bukkit.isOwnedByCurrentRegion(actor)||!known(at)||!actor.getInventory().getItem(slot).equals(placement.held()))throw new Rejected();
        try{if(!super.placeBlock(at,state,revert))throw new Rejected();return true;}
        catch(RuntimeException failure){if(known(at)&&CraftEngineBlocks.getCustomBlockState(at.getBlock())==state)for(var old:revert)old.update(true,false);throw failure;}
    }
}
