package ict.minesunshineone.end.block;

import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.CropBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.*;
import net.momirealms.craftengine.core.block.property.IntegerProperty;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelWriterProxy;
import org.bukkit.*;

/** Native random ticks only; mature plants have no ticking work or block entity. */
public final class EnderMintBehavior extends BukkitBlockBehavior implements BonemealableBlock, RandomTickBlock {
    public static final String ID = "kaleidoscope_end:ender_mint";
    public static EnderMintBehavior from(ImmutableBlockState state){return state==null?null:state.behavior().getFirst(EnderMintBehavior.class);}
    private final IntegerProperty age;
    private final CropBlockBehavior bonemeal;
    public EnderMintBehavior(BlockDefinition block, ConfigSection section) {
        super(block);
        age = (IntegerProperty) block.<Integer>getProperty("age");
        bonemeal = CropBlockBehavior.FACTORY.create(block, section);
    }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return state.with(age, 0);
    }
    @Override public boolean canRandomlyTick(ImmutableBlockState state) { return state.get(age) < 7; }
    @Override public boolean isValidBonemealTarget(Object block, Object[] args) { return bonemeal.isValidBonemealTarget(block, args); }
    @Override public boolean isBonemealSuccess(Object block, Object[] args) { return true; }
    @Override public void performBonemeal(Object block, Object[] args) { bonemeal.performBonemeal(block, args); }
    @Override public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        var result = bonemeal.useOnBlock(context, state);
        // CE crop bonemeal returns PASS on a mature crop, including with an empty main hand.
        // CE only calls the source-style block useWithoutItem fallback for TRY_EMPTY_HAND.
        return result == InteractionResult.PASS && state.get(age) == 7 ? InteractionResult.TRY_EMPTY_HAND : result;
    }
    @Override public void randomTick(Object block, Object[] args) { ict.minesunshineone.addons.block.NativeCropGrowth.randomTick(blockDefinition, age, args); }
    @Override public void entityInside(Object block,Object[] args){
        var entity=net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy.INSTANCE.getBukkitEntity(args[3]);if(!(entity instanceof org.bukkit.entity.Ravager))return;
        var pos=LocationUtils.fromBlockPos(args[2]);var world=net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy.INSTANCE.getWorld(args[1]);var at=new Location(world,pos.x(),pos.y(),pos.z());
        if(!Bukkit.isOwnedByCurrentRegion(entity)||!Bukkit.isOwnedByCurrentRegion(at)||!entity.isValid()||entity.isDead()||entity.getWorld()!=world)return;
        var state=BlockStateUtils.getNullableCustomBlockState(args[0]);if(from(state)!=this||CraftEngineBlocks.getCustomBlockState(at.getBlock())!=state)return;
        if(!new io.papermc.paper.event.entity.EntityInsideBlockEvent(entity,at.getBlock()).callEvent()||!Bukkit.isOwnedByCurrentRegion(entity)||!Bukkit.isOwnedByCurrentRegion(at)||!entity.isValid()||entity.isDead()||entity.getWorld()!=world||CraftEngineBlocks.getCustomBlockState(at.getBlock())!=state)return;
        var event=new org.bukkit.event.entity.EntityChangeBlockEvent(entity,at.getBlock(),Material.AIR.createBlockData());event.setCancelled(!Boolean.TRUE.equals(world.getGameRuleValue(GameRule.MOB_GRIEFING)));event.callEvent();
        if(!event.isCancelled()&&Bukkit.isOwnedByCurrentRegion(entity)&&Bukkit.isOwnedByCurrentRegion(at)&&entity.isValid()&&!entity.isDead()&&entity.getWorld()==world&&CraftEngineBlocks.getCustomBlockState(at.getBlock())==state)LevelWriterProxy.INSTANCE.destroyBlock(args[1],args[2],true);
    }
    @Override public InteractionResult useWithoutItem(UseOnContext context, ImmutableBlockState state) {
        var player = context.getPlayer();
        if (player == null || player.isAdventureMode() || state.get(age) != 7) return InteractionResult.PASS;
        if (context.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        var actor = (org.bukkit.entity.Player) player.platformPlayer();
        var pos = context.getClickedPos(); var world = context.getLevel();
        var location = new Location((World) world.platformWorld(), pos.x(), pos.y(), pos.z());
        if(!Bukkit.isOwnedByCurrentRegion(actor)||!Bukkit.isOwnedByCurrentRegion(location))return InteractionResult.FAIL;
        if(ict.minesunshineone.addons.util.SourceItems.id(actor.getInventory().getItemInMainHand()).equals("kaleidoscopecookery:sickle"))return InteractionResult.PASS;
        return harvest(actor,location,false)?InteractionResult.SUCCESS_AND_CANCEL:InteractionResult.FAIL;
    }
    public boolean harvest(org.bukkit.entity.Player actor,Location location,boolean sickle){
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !Bukkit.isOwnedByCurrentRegion(location)
                || !actor.isValid()||actor.isDead()||actor.getGameMode() == GameMode.SPECTATOR||actor.getGameMode()==GameMode.ADVENTURE||actor.getWorld()!=location.getWorld()) return false;
        var state=CraftEngineBlocks.getCustomBlockState(location.getBlock());if(from(state)!=this||state.get(age)!=7)return false;
        var world=BukkitAdaptor.adapt(location.getWorld());var player=BukkitAdaptor.adapt(actor);var pos=new net.momirealms.craftengine.core.world.BlockPos(location.getBlockX(),location.getBlockY(),location.getBlockZ());
        var before = actor.getLocation();
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.BREAK, location)
                || !unchanged(actor, before, location, state)) return false;
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, location)
                || !unchanged(actor, before, location, state)) return false;
        WorldPosition center = new WorldPosition(world, pos.x() + .5, pos.y() + .5, pos.z() + .5);
        // Source hand harvest passes an empty tool, including creative; fortune only affects actual block breaking.
        var drops = state.getDrops(ContextHolder.builder().withParameter(DirectContextParameters.POSITION, center)
                .withParameter(DirectContextParameters.CUSTOM_BLOCK_STATE, state)
                .withOptionalParameter(DirectContextParameters.PLAYER, player).build(), world, player);
        var harvested = new java.util.ArrayList<org.bukkit.inventory.ItemStack>(drops.size());
        for (var drop : drops) harvested.add(((net.momirealms.craftengine.bukkit.item.BukkitItem) drop).getBukkitItem().clone());
        var event = new org.bukkit.event.player.PlayerHarvestBlockEvent(actor, location.getBlock(), org.bukkit.inventory.EquipmentSlot.HAND, harvested);
        if (!event.callEvent() || !unchanged(actor, before, location, state)) return false;
        if (!LevelWriterProxy.INSTANCE.setBlock(world.minecraftWorld(), LocationUtils.toBlockPos(pos),
                state.with(age, sickle?0:5).customBlockState().minecraftState(), sickle?UpdateFlags.UPDATE_ALL:UpdateFlags.UPDATE_CLIENTS)) return false;
        if (Boolean.TRUE.equals(location.getWorld().getGameRuleValue(GameRule.DO_TILE_DROPS))) {
            for (var drop : event.getItemsHarvested()) if (drop != null && !drop.isEmpty()) world.dropItemNaturally(center, BukkitAdaptor.adapt(drop));
        }
        world.playBlockSound(center, Key.of("minecraft:block.crop.break"), 1, 1);
        actor.swingMainHand();
        return true;
    }
    private boolean unchanged(org.bukkit.entity.Player actor, Location before, Location location, ImmutableBlockState state) {
        return Bukkit.isOwnedByCurrentRegion(actor) && Bukkit.isOwnedByCurrentRegion(location)
                && actor.isValid()&&!actor.isDead()
                && actor.getWorld() == location.getWorld() && actor.getLocation().distanceSquared(before) == 0
                && actor.getGameMode() != GameMode.SPECTATOR && actor.getGameMode() != GameMode.ADVENTURE
                && CraftEngineBlocks.getCustomBlockState(location.getBlock()) == state;
    }
}
