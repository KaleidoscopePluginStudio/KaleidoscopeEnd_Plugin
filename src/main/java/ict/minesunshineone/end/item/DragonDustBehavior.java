package ict.minesunshineone.end.item;

import ict.minesunshineone.addons.util.SourceItems;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.InteractionHandProxy;
import net.momirealms.craftengine.proxy.minecraft.world.InteractionResultProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.context.UseOnContextProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.BonemealableBlockProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.*;
import org.bukkit.*;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.lang.invoke.*;
import java.util.Map;

/** Reuses the native attributed bone-meal transaction; only its disposable stack is consumed. */
public final class DragonDustBehavior extends ItemBehavior implements Listener {
    public static final String ID="kaleidoscope_end:dragon_dust";
    private static final net.kyori.adventure.key.Key COOLDOWN=net.kyori.adventure.key.Key.key(ID);
    private final JavaPlugin plugin;
    private final ThreadLocal<Use> active=new ThreadLocal<>();
    private static final class Use {
        final Player player;final Location at;final EquipmentSlot slot;final ItemStack held;boolean cancelled;
        Use(Player player,Location at,EquipmentSlot slot,ItemStack held){this.player=player;this.at=at;this.slot=slot;this.held=held.clone();}
    }
    public DragonDustBehavior(JavaPlugin plugin){this.plugin=plugin;}
    private static boolean known(Location at){return at.getWorld().isChunkLoaded(at.getBlockX()>>4,at.getBlockZ()>>4)&&Bukkit.isOwnedByCurrentRegion(at);}
    private boolean ready(Use use){return plugin.isEnabled()&&Bukkit.isOwnedByCurrentRegion(use.player)&&use.player.isValid()&&!use.player.isDead()
        &&use.player.getWorld()==use.at.getWorld()&&use.player.getGameMode()!=GameMode.SPECTATOR&&use.player.getGameMode()!=GameMode.ADVENTURE
        &&known(use.at)&&use.player.getInventory().getItem(use.slot).equals(use.held);}
    private boolean allowed(Use use,Location at){return known(at)&&at.getWorld()==use.at.getWorld()
        &&BukkitCraftEngine.instance().antiGriefProvider().test(use.player,Flag.INTERACT,at)
        &&BukkitCraftEngine.instance().antiGriefProvider().test(use.player,Flag.PLACE,at)&&ready(use);}
    private static boolean area(Location at,int radius){
        for(int x=(at.getBlockX()-radius)>>4;x<=((at.getBlockX()+radius)>>4);x++)for(int z=(at.getBlockZ()-radius)>>4;z<=((at.getBlockZ()+radius)>>4);z++)
            if(!at.getWorld().isChunkLoaded(x,z)||!Bukkit.isOwnedByCurrentRegion(new Location(at.getWorld(),x*16,at.getY(),z*16)))return false;
        return true;
    }
    @Override public InteractionResult useOnBlock(UseOnContext context){
        if(context.getPlayer()==null||active.get()!=null)return InteractionResult.FAIL;
        var actor=(Player)context.getPlayer().platformPlayer();if(!Bukkit.isOwnedByCurrentRegion(actor))return InteractionResult.FAIL;
        var pos=context.getClickedPos();var at=new Location((World)context.getLevel().platformWorld(),pos.x(),pos.y(),pos.z());
        var slot=context.getHand()==InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;var held=actor.getInventory().getItem(slot);
        if(!SourceItems.id(held).equals(ID))return InteractionResult.PASS;
        var use=new Use(actor,at,slot,held);if(!ready(use)||actor.getCooldown(COOLDOWN)>0||!allowed(use,at))return InteractionResult.FAIL;
        var data=at.getBlock().getBlockData();var state=BlockStateUtils.blockDataToBlockState(data);var block=BlockStateUtils.getBlockOwner(state);
        int radius;
        if(BonemealableBlockProxy.CLASS.isInstance(block)){
            var custom=CraftEngineBlocks.getCustomBlockState(at.getBlock());
            String id=custom==null?"":custom.owner().value().id().asString();
            boolean crop=data instanceof Ageable||id.equals("kaleidoscope_end:ender_mint")||id.equals("kaleidoscope_chinesefood:eggplant_crop")||id.equals("kaleidoscope_nether:poisonous_fruit")||id.equals("kaleidoscope_nether:soul_pepper");
            radius=crop?1:32;
        }else{
            var side=at.clone().add(context.getClickedFace().stepX(),context.getClickedFace().stepY(),context.getClickedFace().stepZ());
            if(!known(side))return InteractionResult.FAIL;
            if(side.getBlock().getType()!=Material.WATER||!(side.getBlock().getBlockData() instanceof Levelled water)||water.getLevel()!=0)return InteractionResult.PASS;
            radius=8;
        }
        if(!area(at,radius)||!ready(use))return InteractionResult.FAIL;
        Object level=context.getLevel().minecraftWorld();if(!Native.available(level))return InteractionResult.FAIL;
        var dummy=Item.byId(Key.of("minecraft:bone_meal")).copyWithCount(1);var hit=context.getClickedLocation();
        Object nativeHit=BlockHitResultProxy.INSTANCE.newInstance(Vec3Proxy.INSTANCE.newInstance(hit.x(),hit.y(),hit.z()),DirectionUtils.toNMSDirection(context.getClickedFace()),LocationUtils.toBlockPos(pos),context.isInside());
        Object nativeContext=UseOnContextProxy.INSTANCE.newInstance(level,context.getPlayer().minecraftPlayer(),context.getHand()==InteractionHand.MAIN_HAND?InteractionHandProxy.MAIN_HAND:InteractionHandProxy.OFF_HAND,dummy.minecraftItem(),nativeHit);
        active.set(use);
        boolean success;
        try{success=InteractionResultProxy.INSTANCE.consumesAction(Native.use(dummy.minecraftItem(),nativeContext));}finally{active.remove();}
        if(!success)return InteractionResult.PASS;
        if(!use.cancelled&&ready(use)){actor.setCooldown(COOLDOWN,100);if(context.getHand()==InteractionHand.MAIN_HAND)actor.swingMainHand();else actor.swingOffHand();}
        return InteractionResult.SUCCESS_AND_CANCEL;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void fertilize(BlockFertilizeEvent event){
        var use=active.get();if(use==null||event.getPlayer()!=use.player)return;
        if(!ready(use)){event.setCancelled(true);return;}
        for(var state:event.getBlocks())if(!allowed(use,state.getLocation())){event.setCancelled(true);return;}
    }
    @EventHandler(priority=EventPriority.MONITOR) public void fertilized(BlockFertilizeEvent event){var use=active.get();if(use!=null&&event.getPlayer()==use.player&&event.isCancelled())use.cancelled=true;}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void grow(BlockGrowEvent event){var use=active.get();if(use!=null&&!allowed(use,event.getBlock().getLocation()))event.setCancelled(true);}
    @EventHandler(priority=EventPriority.MONITOR) public void grew(BlockGrowEvent event){var use=active.get();if(use!=null&&event.isCancelled())use.cancelled=true;}
    private static final class Native {
        private static final MethodHandle USE,DATA,BLOCKS,TREES,STATES,TILES;
        static{try{
            var lookup=MethodHandles.publicLookup();Class<?> stack=Class.forName("net.minecraft.world.item.ItemStack"),context=Class.forName("net.minecraft.world.item.context.UseOnContext");
            USE=lookup.unreflect(stack.getMethod("useOn",context)).asType(MethodType.methodType(Object.class,Object.class,Object.class));
            DATA=lookup.unreflect(Class.forName("net.minecraft.server.level.ServerLevel").getMethod("getCurrentWorldData")).asType(MethodType.methodType(Object.class,Object.class));
            var data=Class.forName("io.papermc.paper.threadedregions.RegionizedWorldData");
            BLOCKS=lookup.unreflectGetter(data.getField("captureBlockStates")).asType(MethodType.methodType(boolean.class,Object.class));
            TREES=lookup.unreflectGetter(data.getField("captureTreeGeneration")).asType(MethodType.methodType(boolean.class,Object.class));
            STATES=lookup.unreflectGetter(data.getField("capturedBlockStates")).asType(MethodType.methodType(Map.class,Object.class));
            TILES=lookup.unreflectGetter(data.getField("capturedTileEntities")).asType(MethodType.methodType(Map.class,Object.class));
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Native bone-meal transaction API changed",error);}}
        static boolean available(Object level){try{Object data=DATA.invokeExact(level);return !(boolean)BLOCKS.invokeExact(data)&&!(boolean)TREES.invokeExact(data)&&((Map<?,?>)STATES.invokeExact(data)).isEmpty()&&((Map<?,?>)TILES.invokeExact(data)).isEmpty();}catch(Throwable error){throw new IllegalStateException("Cannot inspect bone-meal transaction",error);}}
        static Object use(Object stack,Object context){try{return (Object)USE.invokeExact(stack,context);}catch(Throwable error){throw new IllegalStateException("Native bone-meal transaction failed",error);}}
    }
}
