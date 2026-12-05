package ict.minesunshineone.end.block;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import org.bukkit.*;
import org.bukkit.entity.Player;
import java.lang.invoke.*;
import java.util.List;

/** Native unspawned item and BlockDropItemEvent keep cancellation/replacement behavior. */
public final class ArchaeologyDrops {
    private static final MethodHandle CONSTRUCTOR,DROP,ZERO,HANDLE;
    private static final Object ZERO_VECTOR;
    static {
        try {
            Class<?> level=Class.forName("net.minecraft.world.level.Level"),stack=Class.forName("net.minecraft.world.item.ItemStack"),
                entity=Class.forName("net.minecraft.world.entity.item.ItemEntity"),serverPlayer=Class.forName("net.minecraft.server.level.ServerPlayer"),vec=Class.forName("net.minecraft.world.phys.Vec3");
            var lookup=MethodHandles.publicLookup();
            CONSTRUCTOR=lookup.findConstructor(entity,MethodType.methodType(void.class,level,double.class,double.class,double.class,stack)).asType(MethodType.methodType(Object.class,Object.class,double.class,double.class,double.class,Object.class));
            ZERO=lookup.findVirtual(entity,"setDeltaMovement",MethodType.methodType(void.class,vec)).asType(MethodType.methodType(void.class,Object.class,Object.class));ZERO_VECTOR=vec.getField("ZERO").get(null);
            DROP=lookup.findStatic(Class.forName("org.bukkit.craftbukkit.event.CraftEventFactory"),"handleBlockDropItemEvent",MethodType.methodType(void.class,org.bukkit.block.Block.class,org.bukkit.block.BlockState.class,serverPlayer,List.class)).asType(MethodType.methodType(void.class,org.bukkit.block.Block.class,org.bukkit.block.BlockState.class,Object.class,List.class));
            HANDLE=lookup.findVirtual(Class.forName("org.bukkit.craftbukkit.entity.CraftEntity"),"getHandle",MethodType.methodType(Class.forName("net.minecraft.world.entity.Entity"))).asType(MethodType.methodType(Object.class,Object.class));
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Native archaeology drop API changed",error);}
    }
    static void verify(){}
    public static void drop(Location at,org.bukkit.block.BlockState previous,Player actor,Direction face,Item loot){
        try {
            var point=at.clone().add(face.stepX()+.5,face.stepY()+.625,face.stepZ()+.5);Object entity=CONSTRUCTOR.invokeExact(BukkitAdaptor.adapt(at.getWorld()).minecraftWorld(),point.getX(),point.getY(),point.getZ(),loot.minecraftItem());ZERO.invokeExact(entity,ZERO_VECTOR);
            Object nativePlayer=HANDLE.invokeExact((Object)actor);
            DROP.invokeExact(at.getBlock(),previous,nativePlayer,(List<?>)List.of(entity));
        }catch(Throwable error){throw new IllegalStateException("Cannot drop archaeology contents",error);}
    }
}
