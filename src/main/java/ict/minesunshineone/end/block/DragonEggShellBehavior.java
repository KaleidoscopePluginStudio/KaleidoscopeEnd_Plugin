package ict.minesunshineone.end.block;

import ict.minesunshineone.end.block.entity.DragonEggShellController;
import ict.minesunshineone.end.plugin.KaleidoscopeEndPlugin;
import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.bukkit.block.behavior.WaterloggedBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.entity.player.*;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.*;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

public final class DragonEggShellBehavior extends WaterloggedBlockBehavior implements EntityBlock {
    public static final String ID="kaleidoscope_end:dragon_egg_shell";
    private final KaleidoscopeEndPlugin plugin;
    @SuppressWarnings("unchecked")
    public DragonEggShellBehavior(BlockDefinition block,KaleidoscopeEndPlugin plugin){super(block,(Property<Boolean>)block.getProperty("waterlogged"));this.plugin=plugin;}
    @Override public void initControllerId(int id){}
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity){return new DragonEggShellController(entity,plugin);}
    public static DragonEggShellController controller(Location at){
        if(!at.getWorld().isChunkLoaded(at.getBlockX()>>4,at.getBlockZ()>>4)||!Bukkit.isOwnedByCurrentRegion(at))return null;
        var entity=BukkitAdaptor.adapt(at.getWorld()).storageWorld().getBlockEntityAtIfLoaded(new BlockPos(at.getBlockX(),at.getBlockY(),at.getBlockZ()));
        return entity==null?null:entity.controller.get(DragonEggShellController.class,0);
    }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context,ImmutableBlockState state){return super.updateStateForPlacement(context,state).with(state.<Direction>getProperty("facing"),context.getHorizontalDirection().opposite());}
    @Override public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext context,ImmutableBlockState state){return true;}
    @Override public InteractionResult useOnBlock(UseOnContext context,ImmutableBlockState state){
        if(!plugin.isEnabled()||context.getPlayer()==null||context.getHand()!=InteractionHand.MAIN_HAND)return InteractionResult.PASS;
        var actor=(Player)context.getPlayer().platformPlayer();var pos=context.getClickedPos();var at=new Location((World)context.getLevel().platformWorld(),pos.x(),pos.y(),pos.z());
        if(!ready(actor,at,state))return InteractionResult.FAIL;
        if(!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.INTERACT,at)||!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.OPEN_CONTAINER,at)||!ready(actor,at,state))return InteractionResult.FAIL;
        var controller=controller(at);return controller!=null&&controller.interact(actor)?InteractionResult.SUCCESS_AND_CANCEL:InteractionResult.PASS;
    }
    private static boolean ready(Player actor,Location at,ImmutableBlockState state){return Bukkit.isOwnedByCurrentRegion(actor)&&Bukkit.isOwnedByCurrentRegion(at)&&actor.isValid()&&!actor.isDead()&&actor.getWorld()==at.getWorld()&&actor.getGameMode()!=GameMode.SPECTATOR&&CraftEngineBlocks.getCustomBlockState(at.getBlock())==state;}
    @Override public Object playerWillDestroy(Object block,Object[] args){
        var pos=LocationUtils.fromBlockPos(args[1]);var actor=(Player)EntityProxy.INSTANCE.getBukkitEntity(args[3]);
        var at=new Location(actor.getWorld(),pos.x(),pos.y(),pos.z());var controller=controller(at);
        if(controller!=null)controller.playerBreak(actor);return super.playerWillDestroy(block,args);
    }
}
