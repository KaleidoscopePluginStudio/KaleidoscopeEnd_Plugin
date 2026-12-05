package ict.minesunshineone.end.entity;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy;
import ict.minesunshineone.addons.util.SourceItems;
import org.bukkit.*;
import org.bukkit.entity.Endermite;
import org.bukkit.inventory.ItemStack;
import java.lang.invoke.*;
import java.util.function.*;

/** Native TemptGoal supplies source movement without a plugin player scan or idle timer. */
final class EndermiteGoals {
    private final MethodHandle selector,create,add,remove;private final Object amethyst;
    EndermiteGoals(){try{
        var mob=Class.forName("net.minecraft.world.entity.Mob");var pathfinder=Class.forName("net.minecraft.world.entity.PathfinderMob");var goal=Class.forName("net.minecraft.world.entity.ai.goal.Goal");var selectors=Class.forName("net.minecraft.world.entity.ai.goal.GoalSelector");var tempt=Class.forName("net.minecraft.world.entity.ai.goal.TemptGoal");var lookup=MethodHandles.lookup();
        selector=MethodHandles.privateLookupIn(mob,lookup).findGetter(mob,"goalSelector",selectors).asType(MethodType.methodType(Object.class,Object.class));
        create=lookup.findConstructor(tempt,MethodType.methodType(void.class,pathfinder,double.class,Predicate.class,boolean.class)).asType(MethodType.methodType(Object.class,Object.class,double.class,Predicate.class,boolean.class));
        add=lookup.findVirtual(selectors,"addGoal",MethodType.methodType(void.class,int.class,goal)).asType(MethodType.methodType(void.class,Object.class,int.class,Object.class));remove=lookup.findVirtual(selectors,"removeGoal",MethodType.methodType(void.class,goal)).asType(MethodType.methodType(void.class,Object.class,Object.class));
        amethyst=ItemStackProxy.INSTANCE.getItem(ItemStackUtils.wrap(new ItemStack(Material.AMETHYST_SHARD)).minecraftItem());
    }catch(ReflectiveOperationException error){throw new IllegalStateException("Native endermite temptation API changed",error);}}
    Object attach(Endermite mob,BooleanSupplier enabled){try{var range=Registry.ATTRIBUTE.get(NamespacedKey.minecraft("tempt_range"));if(range==null)throw new IllegalStateException("Missing native temptation range attribute");if(mob.getAttribute(range)==null){mob.registerAttribute(range);mob.getAttribute(range).setBaseValue(10);}Object raw=BukkitAdaptor.adapt(mob).minecraftEntity();Predicate<Object> food=stack->enabled.getAsBoolean()&&ItemStackProxy.INSTANCE.getItem(stack)==amethyst&&SourceItems.id(ItemStackUtils.asCraftMirror(stack)).equals("minecraft:amethyst_shard");Object goal=create.invokeExact(raw,1.25d,(Predicate<?>)food,false);add.invokeExact((Object)selector.invokeExact(raw),3,goal);return goal;}catch(Throwable error){throw new IllegalStateException("Cannot attach native endermite temptation",error);}}
    void remove(Endermite mob,Object goal){try{Object raw=BukkitAdaptor.adapt(mob).minecraftEntity();remove.invokeExact((Object)selector.invokeExact(raw),goal);}catch(Throwable error){throw new IllegalStateException("Cannot remove native endermite temptation",error);}}
}
