package ict.minesunshineone.end.entity;

import com.destroystokyo.paper.entity.ai.*;
import ict.minesunshineone.addons.util.SourceItems;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import io.papermc.paper.entity.RemovalReason;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Only in-love mites tick; primitive PDC values preserve the two fields saved by the source. */
public final class EndermiteFarming implements Listener,AutoCloseable {
    private static final NamespacedKey FED=new NamespacedKey("kaleidoscope_end","endermite_fed"),LOVE=new NamespacedKey("kaleidoscope_end","endermite_in_love");
    private static final GoalKey<Endermite> LOCK=GoalKey.of(Endermite.class,new NamespacedKey("kaleidoscope_end","breed_movement"));
    private final JavaPlugin plugin;private final EndermiteGoals goals=new EndermiteGoals();private final Map<UUID,State> states=new ConcurrentHashMap<>();private volatile boolean closed;
    private final class State implements Goal<Endermite> {
        final Endermite mob;final Object raw;final World world;Object temptation;ScheduledTask task;int love,time,search,removedAge;long ready;volatile boolean migrating;State partner;ItemStack food=new ItemStack(Material.AMETHYST_SHARD);
        State(Endermite mob,Object raw){this.mob=mob;this.raw=raw;world=mob.getWorld();love=Math.max(0,Math.min(600,mob.getPersistentDataContainer().getOrDefault(LOVE,PersistentDataType.INTEGER,0)));}
        @Override public boolean shouldActivate(){return !closed&&love>0;}
        @Override public GoalKey<Endermite> getKey(){return LOCK;}
        @Override public EnumSet<GoalType> getTypes(){return EnumSet.of(GoalType.MOVE,GoalType.LOOK);}
        void save(){mob.getPersistentDataContainer().set(LOVE,PersistentDataType.INTEGER,love);}
    }
    public EndermiteFarming(JavaPlugin plugin){this.plugin=plugin;}
    @EventHandler public void added(com.destroystokyo.paper.event.entity.EntityAddToWorldEvent event){if(event.getEntity() instanceof Endermite mob)attach(mob);}
    @EventHandler public void loaded(EntitiesLoadEvent event){for(Entity entity:event.getEntities())if(entity instanceof Endermite mob)attach(mob);}
    @EventHandler public void removed(com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent event){
        if(!(event.getEntity() instanceof Endermite mob))return;var state=states.get(mob.getUniqueId());if(state==null||state.raw!=BukkitAdaptor.adapt(mob).minecraftEntity())return;
        if(state.task!=null){state.task.cancel();state.task=null;}
        if(mob.getRemovalReason()==RemovalReason.CHANGED_DIMENSION){state.removedAge=mob.getTicksLived();state.partner=null;state.migrating=true;}else states.remove(mob.getUniqueId(),state);
    }
    private State attach(Endermite mob){
        if(closed||!Bukkit.isOwnedByCurrentRegion(mob))return null;Object raw=BukkitAdaptor.adapt(mob).minecraftEntity();
        var state=states.compute(mob.getUniqueId(),(id,old)->{
            if(closed)return null;if(old!=null&&old.raw==raw)return old;var next=new State(mob,raw);
            // Folia copies native entities on same-world transfers; source transient progress must survive those copies only.
            if(old!=null&&old.migrating&&old.world==next.world){next.time=old.time;next.ready=(long)mob.getTicksLived()+Math.max(0,old.ready-old.removedAge);next.food=old.food.clone();}
            return next;
        });
        if(state==null)return null;if(state.temptation==null){state.temptation=goals.attach(mob,()->!closed&&state.love==0);Bukkit.getMobGoals().addGoal(mob,1,state);if(state.love>0)start(state);}return state;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void feed(PlayerInteractEntityEvent event){
        if(!(event.getRightClicked() instanceof Endermite mob)||!Bukkit.isOwnedByCurrentRegion(mob)||!Bukkit.isOwnedByCurrentRegion(event.getPlayer()))return;
        var actor=event.getPlayer();var slot=event.getHand();var before=actor.getInventory().getItem(slot).clone();if(actor.getGameMode()==GameMode.SPECTATOR||!SourceItems.id(before).equals("minecraft:amethyst_shard"))return;
        var state=attach(mob);if(state==null||state.love>0)return;
        if(!BukkitCraftEngine.instance().antiGriefProvider().test(actor,Flag.INTERACT,mob.getLocation()))return;
        if(!mob.isValid()||mob.isDead()||!Bukkit.isOwnedByCurrentRegion(mob)||!Bukkit.isOwnedByCurrentRegion(actor)||actor.isDead()||actor.getGameMode()==GameMode.SPECTATOR||actor.getWorld()!=mob.getWorld()||actor.getLocation().distanceSquared(mob.getLocation())>64||!before.equals(actor.getInventory().getItem(slot)))return;
        if(mob.getTicksLived()>=state.ready){state.love=600;state.food=before.clone();state.food.setAmount(1);mob.getPersistentDataContainer().set(FED,PersistentDataType.BYTE,(byte)1);mob.setRemoveWhenFarAway(false);state.save();hearts(mob,7);start(state);}
        // Source survival feeding still spends a shard/clears retaliation while breeding is cooling down.
        if(actor.getGameMode()!=GameMode.CREATIVE){before.setAmount(before.getAmount()-1);actor.getInventory().setItem(slot,before);mob.setTarget(null);}
        event.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void target(EntityTargetLivingEntityEvent event){if(event.getEntity() instanceof Endermite mob&&event.getTarget() instanceof Player&&event.getReason()==EntityTargetEvent.TargetReason.CLOSEST_PLAYER&&mob.getPersistentDataContainer().getOrDefault(FED,PersistentDataType.BYTE,(byte)0)==1)event.setCancelled(true);}
    private void start(State state){if(state.task!=null)return;state.task=state.mob.getScheduler().runAtFixedRate(plugin,task->{if(closed||!state.mob.isValid()||state.mob.isDead()||state.love<=0){task.cancel();state.task=null;return;}tick(state);},()->{states.remove(state.mob.getUniqueId(),state);state.task=null;},1,1);}
    private boolean valid(State state,State other){return other!=null&&other!=state&&!other.migrating&&states.get(other.mob.getUniqueId())==other&&Bukkit.isOwnedByCurrentRegion(other.mob)&&other.mob.isValid()&&!other.mob.isDead()&&other.love>0&&other.mob.getWorld()==state.mob.getWorld()&&state.mob.getBoundingBox().expand(8).overlaps(other.mob.getBoundingBox());}
    private void tick(State state){
        if(!valid(state,state.partner)||state.search--<=0){state.partner=null;for(Entity entity:state.mob.getNearbyEntities(8,8,8))if(entity instanceof Endermite other&&Bukkit.isOwnedByCurrentRegion(other)){var candidate=states.get(other.getUniqueId());if(valid(state,candidate)){state.partner=candidate;break;}}state.search=10;}
        if(valid(state,state.partner)){var other=state.partner;double distance=state.mob.getLocation().distanceSquared(other.mob.getLocation());if(distance>=9&&(state.search==10||!state.mob.getPathfinder().hasPath()))state.mob.getPathfinder().moveTo(other.mob,1);state.mob.lookAt(other.mob,30,30);state.time++;if(state.time>=60&&distance<9){breed(state,other);return;}}
        state.love--;if(state.love%10==0)hearts(state.mob,1);state.save();if(state.love==0){state.task.cancel();state.task=null;state.partner=null;}
    }
    private void endLove(State state){state.love=0;state.time=0;state.partner=null;state.ready=(long)state.mob.getTicksLived()+6000;state.save();if(state.task!=null){state.task.cancel();state.task=null;}}
    private void breed(State mother,State father){
        var at=mother.mob.getLocation();endLove(mother);endLove(father);int[] xp={0};
        var child=at.getWorld().spawn(at,Endermite.class,CreatureSpawnEvent.SpawnReason.BREEDING,baby->{baby.setRemoveWhenFarAway(true);var event=new EntityBreedEvent(baby,mother.mob,father.mob,null,mother.food.clone(),0);event.callEvent();xp[0]=Math.max(0,event.getExperience());if(event.isCancelled()||!Bukkit.isOwnedByCurrentRegion(mother.mob)||!Bukkit.isOwnedByCurrentRegion(father.mob)||!mother.mob.isValid()||!father.mob.isValid())baby.remove();});
        if(child.isValid()&&xp[0]>0)at.getWorld().spawn(at,ExperienceOrb.class,orb->orb.setExperience(xp[0]));
    }
    private void hearts(Endermite mob,int amount){mob.getWorld().spawnParticle(Particle.HEART,mob.getLocation().add(0,.5,0),amount,.4,.3,.4,.02);}
    private void removeGoals(State state){if(state.mob.isValid()&&Bukkit.isOwnedByCurrentRegion(state.mob)&&BukkitAdaptor.adapt(state.mob).minecraftEntity()==state.raw){goals.remove(state.mob,state.temptation);Bukkit.getMobGoals().removeGoal(state.mob,state);}}
    @Override public void close(){closed=true;var host=Bukkit.getPluginManager().getPlugin("CraftEngine");for(var state:states.values()){if(state.task!=null)state.task.cancel();if(Bukkit.isStopping())continue;if(Bukkit.isOwnedByCurrentRegion(state.mob))removeGoals(state);else if(host!=null&&host.isEnabled())state.mob.getScheduler().run(host,task->removeGoals(state),null);}states.clear();}
}
