package ict.minesunshineone.addons.entity;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.util.Vector;
import java.lang.invoke.*;
import java.lang.reflect.Method;

/** Bind once; movement and damage use native owner-region entry points without reflective lookup. */
final class DollNative {
    private static final MethodHandle BASE,MOVE,NO_PHYSICS,IMPULSE,GROUND_POS,FLUID,FRICTION,STATE,COLLISION,PICKABLE,DAMAGE,MAY_USE,INVULNERABLE;
    private static final java.util.Map<String,Object> DIRECTIONS;
    private static final Object SELF;
    static {try{
        Class<?> entity=Class.forName("net.minecraft.world.entity.Entity"),vec=Class.forName("net.minecraft.world.phys.Vec3"),mover=Class.forName("net.minecraft.world.entity.MoverType"),pos=Class.forName("net.minecraft.core.BlockPos");
        var lookup=MethodHandles.lookup();BASE=lookup.unreflect(entity.getMethod("baseTick"));MOVE=lookup.unreflect(entity.getMethod("move",mover,vec));SELF=mover.getField("SELF").get(null);
        NO_PHYSICS=lookup.unreflectSetter(entity.getField("noPhysics"));IMPULSE=lookup.unreflectSetter(entity.getField("needsSync"));
        Method ground=entity.getDeclaredMethod("getOnPos",float.class);ground.setAccessible(true);GROUND_POS=lookup.unreflect(ground);
        Method fluid=entity.getDeclaredMethod("updateFluidInteraction");fluid.setAccessible(true);FLUID=lookup.unreflect(fluid);
        FRICTION=lookup.unreflect(Class.forName("net.minecraft.world.level.block.Block").getMethod("getFriction"));STATE=lookup.unreflect(Class.forName("net.minecraft.world.level.Level").getMethod("getBlockStateIfLoaded",pos));
        COLLISION=lookup.unreflect(Class.forName("net.minecraft.world.level.CollisionGetter").getMethod("noCollision",entity));PICKABLE=lookup.unreflect(entity.getMethod("isPickable"));
        DAMAGE=lookup.unreflect(Class.forName("org.bukkit.craftbukkit.event.CraftEventFactory").getMethod("callNonLivingEntityDamageEvent",entity,Class.forName("net.minecraft.world.damagesource.DamageSource"),double.class,boolean.class));
        var direction=Class.forName("net.minecraft.core.Direction");var directions=new java.util.HashMap<String,Object>();for(Object value:direction.getEnumConstants())directions.put(((Enum<?>)value).name(),value);DIRECTIONS=java.util.Map.copyOf(directions);
        MAY_USE=lookup.unreflect(Class.forName("net.minecraft.world.entity.player.Player").getMethod("mayUseItemAt",pos,direction,Class.forName("net.minecraft.world.item.ItemStack")));
        INVULNERABLE=lookup.unreflect(entity.getMethod("isInvulnerableToBase",Class.forName("net.minecraft.world.damagesource.DamageSource")));
    }catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}}
    static Object raw(Entity entity){return CraftEntityProxy.INSTANCE.getEntity(entity);}
    static void prepare(Object raw){try{NO_PHYSICS.invoke(raw,false);}catch(Throwable error){throw failure(error);}}
    static void base(Object raw){try{BASE.invoke(raw);}catch(Throwable error){throw failure(error);}}
    static void move(Object raw){try{MOVE.invoke(raw,SELF,EntityProxy.INSTANCE.getDeltaMovement(raw));}catch(Throwable error){throw failure(error);}}
    static void velocity(Object raw,Vector value){EntityProxy.INSTANCE.setDeltaMovement(raw,value.getX(),value.getY(),value.getZ());}
    static float friction(Entity entity,Object raw){try{Object state=STATE.invoke(BukkitAdaptor.adapt(entity.getWorld()).minecraftWorld(),GROUND_POS.invoke(raw,.999999f));return state==null?.6f:(float)FRICTION.invoke(BlockStateUtils.getBlockOwner(state));}catch(Throwable error){throw failure(error);}}
    static void fluid(Object raw){try{FLUID.invoke(raw);}catch(Throwable error){throw failure(error);}}
    static void impulse(Object raw){try{IMPULSE.invoke(raw,true);}catch(Throwable error){throw failure(error);}}
    static boolean free(Entity entity,Object raw){try{return (boolean)COLLISION.invoke(BukkitAdaptor.adapt(entity.getWorld()).minecraftWorld(),raw);}catch(Throwable error){throw failure(error);}}
    static boolean pickable(Entity entity){try{return (boolean)PICKABLE.invoke(raw(entity));}catch(Throwable error){throw failure(error);}}
    static boolean invulnerable(Object raw,Object source){try{return (boolean)INVULNERABLE.invoke(raw,source);}catch(Throwable error){throw failure(error);}}
    static EntityDamageEvent damage(Object raw,Object source,double amount){try{return (EntityDamageEvent)DAMAGE.invoke(raw,source,amount,false);}catch(Throwable error){throw failure(error);}}
    static boolean mayPlace(org.bukkit.entity.Player player,org.bukkit.block.Block block,org.bukkit.block.BlockFace face,org.bukkit.inventory.ItemStack stack){try{return (boolean)MAY_USE.invoke(raw(player),net.momirealms.craftengine.bukkit.util.LocationUtils.toBlockPos(new net.momirealms.craftengine.core.world.BlockPos(block.getX(),block.getY(),block.getZ())),DIRECTIONS.get(face.name()),net.momirealms.craftengine.bukkit.util.ItemStackUtils.wrap(stack).minecraftItem());}catch(Throwable error){throw failure(error);}}
    private static IllegalStateException failure(Throwable error){return new IllegalStateException("Native entity-doll API failed",error);}
}
