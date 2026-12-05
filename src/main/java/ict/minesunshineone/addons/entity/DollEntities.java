package ict.minesunshineone.addons.entity;

import ict.minesunshineone.addons.block.entity.render.ItemDisplaySlots;
import ict.minesunshineone.addons.util.SourceItems;
import io.papermc.paper.event.player.*;
import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** One native Interaction per doll; CE packet displays carry its body/held item, without extra world entities. */
public final class DollEntities implements Listener,AutoCloseable {
    private static final int MAX_ITEM_BYTES=1_048_576;
    private final JavaPlugin plugin;private final String namespace;private final NamespacedKey modelKey,heldKey;
    private final Map<String,String> forms;private final Map<UUID,State> states=new ConcurrentHashMap<>();private final Map<UUID,Use> uses=new ConcurrentHashMap<>();
    private volatile Map<String,Item> bodies=Map.of();private volatile boolean closed;private final DollEntityHooks hooks;
    private final Consumer<Object> tickCallback=this::tick;private final Predicate<Object> ownsCallback=this::owns;
    private final Consumer<Object> poseCallback=raw->{var state=state(raw);if(state!=null&&ready(state))state.snapshot();};
    private final Function<Object,Object> attachmentCallback=raw->{var state=state(raw);if(state==null||!ready(state))return null;return net.momirealms.craftengine.proxy.minecraft.world.phys.Vec3Proxy.INSTANCE.newInstance(0,state.entity.getVehicle() instanceof Phantom?.625:.8125,0);};
    private final BiFunction<Object,Object[],Boolean> hurtCallback=this::hurt;private final Function<Object,Object> pickCallback=this::pick;
    private static final class Use {
        final Player actor;final EquipmentSlot slot;final ItemStack before;
        Use(Player actor,EquipmentSlot slot,ItemStack before){this.actor=actor;this.slot=slot;this.before=before;}
    }
    private record Pose(double x,double y,double z,float yaw,float pitch,float squash,Item body,Item held){}
    private final class State {
        final Interaction entity;final World world;final Object raw;final String model;final ItemDisplaySlots display;BlockPos anchor;volatile Pose pose;Pose rendered;
        final Map<UUID,Player> observers=new ConcurrentHashMap<>();
        ItemStack held;Item heldDisplay;long bounceUntil,takeUntil;int knocks,lastKnock,removedAge;boolean throwing,breaking;volatile boolean removed,migrating;boolean broken;
        State(Interaction entity,String model){this.entity=entity;world=entity.getWorld();this.raw=DollNative.raw(entity);this.model=model;var data=entity.getPersistentDataContainer();if(data.has(heldKey)&&!data.has(heldKey,PersistentDataType.BYTE_ARRAY))throw new IllegalArgumentException("Invalid saved held item type");held=decodeHeld(data.get(heldKey,PersistentDataType.BYTE_ARRAY));heldDisplay=held==null?null:ItemStackUtils.wrap(held);var at=entity.getLocation();anchor=new BlockPos(at.getBlockX(),at.getBlockY(),at.getBlockZ());display=new ItemDisplaySlots(plugin,anchor,2,2f);DollNative.prepare(raw);if(!entity.isValid())dimensions();snapshot();}
        void dimensions(){entity.setInteractionWidth(.75f);entity.setInteractionHeight(.75f);entity.setResponsive(true);}
        void save(){var data=entity.getPersistentDataContainer();data.set(modelKey,PersistentDataType.STRING,model);if(held==null)data.remove(heldKey);else data.set(heldKey,PersistentDataType.BYTE_ARRAY,held.serializeAsBytes());}
        void snapshot(){var at=entity.getLocation();float yaw=at.getYaw(),pitch=at.getPitch();var vehicle=entity.getVehicle();if(vehicle!=null&&Bukkit.isOwnedByCurrentRegion(vehicle)){yaw=vehicle.getLocation().getYaw();if(vehicle instanceof Phantom)pitch=-vehicle.getLocation().getPitch();}
            long remaining=bounceUntil-System.nanoTime();float squash=0;if(remaining>0){double progress=1-Math.min(remaining/500_000_000d,1);squash=(float)(Math.max(0,-Math.sin(progress*6*Math.PI))*.6*Math.exp(-.6*progress*8));}
            var next=new Pose(at.getX(),at.getY(),at.getZ(),yaw,pitch,squash,bodies.get(model),heldDisplay);if(!next.equals(pose))pose=next;if(display.hasViewers())render();
        }
        synchronized void render(){Pose frame=pose;if(removed||frame==null||frame.equals(rendered))return;
            if(Math.abs(frame.x-anchor.x())>32||Math.abs(frame.y-anchor.y())>32||Math.abs(frame.z-anchor.z())>32){anchor=new BlockPos((int)Math.floor(frame.x),(int)Math.floor(frame.y),(int)Math.floor(frame.z));display.relocate(anchor);}
            var rootRotation=new Quaternionf().rotateY((float)Math.toRadians(-frame.yaw)).rotateX((float)Math.toRadians(frame.pitch));var scale=new Vector3f(1+frame.squash,1-frame.squash,1+frame.squash);var position=new Vector3f((float)(frame.x-anchor.x()-.5),(float)(frame.y-anchor.y()-.5),(float)(frame.z-anchor.z()-.5));var draws=new ArrayList<ItemDisplaySlots.Draw>(2);
            if(frame.body!=null){var offset=rootRotation.transform(new Vector3f(0,scale.y*.5f,0)).add(position);draws.add(new ItemDisplaySlots.Draw(new ItemDisplaySlots.Appearance(frame.body,scale,new Quaternionf(rootRotation).rotateY((float)Math.PI),(byte)0,-1),offset));}
            else draws.add(null);
            if(frame.held!=null){var offset=rootRotation.transform(new Vector3f(-.5f*scale.x,0,-.5f*scale.z)).add(position);draws.add(new ItemDisplaySlots.Draw(new ItemDisplaySlots.Appearance(frame.held,scale,rootRotation,(byte)7,-1),offset));}
            display.publish(draws);rendered=frame;
        }
        void detach(){removed=true;observers.clear();display.deactivate();}
    }
    public DollEntities(JavaPlugin plugin,String namespace,List<String> models){
        this.plugin=plugin;this.namespace=namespace;modelKey=new NamespacedKey(namespace,"entity_doll_model");heldKey=new NamespacedKey(namespace,"entity_doll_held");var map=new LinkedHashMap<String,String>();for(String model:models)map.put(namespace+":entity_"+model.split(":")[1],model);forms=Map.copyOf(map);
        hooks=new DollEntityHooks(plugin.getName());Bukkit.getPluginManager().registerEvents(this,plugin);reloadBodies();
        for(World world:Bukkit.getWorlds())for(Chunk chunk:world.getLoadedChunks()){int x=chunk.getX(),z=chunk.getZ();Bukkit.getRegionScheduler().execute(plugin,world,x,z,()->{if(!world.isChunkLoaded(x,z))return;for(Entity entity:world.getChunkAt(x,z).getEntities())if(entity instanceof Interaction interaction&&Bukkit.isOwnedByCurrentRegion(entity))attach(interaction);});}
    }
    public Object callback(String name){if(closed||states.isEmpty())return null;return switch(name){case "ictDollTick"->tickCallback;case "ictDollOwns"->ownsCallback;case "ictDollPose"->poseCallback;case "ictDollAttachment"->attachmentCallback;case "ictDollHurt"->hurtCallback;case "ictDollPick"->pickCallback;default->null;};}
    private State state(Object raw){var id=EntityProxy.INSTANCE.getUUID(raw);var state=id==null?null:states.get(id);return state!=null&&state.raw==raw&&!state.removed?state:null;}
    private boolean owns(Object raw){return state(raw)!=null;}
    private Boolean hurt(Object raw,Object[] source){var state=state(raw);if(state==null||!ready(state))return null;if(DollNative.invulnerable(raw,source[0]))return false;var event=DollNative.damage(raw,source[0],((Number)source[1]).doubleValue());if(event.isCancelled())return false;return state.broken;}
    private Object pick(Object raw){var state=state(raw);if(state==null||!ready(state))return null;var item=form(state,true);return item==null?null:ItemStackUtils.wrap(item).minecraftItem();}
    @EventHandler public void reload(net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent event){reloadBodies();}
    private void reloadBodies(){var next=new HashMap<String,Item>();for(String model:forms.values()){var item=Item.byId(Key.of("show:"+namespace+"/doll/"+model.split(":")[1]));if(item!=null&&!item.isEmpty())next.put(model,item.copyWithCount(1));}bodies=Map.copyOf(next);}
    @EventHandler public void added(com.destroystokyo.paper.event.entity.EntityAddToWorldEvent event){if(event.getEntity() instanceof Interaction entity&&Bukkit.isOwnedByCurrentRegion(entity))attach(entity);}
    @EventHandler public void loaded(EntitiesLoadEvent event){for(Entity entity:event.getEntities())if(entity instanceof Interaction interaction&&Bukkit.isOwnedByCurrentRegion(entity))attach(interaction);}
    private State attach(Interaction entity){if(closed)return null;var old=states.get(entity.getUniqueId());if(old!=null&&!old.removed&&old.raw==DollNative.raw(entity))return old;String model=entity.getPersistentDataContainer().get(modelKey,PersistentDataType.STRING);if(model==null||!forms.containsValue(model)){if(old!=null&&old.migrating)states.remove(entity.getUniqueId(),old);return null;}
        try{var state=new State(entity,model);
            // Native same-world copies replace the handle, but the source doll would retain these transient fields.
            if(old!=null&&old.migrating&&old.world==state.world){state.bounceUntil=old.bounceUntil;state.takeUntil=old.takeUntil;state.knocks=old.knocks;state.lastKnock=entity.getTicksLived()-(old.removedAge-old.lastKnock);state.throwing=old.throwing;state.snapshot();}
            var previous=states.put(entity.getUniqueId(),state);if(previous!=null)previous.detach();
            // Dimension setters also reapply position; wait until Moonrise finishes its section status update.
            if(entity.isValid())entity.getScheduler().run(plugin,task->{if(closed||!ready(state))return;state.dimensions();var at=entity.getLocation();EntityProxy.INSTANCE.setPos(state.raw,at.getX(),at.getY()+16,at.getZ());EntityProxy.INSTANCE.setPos(state.raw,at.getX(),at.getY(),at.getZ());state.snapshot();for(Player player:entity.getTrackedBy()){state.observers.put(player.getUniqueId(),player);show(state,player,true);}},null);
            return state;}catch(RuntimeException error){if(old!=null&&old.migrating)states.remove(entity.getUniqueId(),old);plugin.getLogger().log(java.util.logging.Level.SEVERE,"Cannot restore entity doll "+entity.getUniqueId()+"; stored data retained",error);return null;}}
    @EventHandler public void removed(com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent event){if(!(event.getEntity() instanceof Interaction entity))return;var state=states.get(entity.getUniqueId());if(state==null||state.raw!=DollNative.raw(entity))return;if(entity.getRemovalReason()==io.papermc.paper.entity.RemovalReason.CHANGED_DIMENSION){state.removedAge=entity.getTicksLived();state.migrating=true;}else states.remove(entity.getUniqueId(),state);state.detach();}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void track(PlayerTrackEntityEvent event){var state=states.get(event.getEntity().getUniqueId());if(state==null||state.entity!=event.getEntity()||state.removed)return;Player online=Bukkit.getPlayer(event.getPlayer().getUniqueId());if(online!=null&&online!=event.getPlayer())return;var player=BukkitAdaptor.adapt(event.getPlayer());if(player!=null&&player.platformPlayer()!=event.getPlayer())return;state.observers.put(event.getPlayer().getUniqueId(),event.getPlayer());show(state,event.getPlayer(),true);}
    private void show(State state,Player viewer,boolean retry){if(closed||state.removed||state.observers.get(viewer.getUniqueId())!=viewer)return;var player=BukkitAdaptor.adapt(viewer);if(player!=null){if(player.platformPlayer()!=viewer){removeObserver(state,viewer);return;}state.render();state.display.show(player);}else if(retry)viewer.getScheduler().runDelayed(plugin,task->show(state,viewer,false),null,1);}
    private boolean removeObserver(State state,Player viewer){boolean[] removed={false};state.observers.computeIfPresent(viewer.getUniqueId(),(id,current)->{if(current!=viewer)return current;removed[0]=true;return null;});return removed[0];}
    @EventHandler public void untrack(PlayerUntrackEntityEvent event){var state=states.get(event.getEntity().getUniqueId());if(state!=null&&state.entity==event.getEntity()&&removeObserver(state,event.getPlayer())){var player=BukkitAdaptor.adapt(event.getPlayer());if(player!=null&&player.platformPlayer()==event.getPlayer())state.display.hide(player);}}
    private static ItemStack decodeHeld(byte[] bytes){if(bytes==null)return null;if(bytes.length==0||bytes.length>MAX_ITEM_BYTES)throw new IllegalArgumentException("Invalid held item payload size");var stack=ItemStack.deserializeBytes(bytes);if(stack.isEmpty()||stack.getAmount()<1||stack.getAmount()>stack.getMaxStackSize())throw new IllegalArgumentException("Invalid held item stack");return stack;}
    private ItemStack payload(ItemStack item){var data=item.getItemMeta().getPersistentDataContainer();if(data.has(heldKey)&&!data.has(heldKey,PersistentDataType.BYTE_ARRAY))throw new IllegalArgumentException("Invalid held item payload type");return decodeHeld(data.get(heldKey,PersistentDataType.BYTE_ARRAY));}
    private ItemStack form(State state,boolean withHeld){String id=namespace+":entity_"+state.model.split(":")[1];ItemStack result=SourceItems.create(id,1);if(result==null)return null;if(withHeld&&state.held!=null){var meta=result.getItemMeta();byte[] bytes=state.held.serializeAsBytes();if(bytes.length>MAX_ITEM_BYTES)throw new IllegalArgumentException("Held item payload too large");meta.getPersistentDataContainer().set(heldKey,PersistentDataType.BYTE_ARRAY,bytes);result.setItemMeta(meta);}return result;}
    private static boolean known(Location at){return at.getWorld().isChunkLoaded(at.getBlockX()>>4,at.getBlockZ()>>4)&&Bukkit.isOwnedByCurrentRegion(at);}
    private static boolean knownBox(Location at){for(int x=(int)Math.floor((at.getX()-.575)/16);x<=Math.floor((at.getX()+.575)/16);x++)for(int z=(int)Math.floor((at.getZ()-.575)/16);z<=Math.floor((at.getZ()+.575)/16);z++)if(!at.getWorld().isChunkLoaded(x,z)||!Bukkit.isOwnedByCurrentRegion(at.getWorld(),x,z))return false;return known(at);}
    private static boolean ready(State state){return !state.removed&&Bukkit.isOwnedByCurrentRegion(state.entity)&&state.entity.isValid()&&!state.entity.isDead();}
    private static boolean actor(Player player,EquipmentSlot slot,ItemStack held,Location at){return Bukkit.isOwnedByCurrentRegion(player)&&!player.isDead()&&player.getGameMode()!=GameMode.SPECTATOR&&player.getWorld()==at.getWorld()&&player.getLocation().distanceSquared(at)<64&&held.equals(player.getInventory().getItem(slot));}
    public boolean begin(Player player,EquipmentSlot slot,ItemStack before){if(closed||!forms.containsKey(SourceItems.id(before))||!Bukkit.isOwnedByCurrentRegion(player)||player.getGameMode()==GameMode.SPECTATOR)return false;try{payload(before);}catch(IllegalArgumentException invalid){return false;}uses.put(player.getUniqueId(),new Use(player,slot,before.clone()));return true;}
    private Use takeUse(Player player){var use=uses.get(player.getUniqueId());return use!=null&&use.actor==player&&uses.remove(player.getUniqueId(),use)?use:null;}
    @EventHandler public void quit(PlayerQuitEvent event){takeUse(event.getPlayer());for(State state:states.values())removeObserver(state,event.getPlayer());}
    @EventHandler public void stop(PlayerStopUsingItemEvent event){var use=takeUse(event.getPlayer());if(use==null||closed||event.getTicksHeldFor()<5||!use.before.equals(event.getItem()))return;var player=event.getPlayer();var at=player.getEyeLocation().subtract(0,.1,0);if(!actor(player,use.slot,use.before,at)||!knownBox(at))return;
        var spawned=spawn(player,use.slot,use.before,at,null,null,null,false);if(spawned!=null){var state=states.get(spawned.getUniqueId());state.throwing=true;DollNative.velocity(state.raw,player.getLocation().getDirection().multiply(throwPower(event.getTicksHeldFor())));if(player.getGameMode()!=GameMode.CREATIVE)spend(player,use.slot,use.before);player.getWorld().playSound(player.getLocation(),Sound.ENTITY_SNOWBALL_THROW,SoundCategory.PLAYERS,.5f,.4f/(ThreadLocalRandom.current().nextFloat()*.4f+.8f));}}
    public static double throwPower(int ticks){return Math.max(.1,Math.min((ticks-5)*.1,3));}
    private static void spend(Player player,EquipmentSlot slot,ItemStack before){var next=before.clone();next.setAmount(next.getAmount()-1);player.getInventory().setItem(slot,next);}
    public boolean place(Player player,EquipmentSlot slot,ItemStack before,Location at,Block clicked,BlockFace face){if(closed||!actor(player,slot,before,at)||!knownBox(at)||clicked.getWorld()!=at.getWorld()||!known(clicked.getLocation())||clicked.getY()<at.getWorld().getMinHeight()||clicked.getY()>=at.getWorld().getMaxHeight()||!DollNative.mayPlace(player,clicked,face,before))return false;var entity=spawn(player,slot,before,at,clicked,face,null,true);if(entity==null)return false;spend(player,slot,before);at.getWorld().playSound(at,Sound.BLOCK_WOOL_PLACE,SoundCategory.BLOCKS,1,1);return true;}
    private Interaction spawn(Player player,EquipmentSlot slot,ItemStack before,Location at,Block clicked,BlockFace face,Entity mount,boolean collision){String model=forms.get(SourceItems.id(before));if(model==null||!actor(player,slot,before,at)||!knownBox(at))return null;ItemStack held;try{held=payload(before);}catch(IllegalArgumentException invalid){return null;}
        if(!BukkitCraftEngine.instance().antiGriefProvider().test(player,Flag.PLACE,at)||!actor(player,slot,before,at))return null;
        var entity=at.getWorld().spawn(at,Interaction.class,CreatureSpawnEvent.SpawnReason.CUSTOM,candidate->{
            candidate.setPersistent(true);candidate.setRotation(player.getLocation().getYaw()-180,0);candidate.setGravity(true);var data=candidate.getPersistentDataContainer();data.set(modelKey,PersistentDataType.STRING,model);if(held!=null)data.set(heldKey,PersistentDataType.BYTE_ARRAY,held.serializeAsBytes());var state=attach(candidate);
            if(state==null){candidate.remove();return;}
            if(clicked!=null){var event=new EntityPlaceEvent(candidate,player,clicked,face,slot);event.callEvent();if(event.isCancelled()){candidate.remove();return;}}
            if(!actor(player,slot,before,at)||!knownBox(at)||collision&&!DollNative.free(candidate,state.raw)||mount!=null&&(!Bukkit.isOwnedByCurrentRegion(mount)||!mount.isValid()||!mount.addPassenger(candidate))){candidate.remove();}
        });
        if(!entity.isValid()||!actor(player,slot,before,at)||!knownBox(at)){var state=states.remove(entity.getUniqueId());if(state!=null)state.detach();if(entity.isInsideVehicle())entity.leaveVehicle();if(entity.isValid())entity.remove();return null;}return entity;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void at(PlayerInteractAtEntityEvent event){interact(event);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEntityEvent event){if(closed)return;var player=event.getPlayer();var target=event.getRightClicked();if(!Bukkit.isOwnedByCurrentRegion(player)||!Bukkit.isOwnedByCurrentRegion(target))return;var main=player.getInventory().getItemInMainHand();String id=SourceItems.id(main);
        if(forms.containsKey(id)){
            int layers=1;Entity current=target;while(current.getVehicle()!=null&&layers<5){current=current.getVehicle();if(!Bukkit.isOwnedByCurrentRegion(current))return;layers++;}if(layers>=5)return;
            var at=target.getLocation().add(0,1.5,0);if(!actor(player,EquipmentSlot.HAND,main,at)||!BukkitCraftEngine.instance().antiGriefProvider().test(player,Flag.INTERACT,target.getLocation()))return;
            if(spawn(player,EquipmentSlot.HAND,main,at,null,null,target,false)!=null){if(player.getGameMode()!=GameMode.CREATIVE)spend(player,EquipmentSlot.HAND,main);target.getWorld().playSound(target.getLocation(),Sound.BLOCK_WOOL_PLACE,SoundCategory.BLOCKS,1,1);event.setCancelled(true);}return;
        }
        if(id.matches("kaleidoscope_(nether|chinesefood):entity_doll_\\d+"))return;
        var state=states.get(target.getUniqueId());if(state==null||state.entity!=target||!ready(state))return;var slot=event.getHand();var before=player.getInventory().getItem(slot).clone();var at=target.getLocation();if(!actor(player,slot,before,at)||!BukkitCraftEngine.instance().antiGriefProvider().test(player,Flag.INTERACT,at)||!ready(state))return;
        long now=System.nanoTime();if(player.isSneaking()&&state.held==null&&!before.isEmpty()){
            if(now<state.takeUntil)return;var copy=before.clone();copy.setAmount(1);if(copy.serializeAsBytes().length>MAX_ITEM_BYTES)return;state.held=copy;state.heldDisplay=ItemStackUtils.wrap(copy);state.save();spend(player,slot,before);state.takeUntil=now+500_000_000L;state.snapshot();event.setCancelled(true);return;
        }
        if(player.isSneaking()&&state.held!=null&&before.isEmpty()){
            if(now<state.takeUntil)return;player.getInventory().setItem(slot,state.held.clone());state.held=null;state.heldDisplay=null;state.save();state.takeUntil=now+500_000_000L;state.snapshot();event.setCancelled(true);return;
        }
        if(noise(state))event.setCancelled(true);
    }
    private boolean noise(State state){long now=System.nanoTime();if(now<state.bounceUntil)return false;state.bounceUntil=now+500_000_000L;var random=ThreadLocalRandom.current();var at=state.entity.getLocation();at.getWorld().playSound(at,namespace+":block.doll_squeak",SoundCategory.BLOCKS,1,.75f+random.nextFloat()*.5f);at.getWorld().spawnParticle(Particle.NOTE,at.clone().add(random.nextFloat()*.5-.25,1+random.nextFloat()*.2,random.nextFloat()*.5-.25),0,random.nextInt(4)/24f,0,0,1);state.snapshot();return true;}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void damage(EntityDamageEvent event){var state=states.get(event.getEntity().getUniqueId());if(state==null||state.entity!=event.getEntity()||!ready(state)||state.breaking)return;
        if(event instanceof EntityDamageByEntityEvent by&&by.getDamager() instanceof Player player){if(!Bukkit.isOwnedByCurrentRegion(player)||player.getGameMode()==GameMode.SPECTATOR||state.entity.isInvulnerable()&&player.getGameMode()!=GameMode.CREATIVE||!BukkitCraftEngine.instance().antiGriefProvider().test(player,Flag.BREAK,state.entity.getLocation())||!ready(state))return;breakDoll(state,player);}
        else noise(state);
    }
    private void breakDoll(State state,Player player){state.breaking=true;var spawned=new ArrayList<org.bukkit.entity.Item>();try{
        var at=state.entity.getLocation();boolean drops=Boolean.TRUE.equals(at.getWorld().getGameRuleValue(GameRule.DO_ENTITY_DROPS));var outputs=new ArrayList<ItemStack>();if(state.held!=null)outputs.add(state.held.clone());if(drops&&player.getGameMode()!=GameMode.CREATIVE){var item=form(state,false);if(item==null)return;outputs.add(item);}
        for(var output:outputs){var drop=at.getWorld().dropItem(at,output);if(!drop.isValid()||!ready(state)){if(drop.isValid())drop.remove();for(var prior:spawned)prior.remove();return;}spawned.add(drop);}
        state.held=null;state.save();state.broken=true;if(drops)at.getWorld().playSound(at,Sound.BLOCK_WOOL_BREAK,SoundCategory.BLOCKS,1,1);state.entity.remove();
    }catch(RuntimeException error){for(var drop:spawned)if(drop.isValid())drop.remove();throw error;}finally{state.breaking=false;}}
    private void tick(Object raw){var state=state(raw);if(state==null||!ready(state)||!knownBox(state.entity.getLocation()))return;DollNative.base(raw);if(!ready(state))return;
        var entity=state.entity;var before=entity.getVelocity();if(entity.isInsideVehicle()){state.snapshot();return;}
        if(entity.isOnGround()||entity.isInWater()||entity.isInLava())state.throwing=false;
        else if(entity.getPassengers().isEmpty()&&before.lengthSquared()>.25){var at=entity.getLocation();float spin=ThreadLocalRandom.current().nextFloat()*2+3;var uuid=entity.getUniqueId();entity.setRotation((at.getYaw()+(uuid.getLeastSignificantBits()%2==0?spin:-spin))%360,(at.getPitch()+(uuid.getMostSignificantBits()%2==0?spin:-spin))%360);}
        if(state.throwing){var at=entity.getLocation();at.getWorld().spawnParticle(Particle.GLOW,at.clone().add(0,.25,0),3,.1,.1,.1,.2);}
        if(entity.getTicksLived()>2&&before.lengthSquared()>=.0625)knock(state,before);
        var movement=entity.getVelocity();if(entity.isInWater()||entity.isInLava()){movement.setX(movement.getX()*(entity.isInLava()?.9:.95));movement.setZ(movement.getZ()*(entity.isInLava()?.9:.95));if(movement.getY()<.06)movement.setY(movement.getY()+.0005);}else if(entity.hasGravity())movement.setY(movement.getY()-.04);DollNative.velocity(raw,movement);
        if(!entity.isOnGround()||movement.getX()*movement.getX()+movement.getZ()*movement.getZ()>.00001||(entity.getTicksLived()+entity.getEntityId())%4==0){
            var next=entity.getLocation().add(movement);if(!knownBox(next)){DollNative.velocity(raw,before);state.snapshot();return;}DollNative.move(raw);var after=entity.getVelocity();double friction=entity.isOnGround()?DollNative.friction(entity,raw)*.98:.98;after.multiply(new Vector(friction,.98,friction));if(entity.isOnGround()&&after.getY()<0)after.setY(after.getY()*-.5);DollNative.velocity(raw,after);
        }
        DollNative.fluid(raw);if(entity.getVelocity().subtract(before).lengthSquared()>.01)DollNative.impulse(raw);state.snapshot();
    }
    private void knock(State state,Vector velocity){var entity=state.entity;int tick=entity.getTicksLived();if(state.knocks>=5){if(tick-state.lastKnock>20)state.knocks=0;state.lastKnock=tick;return;}
        double size=.75/Math.max(entity.getWidth(),entity.getHeight()),limit=Math.min(size*size,1),strength=Math.min(velocity.length()*.4,1)*limit;var direction=velocity.clone().normalize();var impulse=new Vector(direction.getX()*strength,Math.max(.2,direction.getY()*strength*.5),direction.getZ()*strength);
        for(Entity target:entity.getWorld().getNearbyEntities(entity.getBoundingBox().expand(.2))){if(target==entity||!Bukkit.isOwnedByCurrentRegion(target)||!target.isValid()||target.isDead()||!DollNative.pickable(target))continue;var next=target.getVelocity().add(impulse);if(next.lengthSquared()>limit*limit)next.normalize().multiply(limit);target.setVelocity(next);state.knocks++;var at=target.getLocation().add(0,target.getHeight()*.5,0);at.getWorld().spawnParticle(Particle.CRIT,at,5,.2,.2,.2,.1);}
    }
    @Override public void close(){closed=true;HandlerList.unregisterAll(this);uses.clear();for(var state:states.values())state.detach();states.clear();hooks.close();}
}
