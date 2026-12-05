package ict.minesunshineone.addons.block;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.WaterloggedBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import java.util.concurrent.ThreadLocalRandom;

/** Static dolls have no inventory, block entity, ticker or periodic player query. */
public final class DollBehavior extends WaterloggedBlockBehavior {
    private final Plugin plugin;
    private final String sound;
    @SuppressWarnings("unchecked") public DollBehavior(BlockDefinition block,Plugin plugin){super(block,(Property<Boolean>)block.getProperty("waterlogged"));this.plugin=plugin;sound=block.id().namespace()+":block.doll_squeak";}
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context,ImmutableBlockState state){return super.updateStateForPlacement(context,state).with(state.<Direction>getProperty("facing"),context.getHorizontalDirection().opposite());}
    @Override public InteractionResult useOnBlock(UseOnContext context,ImmutableBlockState state){
        if(!plugin.isEnabled()||context.getPlayer()==null)return InteractionResult.PASS;
        var actor=(Player)context.getPlayer().platformPlayer();var pos=context.getClickedPos();var world=(World)context.getLevel().platformWorld();var at=new Location(world,pos.x(),pos.y(),pos.z());
        if(!world.isChunkLoaded(pos.x()>>4,pos.z()>>4)||!Bukkit.isOwnedByCurrentRegion(at)||!Bukkit.isOwnedByCurrentRegion(actor)||actor.isDead()||actor.getWorld()!=world||actor.getGameMode()==GameMode.SPECTATOR)return InteractionResult.FAIL;
        if(!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.INTERACT,at)||CraftEngineBlocks.getCustomBlockState(at.getBlock())!=state)return InteractionResult.FAIL;
        var random=ThreadLocalRandom.current();world.spawnParticle(Particle.NOTE,at.clone().add(.5+(random.nextFloat()-.5)*.5,1+random.nextFloat()*.2,.5+(random.nextFloat()-.5)*.5),0,random.nextInt(4)/24f,0,0,1);
        world.playSound(at,sound,SoundCategory.BLOCKS,1,.75f+random.nextFloat()*.5f);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }
}
