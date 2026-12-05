package ict.minesunshineone.end.item;

import ict.minesunshineone.addons.util.SourceItems;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.libraries.nbt.FloatTag;
import net.momirealms.craftengine.libraries.nbt.NumericTag;
import net.momirealms.craftengine.proxy.minecraft.world.InteractionHandProxy;
import net.momirealms.craftengine.proxy.minecraft.world.InteractionResultProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.*;
import org.bukkit.util.BoundingBox;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.lang.invoke.*;

/** Event-only bucket transactions; the native cloud owns effects, growth and expiry. */
public final class DragonBreathBucketBehavior extends ItemBehavior implements Listener,AutoCloseable {
    public static final String ID="kaleidoscope_end:dragon_breath_bucket";
    private static final NamespacedKey MARK=new NamespacedKey("kaleidoscope_end","bucket_dragon_breath");
    private static final MethodHandle SET_OWNER=ownerSetter();
    private final Map<UUID,Object> sources=new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> active=new ThreadLocal<>();
    private final DragonBreathPourFence pourFence=new DragonBreathPourFence();
    private static MethodHandle ownerSetter(){try{return MethodHandles.publicLookup().findVirtual(Class.forName("net.minecraft.world.entity.AreaEffectCloud"),"setOwner",MethodType.methodType(void.class,Class.forName("net.minecraft.world.entity.LivingEntity"))).asType(MethodType.methodType(void.class,Object.class,Object.class));}catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}}
    private record Use(Player actor,EquipmentSlot slot,ItemStack held,Location before) {
        boolean ready(){return Bukkit.isOwnedByCurrentRegion(actor)&&actor.isValid()&&!actor.isDead()&&actor.getGameMode()!=GameMode.SPECTATOR
            &&actor.getWorld()==before.getWorld()&&actor.getLocation().distanceSquared(before)==0&&held.equals(actor.getInventory().getItem(slot));}
    }
    private static int selectedSlot(Player actor,EquipmentSlot slot){return slot==EquipmentSlot.HAND?actor.getInventory().getHeldItemSlot():-1;}
    private static boolean known(Location at){return at.getWorld().isChunkLoaded(at.getBlockX()>>4,at.getBlockZ()>>4)&&Bukkit.isOwnedByCurrentRegion(at);}
    private static boolean allowed(Use use,Location at){return known(at)&&BukkitCraftEngine.instance().antiGriefProvider().test(use.actor,Flag.INTERACT,at)&&use.ready();}
    private static boolean owned(World world,BoundingBox box){
        for(int x=((int)Math.floor(box.getMinX()))>>4;x<=((int)Math.floor(box.getMaxX()))>>4;x++)for(int z=((int)Math.floor(box.getMinZ()))>>4;z<=((int)Math.floor(box.getMaxZ()))>>4;z++)
            if(!world.isChunkLoaded(x,z)||!Bukkit.isOwnedByCurrentRegion(world,x,z))return false;
        return true;
    }
    private static void exchange(Use use,ItemStack result){
        var remaining=use.held.clone();remaining.setAmount(remaining.getAmount()-1);
        use.actor.getInventory().setItem(use.slot,remaining.isEmpty()?result:remaining);
        if(!remaining.isEmpty())for(var extra:use.actor.getInventory().addItem(result).values())use.actor.getWorld().dropItem(use.actor.getLocation(),extra);
    }
    public Object collect(Object rawPlayer,Object hand){
        if(active.get()!=null)return InteractionResultProxy.INSTANCE.getFail();
        if(!(EntityProxy.INSTANCE.getBukkitEntity(rawPlayer) instanceof Player actor)||!Bukkit.isOwnedByCurrentRegion(actor))return null;
        var slot=hand==InteractionHandProxy.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;
        var held=actor.getInventory().getItem(slot).clone();if(held.getType()!=Material.BUCKET||!SourceItems.id(held).equals("minecraft:bucket"))return null;
        var use=new Use(actor,slot,held,actor.getLocation());if(!use.ready())return null;
        // One stock-client click can send UseItemOn then UseItem; the latter sees the newly returned bucket.
        if(pourFence.suppress(actor.getUniqueId(),actor.getWorld().getUID(),slot,selectedSlot(actor,slot),actor.getTicksLived()))
            return InteractionResultProxy.INSTANCE.getFail();
        var box=actor.getBoundingBox().expand(2);var world=actor.getWorld();if(!owned(world,box))return null;
        active.set(true);
        try{
            for(var entity:world.getNearbyEntities(box,entity->entity instanceof AreaEffectCloud)){
                var cloud=(AreaEffectCloud)entity;if(!Bukkit.isOwnedByCurrentRegion(cloud)||!cloud.isValid()||cloud.isDead())continue;
                // The source requires a currently resolved dragon owner. A poured cloud's
                // provenance tag survives loading, but its detached owner does not.
                if(!(cloud.getSource() instanceof EnderDragon))continue;
                var at=cloud.getLocation();if(!allowed(use,at))return InteractionResultProxy.INSTANCE.getFail();
                float radius=cloud.getRadius();if(!Float.isFinite(radius)||radius<0||radius>32)return InteractionResultProxy.INSTANCE.getFail();
                var definition=Item.byId(Key.of(ID));if(definition==null||definition.isEmpty())return InteractionResultProxy.INSTANCE.getFail();
                var result=definition.copyWithCount(1);result.setSparrowTag(new FloatTag(radius),"radius");
                var event=new PlayerBucketEntityEvent(actor,cloud,held.clone(),ItemStackUtils.getBukkitStack(result),slot);
                if(!event.callEvent()||!cloud.isValid()||cloud.getRadius()!=radius||!at.equals(cloud.getLocation())||!allowed(use,at))return InteractionResultProxy.INSTANCE.getFail();
                var output=event.getEntityBucket();if(output.isEmpty()||output.getAmount()!=1||!SourceItems.id(output).equals(ID))return InteractionResultProxy.INSTANCE.getFail();
                exchange(use,output.clone());cloud.remove();
                world.playSound(use.before,Sound.ITEM_BUCKET_FILL,SoundCategory.NEUTRAL,1,1);
                world.sendGameEvent(actor,GameEvent.FLUID_PICKUP,use.before.toVector());
                return InteractionResultProxy.INSTANCE.getSuccessServer();
            }
            return null;
        }finally{active.remove();}
    }
    @Override public InteractionResult useOnBlock(UseOnContext context){
        if(active.get()!=null||context.getPlayer()==null||!(context.getPlayer().platformPlayer() instanceof Player actor)||!Bukkit.isOwnedByCurrentRegion(actor))return InteractionResult.FAIL;
        if(context.getLevel().platformWorld()!=actor.getWorld())return InteractionResult.FAIL;
        var slot=context.getHand()==InteractionHand.MAIN_HAND?EquipmentSlot.HAND:EquipmentSlot.OFF_HAND;var held=actor.getInventory().getItem(slot).clone();
        if(!SourceItems.id(held).equals(ID))return InteractionResult.PASS;
        var use=new Use(actor,slot,held,actor.getLocation());var hit=context.getClickedLocation();var at=new Location(actor.getWorld(),hit.x(),hit.y(),hit.z());
        if(!allowed(use,at)||!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.PLACE,at)||!use.ready())return InteractionResult.FAIL;
        var stored=ItemStackUtils.wrap(held).getSparrowTag("radius");
        float radius=stored==null?3:stored instanceof NumericTag number?number.getAsFloat():Float.NaN;if(!Float.isFinite(radius)||radius<0||radius>32)return InteractionResult.FAIL;
        active.set(true);
        try{
            // The source owner is never spawned or ticked; keep one per world instead of sharing a dragon from another world.
            var source=sources.computeIfAbsent(actor.getWorld().getUID(),id->BukkitAdaptor.adapt(actor.getWorld().createEntity(at,EnderDragon.class)).minecraftEntity());
            var cloud=actor.getWorld().spawn(at,AreaEffectCloud.class,entity->{
                entity.setParticle(Particle.DRAGON_BREATH,1f);entity.setRadius(radius);entity.setDuration(600);entity.setRadiusPerTick((7-radius)/600);
                entity.addCustomEffect(new PotionEffect(PotionEffectType.INSTANT_DAMAGE,1,1),true);
                // This never-ticked placeholder is immutable after publication; only the current cloud's owner reference changes.
                try{SET_OWNER.invokeExact(BukkitAdaptor.adapt(entity).minecraftEntity(),source);}catch(Throwable error){throw new IllegalStateException("Cannot set dragon-breath cloud source",error);}
                entity.getPersistentDataContainer().set(MARK,PersistentDataType.BYTE,(byte)1);
            });
            if(!cloud.isValid()||!allowed(use,at)){if(cloud.isValid())cloud.remove();return InteractionResult.FAIL;}
            exchange(use,new ItemStack(Material.BUCKET));
            pourFence.settled(actor.getUniqueId(),actor.getWorld().getUID(),slot,selectedSlot(actor,slot),actor.getTicksLived());
            actor.getWorld().playSound(use.before,Sound.ITEM_BUCKET_EMPTY,SoundCategory.NEUTRAL,1,1);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }finally{active.remove();}
    }
    @EventHandler public void quit(PlayerQuitEvent event){pourFence.departed(event.getPlayer().getUniqueId());}
    @EventHandler public void unload(WorldUnloadEvent event){sources.remove(event.getWorld().getUID());pourFence.unloaded(event.getWorld().getUID());}
    @Override public void close(){sources.clear();pourFence.clear();active.remove();}
}
