package ict.minesunshineone.end.item;

import ict.minesunshineone.addons.util.SourceItems;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.*;
import org.bukkit.enchantments.Enchantment;
import java.lang.reflect.*;
import java.util.*;

/** The native menu keeps its seed, offers, item/XP payment and cancellable Bukkit events. */
public final class ConchEnchanting {
    private final Field slots,random;
    private final Method getItem,getList,holderValue,instanceHolder,instanceLevel,compatible,canEnchant,maxLevel,minCost,nextFloat,nextInt;
    private final Constructor<?> instance;
    private final List<Object> extra=new ArrayList<>();
    private final ThreadLocal<Boolean> merging=ThreadLocal.withInitial(()->false);
    public ConchEnchanting(){try{
        var menu=Class.forName("net.minecraft.world.inventory.EnchantmentMenu");var stack=Class.forName("net.minecraft.world.item.ItemStack");var holder=Class.forName("net.minecraft.core.Holder");var enchantment=Class.forName("net.minecraft.world.item.enchantment.Enchantment");var entry=Class.forName("net.minecraft.world.item.enchantment.EnchantmentInstance");var rng=Class.forName("net.minecraft.util.RandomSource");
        slots=menu.getDeclaredField("enchantSlots");slots.setAccessible(true);random=menu.getDeclaredField("random");random.setAccessible(true);
        getItem=Class.forName("net.minecraft.world.Container").getMethod("getItem",int.class);getList=menu.getDeclaredMethod("getEnchantmentList",Class.forName("net.minecraft.core.RegistryAccess"),stack,int.class,int.class);getList.setAccessible(true);
        holderValue=holder.getMethod("value");instanceHolder=entry.getMethod("enchantment");instanceLevel=entry.getMethod("level");instance=entry.getConstructor(holder,int.class);
        compatible=enchantment.getMethod("areCompatible",holder,holder);canEnchant=enchantment.getMethod("canEnchant",stack);maxLevel=enchantment.getMethod("getMaxLevel");minCost=enchantment.getMethod("getMinCost",int.class);nextFloat=rng.getMethod("nextFloat");nextInt=rng.getMethod("nextInt",int.class);
        var convert=Class.forName("org.bukkit.craftbukkit.enchantments.CraftEnchantment").getMethod("bukkitToMinecraftHolder",Enchantment.class);
        for(String id:List.of("void_assault","void_echo","void_shot","void_walker"))extra.add(convert.invoke(null,Objects.requireNonNull(Registry.ENCHANTMENT.get(new NamespacedKey("kaleidoscope_end",id)))));
    }catch(ReflectiveOperationException error){throw new IllegalStateException("Native conch enchantment menu API changed",error);}}
    @SuppressWarnings("unchecked") public Object modify(Object menu,Object[] args){
        if(merging.get())return args[4];
        try{
            if(!SourceItems.id(ItemStackUtils.asCraftMirror(getItem.invoke(slots.get(menu),1))).equals("kaleidoscope_end:void_conch"))return args[4];
            merging.set(true);
            try{
                var result=new ArrayList<>((List<Object>)args[4]);var second=(List<Object>)getList.invoke(menu,args[0],args[1],(Integer)args[2]+1,args[3]);
                for(Object candidate:second){Object holder=instanceHolder.invoke(candidate);boolean merged=false;
                    for(int i=0;i<result.size();i++){Object old=result.get(i);if(!instanceHolder.invoke(old).equals(holder))continue;
                        int newer=(int)instanceLevel.invoke(candidate),previous=(int)instanceLevel.invoke(old);if(newer>previous)result.set(i,candidate);else if(newer==previous)result.set(i,instance.newInstance(holder,newer+1));merged=true;break;
                    }
                    if(!merged&&compatibleWith(result,holder))result.add(candidate);
                }
                Object rng=random.get(menu);
                if((float)nextFloat.invoke(rng)<=.6f){
                    var eligible=new ArrayList<Object>();for(Object holder:extra)if((boolean)canEnchant.invoke(holderValue.invoke(holder),args[1])&&compatibleWith(result,holder))eligible.add(holder);
                    if(!eligible.isEmpty()){
                        Object holder=eligible.get((int)nextInt.invoke(rng,eligible.size())),definition=holderValue.invoke(holder);int maximum=(int)maxLevel.invoke(definition);
                        for(int level=1;level<=maximum;level++)if((int)minCost.invoke(definition,level)>(int)args[3]){maximum=level-1;break;}
                        if(maximum>0){int total=0;for(int level=1;level<=maximum;level++)total+=level+1;int draw=1+(int)nextInt.invoke(rng,total);
                            for(int level=1;level<=maximum;level++){draw-=level+1;if(draw<=0){result.add(instance.newInstance(holder,level));break;}}
                        }
                    }
                }
                return result;
            }finally{merging.remove();}
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot apply source void-conch enchantments",error);}
    }
    private boolean compatibleWith(List<Object> values,Object holder)throws ReflectiveOperationException{for(Object old:values)if(!(boolean)compatible.invoke(null,holder,instanceHolder.invoke(old)))return false;return true;}
}
