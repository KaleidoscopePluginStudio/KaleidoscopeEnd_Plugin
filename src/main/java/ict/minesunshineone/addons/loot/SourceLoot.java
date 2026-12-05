package ict.minesunshineone.addons.loot;

import ict.minesunshineone.addons.util.SourceItems;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.loot.LootContext;
import net.momirealms.craftengine.core.loot.function.*;
import net.momirealms.craftengine.core.plugin.context.*;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.*;
import org.bukkit.entity.LivingEntity;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.lang.invoke.*;

/** Only source predicates/functions missing in CE; CE owns tables, weights, rolls and event dispatch. */
public final class SourceLoot {
    private SourceLoot(){}
    private static final MethodHandle CAN_DROP;
    private static final Set<String> VANILLA_FISH=Set.of("minecraft:cod","minecraft:salmon","minecraft:tropical_fish","minecraft:pufferfish");
    static{
        try{var living=Class.forName("net.minecraft.world.entity.LivingEntity");var level=Class.forName("net.minecraft.server.level.ServerLevel");
            CAN_DROP=MethodHandles.privateLookupIn(living,MethodHandles.lookup()).findVirtual(living,"shouldDropLoot",MethodType.methodType(boolean.class,level)).asType(MethodType.methodType(boolean.class,Object.class,Object.class));
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Native material loot eligibility changed",error);}
    }
    private static boolean canDrop(Context context){
        if(!(context instanceof LootContext loot)||!Boolean.TRUE.equals(((World)loot.world().platformWorld()).getGameRuleValue(GameRule.DO_MOB_LOOT)))return false;
        var target=context.getOptionalParameter(DirectContextParameters.THIS_ENTITY).orElse(null);
        if(target==null||!(target.platformEntity() instanceof LivingEntity living)||!Bukkit.isOwnedByCurrentRegion(living))return false;
        try{return (boolean)CAN_DROP.invokeExact(target.minecraftEntity(),loot.world().minecraftWorld());}
        catch(Throwable error){throw new IllegalStateException("Cannot evaluate native material loot eligibility",error);}
    }
    private static LivingEntity actor(Context context,boolean block){
        var entity=block?context.getOptionalParameter(DirectContextParameters.PLAYER).orElse(null):context.getOptionalParameter(DirectContextParameters.ENTITY).orElse(null);
        if(entity==null)return null;
        var platform=entity.platformEntity();
        return platform instanceof LivingEntity living?living:!block&&platform instanceof org.bukkit.entity.Projectile projectile?ict.minesunshineone.addons.util.RangedActors.foreignOwner(projectile):null;
    }
    private static int looting(Context context,LootEquipment equipment){var value=equipment.read(actor(context,false));return value==null?0:value.looting();}
    private static int fortune(Context context){return context.getOptionalParameter(DirectContextParameters.ITEM_IN_HAND).flatMap(item->item.getEnchantment(Key.of("minecraft:fortune"))).map(value->value.level()).orElse(0);}
    public static void register(String namespace,BooleanSupplier enabled,LootEquipment equipment){
        Key id=Key.of(namespace+":source_loot");
        CommonConditions.register(id,section->{
            String kind=section.getNonEmptyString("kind");
            var ids=Set.copyOf(section.getStringList("items"));String scope=section.getString("scope","entity");
            int min=section.getInt("min_looting");
            if(!Set.of("active","mob_drops","block_drops","equipment","tool","on_fire","caught_fish").contains(kind)||!Set.of("block","entity").contains(scope)||min<0)throw new IllegalArgumentException("Invalid source loot predicate");
            if(kind.equals("equipment")&&ids.isEmpty())throw new IllegalArgumentException("Source equipment predicate requires items");
            return new Condition<Context>(){@Override public boolean test(Context context){
                if(!enabled.getAsBoolean())return false;
                return switch(kind){
                    case "active"->true;
                    case "caught_fish"->{var target=context.getOptionalParameter(DirectContextParameters.THIS_ENTITY).orElse(null);yield target!=null&&target.platformEntity() instanceof org.bukkit.entity.Item caught&&Bukkit.isOwnedByCurrentRegion(caught)&&VANILLA_FISH.contains(SourceItems.id(caught.getItemStack()));}
                    case "mob_drops"->canDrop(context);
                    case "block_drops"->context instanceof LootContext loot&&Boolean.TRUE.equals(((World)loot.world().platformWorld()).getGameRuleValue(GameRule.DO_TILE_DROPS));
                    case "equipment"->{var value=equipment.read(actor(context,scope.equals("block")));yield value!=null&&ids.contains(scope.equals("block")?value.head():value.hand());}
                    case "tool"->{
                        // Vanilla entity loot has no TOOL parameter; preserve source match_tool's absent-context result.
                        if(context.getOptionalParameter(DirectContextParameters.THIS_ENTITY).isPresent())yield false;
                        var item=context.getOptionalParameter(DirectContextParameters.ITEM_IN_HAND);yield item.isPresent()&&(ids.isEmpty()||ids.contains(item.get().id().asString()))&&item.get().getEnchantment(Key.of("minecraft:looting")).map(value->value.level()).orElse(0)>=min;
                    }
                    case "on_fire"->{var target=context.getOptionalParameter(DirectContextParameters.THIS_ENTITY).orElse(null);yield target!=null&&target.platformEntity() instanceof LivingEntity living&&Bukkit.isOwnedByCurrentRegion(living)&&living.getFireTicks()>0;}
                    default->throw new IllegalArgumentException("Unknown source loot predicate "+kind);
                };
            }};
        });
        LootFunctions.register(id,section->{
            String operation=section.getNonEmptyString("operation");
            double min=section.getDouble("min"),max=section.getDouble("max");
            if(!Set.of("looting","fortune","smelt","damage","enchant").contains(operation)||!Double.isFinite(min)||!Double.isFinite(max)||min<0||max<min||max>64||operation.equals("damage")&&max>1)throw new IllegalArgumentException("Invalid source loot operation/range");
            Key result=section.getValue("result")==null?null:section.getNonNullIdentifier("result");
            if(operation.equals("smelt")&&result==null)throw new IllegalArgumentException("Missing source smelting result");
            var conditions=section.getList("conditions",CommonConditions::<LootContext>fromConfig);
            var enchantments=operation.equals("enchant")?Registry.ENCHANTMENT.stream().toList():List.<org.bukkit.enchantments.Enchantment>of();
            var eligible=new ConcurrentHashMap<Key,List<org.bukkit.enchantments.Enchantment>>();
            return new AbstractLootConditionalFunction(conditions){@Override protected Item applyInternal(Item item,LootContext context){
                return switch(operation){
                    case "looting"->{int level=looting(context,equipment);if(level>0)item.count(item.count()+Math.round((float)(min+(max-min)*context.random().nextFloat())*level));yield item;}
                    case "fortune"->{int level=fortune(context);if(level>0)item.count(item.count()+context.random().nextInt((int)max*level+1));yield item;}
                    case "smelt"->{if(result==null)throw new IllegalArgumentException("Missing source smelting result");var cooked=SourceItems.create(result.asString(),item.count());yield cooked==null?item:ItemStackUtils.wrap(cooked);}
                    case "damage"->{int durability=item.maxDamage();if(durability>0)item.damage((int)Math.floor((1-(min+(max-min)*context.random().nextFloat()))*durability));yield item;}
                    case "enchant"->{
                        var stack=ItemStackUtils.getBukkitStack(item);var choices=eligible.computeIfAbsent(item.id(),key->enchantments.stream().filter(value->value.canEnchantItem(stack)).toList());
                        if(choices.isEmpty())yield item;var enchantment=choices.get(context.random().nextInt(choices.size()));int low=enchantment.getStartLevel(),high=enchantment.getMaxLevel();stack.addUnsafeEnchantment(enchantment,low+context.random().nextInt(high-low+1));yield ItemStackUtils.wrap(stack);
                    }
                    default->throw new IllegalArgumentException("Unknown source loot operation "+operation);
                };
            }};
        });
    }
}
