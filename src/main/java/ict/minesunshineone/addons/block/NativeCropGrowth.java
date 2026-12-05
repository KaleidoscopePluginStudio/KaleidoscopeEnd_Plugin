package ict.minesunshineone.addons.block;

import net.momirealms.craftengine.bukkit.block.behavior.CropBlockBehavior;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.property.IntegerProperty;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.event.CraftEventFactoryProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.core.BlockPosProxy;
import net.momirealms.craftengine.proxy.minecraft.core.Vec3iProxy;
import net.momirealms.craftengine.proxy.minecraft.core.registries.BuiltInRegistriesProxy;
import net.momirealms.craftengine.proxy.minecraft.util.RandomSourceProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.BlockProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.StateDefinitionProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.StateHolderProxy;
import org.bukkit.*;
import java.lang.invoke.*;

/** Vanilla soil/crowding growth, restricted to loaded cells on the current Folia region. */
public final class NativeCropGrowth {
    private NativeCropGrowth() { }
    public static int growthBound(float soilBonus, boolean eastWest, boolean northSouth, boolean diagonal) {
        float speed = 1 + soilBonus; if (eastWest && northSouth || diagonal) speed /= 2;
        return (int) (25 / speed) + 1;
    }
    public static void randomTick(BlockDefinition definition, IntegerProperty age, Object[] args) {
        var state = BlockStateUtils.getNullableCustomBlockState(args[0]);
        if (state == null || state.owner().value() != definition || state.get(age) >= age.max || CropBlockBehavior.getRawBrightness(args[1], args[2]) < 9) return;
        int x=Vec3iProxy.INSTANCE.getX(args[2]),y=Vec3iProxy.INSTANCE.getY(args[2]),z=Vec3iProxy.INSTANCE.getZ(args[2]);World world=LevelProxy.INSTANCE.getWorld(args[1]);
        for(int cx=(x-1)>>4;cx<=((x+1)>>4);cx++)for(int cz=(z-1)>>4;cz<=((z+1)>>4);cz++)
            if(!world.isChunkLoaded(cx,cz)||!Bukkit.isOwnedByCurrentRegion(world,cx,cz))return;
        float soilBonus = 0; boolean ew = false, ns = false, diagonal = false;
        Object sample=BlockPosProxy.MutableBlockPosProxy.INSTANCE.newInstance();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            Vec3iProxy.INSTANCE.setX(sample,x+dx);Vec3iProxy.INSTANCE.setY(sample,y-1);Vec3iProxy.INSTANCE.setZ(sample,z+dz);
            Object soil=BlockGetterProxy.INSTANCE.getBlockState(args[1],sample);
            if(BlockStateUtils.getBlockOwner(soil)==Soil.FARMLAND)soilBonus+=(StateHolderProxy.INSTANCE.<Integer>getValue(soil,Soil.MOISTURE)>0?3f:1f)/(dx==0&&dz==0?1:4);
            if (dx == 0 && dz == 0) continue;
            Vec3iProxy.INSTANCE.setY(sample,y);var neighbor=BlockStateUtils.getNullableCustomBlockState(BlockGetterProxy.INSTANCE.getBlockState(args[1],sample));
            if (neighbor == null || neighbor.owner().value() != definition) continue;
            if (dz == 0) ew = true; else if (dx == 0) ns = true; else diagonal = true;
        }
        if (randomDraw(args[3], growthBound(soilBonus,ew,ns,diagonal)) == 0)
            CraftEventFactoryProxy.INSTANCE.handleBlockGrowEvent(args[1],args[2],state.with(age,state.get(age)+1).customBlockState().minecraftState(),UpdateFlags.UPDATE_CLIENTS);
    }
    // CropBlock.randomTick draws from the supplied RandomSource, not an unrelated thread RNG.
    private static int randomDraw(Object source, int bound) {
        try { return (int) RandomTick.NEXT_INT.invokeExact(source, bound); }
        catch (Throwable error) { throw new IllegalStateException("Cannot draw from native crop random source", error); }
    }
    private static final class RandomTick {
        static final MethodHandle NEXT_INT;
        static {
            try { NEXT_INT = MethodHandles.publicLookup().findVirtual(RandomSourceProxy.CLASS,"nextInt",MethodType.methodType(int.class,int.class))
                    .asType(MethodType.methodType(int.class,Object.class,int.class)); }
            catch (ReflectiveOperationException error) { throw new ExceptionInInitializerError(error); }
        }
    }
    private static final class Soil {
        private static final Object FARMLAND=RegistryUtils.getRegistryValue(BuiltInRegistriesProxy.BLOCK,KeyUtils.toIdentifier(Key.of("minecraft:farmland")));
        private static final Object MOISTURE=StateDefinitionProxy.INSTANCE.getProperty(BlockProxy.INSTANCE.getStateDefinition(FARMLAND),"moisture");
    }
    public static boolean canSeeSky(Object level, Object pos) {
        try { return (boolean) Light.CAN_SEE_SKY.invokeExact(level,pos); }
        catch (Throwable error) { throw new IllegalStateException("Cannot read native crop skylight",error); }
    }
    private static final class Light {
        private static final MethodHandle CAN_SEE_SKY;
        static {
            try { CAN_SEE_SKY=MethodHandles.publicLookup().findVirtual(Class.forName("net.minecraft.world.level.LevelReader"),"canSeeSky",
                    MethodType.methodType(boolean.class,Class.forName("net.minecraft.core.BlockPos"))).asType(MethodType.methodType(boolean.class,Object.class,Object.class)); }
            catch(ReflectiveOperationException error){throw new IllegalStateException("Crop skylight API changed",error);}
        }
    }
}
