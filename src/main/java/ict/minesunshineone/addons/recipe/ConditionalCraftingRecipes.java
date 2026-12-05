package ict.minesunshineone.addons.recipe;

import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.item.recipe.BukkitRecipeManager;
import net.momirealms.craftengine.core.item.recipe.*;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.*;
import net.momirealms.craftengine.core.plugin.config.lifecycle.*;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.CraftServerProxy;
import net.momirealms.craftengine.proxy.minecraft.server.players.PlayerListProxy;
import org.bukkit.Bukkit;
import org.bukkit.event.*;
import java.lang.invoke.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** Reload-time provider resolution; ordinary CE recipes own all hot-path matching and consumption. */
public class ConditionalCraftingRecipes extends IdSectionConfigParser implements Listener,AutoCloseable {
    private final Key type;
    private record Owned(CustomCraftingTableRecipe recipe,Object holder){}
    private final LoadingStage stage;
    private final MethodHandle register,byId,byType,byResult,byIngredient,unlocks,nativeRecipes,finalizeRecipes;
    private final RecipeRegistry registry=BukkitRecipeManager.createRecipeRegistry();
    private final List<CustomCraftingTableRecipe> pending=new ArrayList<>();
    private volatile List<CustomCraftingTableRecipe> candidates=List.of();
    private final Map<Key,Owned> owned=new LinkedHashMap<>();
    public ConditionalCraftingRecipes(Key type,String stageName){
        this.type=type;this.stage=new LoadingStage(stageName);
        try{var lookup=MethodHandles.privateLookupIn(AbstractRecipeManager.class,MethodHandles.lookup());
            register=lookup.findVirtual(AbstractRecipeManager.class,"registerRecipeInternal",MethodType.methodType(void.class,Recipe.class,boolean.class,boolean.class)).asType(MethodType.methodType(void.class,RecipeManager.class,Recipe.class,boolean.class,boolean.class));
            byId=lookup.findGetter(AbstractRecipeManager.class,"byId",Map.class).asType(MethodType.methodType(Map.class,RecipeManager.class));
            byType=lookup.findGetter(AbstractRecipeManager.class,"byType",Map.class).asType(MethodType.methodType(Map.class,RecipeManager.class));
            byResult=lookup.findGetter(AbstractRecipeManager.class,"byResult",Map.class).asType(MethodType.methodType(Map.class,RecipeManager.class));
            byIngredient=lookup.findGetter(AbstractRecipeManager.class,"byIngredient",Map.class).asType(MethodType.methodType(Map.class,RecipeManager.class));
            unlocks=lookup.findGetter(AbstractRecipeManager.class,"ingredientUnlockable",Map.class).asType(MethodType.methodType(Map.class,RecipeManager.class));
            nativeRecipes=lookup.findGetter(AbstractRecipeManager.class,"nativeRecipes",List.class).asType(MethodType.methodType(List.class,RecipeManager.class));
            finalizeRecipes=MethodHandles.publicLookup().findVirtual(Class.forName("net.minecraft.world.item.crafting.RecipeManager"),"finalizeRecipeLoading",MethodType.methodType(void.class)).asType(MethodType.methodType(void.class,Object.class));
        }catch(ReflectiveOperationException error){throw new IllegalStateException("CE conditional recipe registration API changed",error);}
    }
    @Override public Key type(){return type;}
    @Override public String[] sectionId(){return new String[]{type.asString()};}
    @Override public LoadingStage loadingStage(){return stage;}
    @Override public List<LoadingStage> dependencies(){return List.of(LoadingStages.ITEM);}
    @Override public int count(){return pending.size();}
    @Override public boolean silentIfNotExists(){return false;}
    @Override public void preProcess(){pending.clear();clearIdToPath();}
    @Override protected void parseSection(Pack pack,Path path,Key id,ConfigSection section){
        if(!id.namespace().equals(type.namespace()))throw new IllegalArgumentException("Conditional crafting must use the addon namespace");
        var required=section.getList("required-tags",value->value.getAsIdentifier());
        var requiredItems=section.getList("required-items",value->value.getAsIdentifier());
        if(required.isEmpty()&&requiredItems.isEmpty())throw new IllegalArgumentException("Conditional crafting requires provider tags or items");
        var engine=CraftEngine.instance();if(!Config.enableRecipeSystem()||required.stream().anyMatch(tag->engine.itemManager().itemIdsByTag(tag).isEmpty())||requiredItems.stream().anyMatch(item->engine.itemManager().getBuildableItem(item).isEmpty()))return;
        var config=section.getNonNullSection("recipe").copy();
        switch(config.getNonEmptyString("type")){
            case "shaped"->{
                Map<String,Object> groups=new LinkedHashMap<>();var ingredients=config.getNonNullSection("ingredients");
                for(String symbol:ingredients.keySet()){var choices=resolveIngredient(ingredients.getNonNullValue(symbol,ConfigConstants.ARGUMENT_LIST,value->value));if(choices.isEmpty())return;groups.put(symbol,choices);}
                config.put("ingredients",groups);
            }
            case "shapeless"->{
                List<Object> groups=new ArrayList<>();
                for(var group:config.getList("ingredients",value->value)){var choices=resolveIngredient(group);if(choices.isEmpty())return;groups.add(choices);}
                config.put("ingredients",groups);
            }
            default->throw new IllegalArgumentException("Conditional crafting requires a standard shaped or shapeless recipe");
        }
        Recipe recipe=RecipeSerializers.fromConfig(id,config);
        if(recipe.getClass()!=CustomShapelessRecipe.class&&recipe.getClass()!=CustomShapedRecipe.class)throw new IllegalArgumentException("Unexpected conditional crafting serializer");
        pending.add((CustomCraftingTableRecipe)recipe);
    }
    private List<String> resolveIngredient(ConfigValue group){
        var manager=CraftEngine.instance().itemManager();Set<String> choices=new LinkedHashSet<>();
        group.forEach(value->{
            String option=value.getAsString();
            if(option.startsWith("#")){for(var item:manager.itemIdsByTag(Key.of(option.substring(1))))choices.add(item.key().asString());}
            else if(manager.getBuildableItem(Key.of(option)).isPresent())choices.add(option);
        });
        return List.copyOf(choices);
    }
    @Override public void postProcess(){candidates=List.copyOf(pending);}
    @EventHandler(priority=EventPriority.MONITOR) public void reload(CraftEngineReloadEvent event){apply(candidates);}
    @SuppressWarnings("unchecked") private void removeCore(RecipeManager manager,CustomCraftingTableRecipe recipe)throws Throwable{
        Map<Key,Recipe> ids=(Map<Key,Recipe>)byId.invokeExact(manager);if(ids.get(recipe.id())!=recipe)return;ids.remove(recipe.id());
        remove(manager.recipesByType(recipe.type()),recipe);remove(manager.recipeByResult(recipe.result().item().id()),recipe);
        var keys=new HashSet<Key>();for(var ingredient:recipe.ingredientsInUse())for(var id:ingredient.items())keys.add(id.key());
        for(Key key:keys){remove(manager.recipeByIngredient(key),recipe);var unlocks=((AbstractRecipeManager)manager).ingredientUnlockablesByChangedItem(key);if(!unlocks.isEmpty())unlocks.removeIf(value->value.id().equals(recipe.id()));}
        remove((List<Recipe>)nativeRecipes.invokeExact(manager),recipe);
    }
    private static void remove(List<Recipe> values,Recipe recipe){if(!values.isEmpty())values.removeIf(value->value==recipe);}
    @SuppressWarnings("unchecked") private void isolate(MethodHandle getter,RecipeManager manager,Object key)throws Throwable{
        Map<Object,List<Object>> values=(Map<Object,List<Object>>)getter.invokeExact(manager);var list=values.get(key);
        if(!(list instanceof CopyOnWriteArrayList))values.put(key,new CopyOnWriteArrayList<>(list==null?List.of():list));
    }
    private void isolate(RecipeManager manager,CustomCraftingTableRecipe recipe)throws Throwable{
        // Readers on other Folia regions may still hold the old lists while a reload publishes replacements.
        isolate(byType,manager,recipe.type());isolate(byResult,manager,recipe.result().item().id());
        for(var ingredient:recipe.ingredientsInUse())for(var key:ingredient.items()){isolate(byIngredient,manager,key.key());isolate(unlocks,manager,key.key());}
    }
    private void apply(List<CustomCraftingTableRecipe> recipes){
        if(recipes.isEmpty()&&owned.isEmpty())return;
        var built=new LinkedHashMap<CustomCraftingTableRecipe,Object>();
        for(var recipe:recipes){var generator=BukkitRecipeManager.RECIPE_GENERATOR.get(recipe.serializerType());if(generator==null)throw new IllegalStateException("Missing CE native recipe generator");built.put(recipe,generator.apply(recipe));}
        var manager=CraftEngine.instance().recipeManager();registry.prepareRegistration();
        try{
            for(var entry:owned.values()){
                isolate(manager,entry.recipe);
                removeCore(manager,entry.recipe);
                if(registry.get(entry.recipe.id())==entry.holder)registry.unregister(entry.recipe.id());
            }
            owned.clear();
            for(var entry:built.entrySet()){
                CustomCraftingTableRecipe recipe=entry.getKey();
                if(manager.recipeById(recipe.id()).isPresent()||registry.get(recipe.id())!=null)throw new IllegalArgumentException("Conditional recipe already registered by another owner: "+recipe.id());
                isolate(manager,recipe);
                // CE offers no public index registration/removal API; cached access is confined to reloads.
                register.invokeExact(manager,(Recipe)recipe,Config.unlockOnIngredientObtained(),false);
                try{registry.register(recipe.id(),entry.getValue());owned.put(recipe.id(),new Owned(recipe,registry.get(recipe.id())));}
                catch(Throwable error){removeCore(manager,recipe);throw error;}
            }
        }catch(Throwable error){throw new IllegalStateException("Cannot update conditional CE crafting recipes",error);}
        finally{
            registry.finalizeRegistration();
            try{finalizeRecipes.invokeExact(BukkitRecipeManager.minecraftRecipeManager());}catch(Throwable error){throw new IllegalStateException("Cannot refresh conditional native recipes",error);}
            PlayerListProxy.INSTANCE.reloadRecipeData(CraftServerProxy.INSTANCE.getPlayerList(Bukkit.getServer()));
        }
    }
    @Override public void close(){candidates=List.of();if(Bukkit.isStopping())owned.clear();else apply(List.of());}
}
