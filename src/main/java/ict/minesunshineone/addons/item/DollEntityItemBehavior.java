package ict.minesunshineone.addons.item;

import ict.minesunshineone.addons.entity.DollEntities;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.minecraft.world.InteractionHandProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.LivingEntityProxy;
import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;

public final class DollEntityItemBehavior extends ItemBehavior {
    private final DollEntities entities;
    public DollEntityItemBehavior(DollEntities entities){this.entities=entities;}
    @Override public InteractionResult use(World world,net.momirealms.craftengine.core.entity.player.Player player,InteractionHand hand){
        if(player==null)return InteractionResult.PASS;var actor=(Player)player.platformPlayer();if(!actor.isSneaking())return InteractionResult.SUCCESS_AND_CANCEL;
        var slot=hand==InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;
        if(!entities.begin(actor,slot,actor.getInventory().getItem(slot)))return InteractionResult.FAIL;
        LivingEntityProxy.INSTANCE.startUsingItem(player.minecraftPlayer(),hand==InteractionHand.MAIN_HAND?InteractionHandProxy.MAIN_HAND:InteractionHandProxy.OFF_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }
    @Override public InteractionResult useOnBlock(UseOnContext context){
        if(context.getPlayer()==null)return InteractionResult.PASS;var actor=(Player)context.getPlayer().platformPlayer();if(actor.isSneaking())return InteractionResult.PASS;
        var clicked=context.getClickedPos();var spawn=clicked.relative(context.getClickedFace());var world=(org.bukkit.World)context.getLevel().platformWorld();var at=new Location(world,spawn.x()+.5,spawn.y(),spawn.z()+.5);
        if(!world.isChunkLoaded(clicked.x()>>4,clicked.z()>>4)||!org.bukkit.Bukkit.isOwnedByCurrentRegion(world,clicked.x()>>4,clicked.z()>>4))return InteractionResult.FAIL;
        var slot=context.getHand()==InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;
        return entities.place(actor,slot,actor.getInventory().getItem(slot).clone(),at,world.getBlockAt(clicked.x(),clicked.y(),clicked.z()),BlockFace.valueOf(context.getClickedFace().name()))?InteractionResult.SUCCESS_AND_CANCEL:InteractionResult.FAIL;
    }
}
