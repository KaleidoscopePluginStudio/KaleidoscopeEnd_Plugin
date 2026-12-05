package ict.minesunshineone.addons.ui;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.plugin.gui.CraftEngineGUIHolder;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.gui.*;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.Bukkit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.plugin.java.JavaPlugin;

/** CE owns inventory interaction; these immutable views never perform a recipe or grant its output. */
public final class RecipeGuide implements AutoCloseable {
    private static final Set<String> MOVE_INTO_GUI=Set.of("SHIFT_LEFT","SHIFT_RIGHT","DOUBLE_CLICK");
    private record View(Player player,Gui gui){}
    private final JavaPlugin owner;private final Map<UUID,View> viewers=new ConcurrentHashMap<>();private volatile boolean closed;
    public record Ingredient(Set<String> choices,int count){
        public Ingredient{choices=Set.copyOf(choices);if(choices.isEmpty()||count<1||count>64)throw new IllegalArgumentException("Invalid guide ingredient");}
    }
    public record Entry(String id,String station,List<Ingredient> inputs,String result,int count,List<String> notes){
        public Entry{inputs=List.copyOf(inputs);notes=List.copyOf(notes);if(inputs.isEmpty()||inputs.size()>9||count<1||count>64)throw new IllegalArgumentException("Invalid guide recipe");}
    }
    public RecipeGuide(JavaPlugin owner){this.owner=owner;}
    private static Item preview(String id,int count){
        Item item=Item.byId(Key.of(id));
        if(item==null||item.isEmpty())return button("minecraft:barrier","物品尚未加载");
        return item.copyWithCount(count);
    }
    private static Item button(String id,String name){Item item=Item.byId(Key.of(id)).copyWithCount(1);item.customNameComponent(Component.text(name,NamedTextColor.WHITE));return item;}
    private static void guard(Click click){if(MOVE_INTO_GUI.contains(click.type()))click.cancel();}
    public void open(Player player,List<Entry> source){
        if(closed||!owner.isEnabled())return;
        if(!Bukkit.isOwnedByCurrentRegion(player))throw new IllegalStateException("Recipe guide requires the player's region");
        var viewer=BukkitAdaptor.adapt(player);if(viewer==null)return;
        var entries=source.stream().sorted(Comparator.comparing(Entry::id)).toList();
        GuiLayout layout=new GuiLayout("#########","#XXXXXXX#","#XXXXXXX#","#XXXXXXX#","#XXXXXXX#","##<###>##");
        layout.addIngredient('#',GuiElement.constant(button("minecraft:gray_stained_glass_pane"," "),(element,click)->click.cancel()));
        layout.addIngredient('X',net.momirealms.craftengine.core.plugin.gui.Ingredient.paged());
        layout.addIngredient('<',GuiElement.paged(element->button("minecraft:arrow","上一页"),false));
        layout.addIngredient('>',GuiElement.paged(element->button("minecraft:arrow","下一页"),true));
        List<ItemWithAction> items=new ArrayList<>();
        for(var entry:entries){
            Item icon=preview(entry.result,entry.count);var lore=new ArrayList<>(icon.loreComponent().orElseGet(List::of));lore.add(Component.text(entry.station,NamedTextColor.GRAY));lore.add(Component.text("点击查看配方",NamedTextColor.GRAY));icon.loreComponent(lore);
            items.add(new ItemWithAction(icon,(element,click)->{click.cancel();detail(player,entry,()->open(player,entries));}));
        }
        Gui gui=PagedGui.builder().layout(layout).addIngredients(items).inventoryClickConsumer(RecipeGuide::guard).build()
                .title(Component.text(entries.isEmpty()?"暂无可浏览的专用配方":"加工配方",NamedTextColor.GOLD)).refresh();
        show(player,gui);
    }
    private void detail(Player player,Entry entry,Runnable back){
        if(closed||!owner.isEnabled())return;
        var viewer=BukkitAdaptor.adapt(player);if(viewer==null)return;
        GuiLayout layout=new GuiLayout("#########","#IIIIIII#","#II######","#H##R####","#B#######");
        layout.addIngredient('#',GuiElement.constant(button("minecraft:gray_stained_glass_pane"," "),(element,click)->click.cancel()));
        var inputs=entry.inputs.stream().map(input->GuiElement.recipeIngredient(input.choices.stream().sorted().map(id->preview(id,input.count)).toList(),(element,click)->click.cancel())).toList();
        layout.addIngredient('I',new net.momirealms.craftengine.core.plugin.gui.Ingredient(){private int index;@Override public GuiElement element(Gui gui){return index<inputs.size()?inputs.get(index++):GuiElement.EMPTY;}});
        Item info=button("minecraft:book",entry.station);info.loreComponent(entry.notes.stream().<Component>map(line->Component.text(line,NamedTextColor.GRAY)).toList());
        layout.addIngredient('H',GuiElement.constant(info,(element,click)->click.cancel()));
        layout.addIngredient('R',GuiElement.constant(preview(entry.result,entry.count),(element,click)->click.cancel()));
        layout.addIngredient('B',GuiElement.constant(button("minecraft:arrow","返回配方列表"),(element,click)->{click.cancel();back.run();}));
        show(player,BasicGuiImpl.builder().layout(layout).inventoryClickConsumer(RecipeGuide::guard).build().title(Component.text(entry.station,NamedTextColor.GOLD)).refresh());
    }
    private boolean showing(View view){return view.player.getOpenInventory().getTopInventory().getHolder() instanceof CraftEngineGUIHolder holder&&holder.gui()==view.gui;}
    private void show(Player player,Gui gui){
        var view=new View(player,gui);View previous;synchronized(viewers){if(closed||!owner.isEnabled())return;previous=viewers.put(player.getUniqueId(),view);}
        gui.open(BukkitAdaptor.adapt(player));
        if(closed||!showing(view)){
            viewers.remove(player.getUniqueId(),view);
            synchronized(viewers){if(!closed&&previous!=null&&showing(previous))viewers.putIfAbsent(player.getUniqueId(),previous);}
            if(closed&&(showing(view)||previous!=null&&showing(previous)))player.closeInventory();
        }
    }
    public void closed(Player player,org.bukkit.inventory.Inventory inventory){var view=viewers.get(player.getUniqueId());if(view!=null&&view.player==player&&inventory.getHolder() instanceof CraftEngineGUIHolder holder&&holder.gui()==view.gui)viewers.remove(player.getUniqueId(),view);}
    public void quit(Player player){var view=viewers.get(player.getUniqueId());if(view!=null&&view.player==player)viewers.remove(player.getUniqueId(),view);}
    @Override public void close(){
        List<View> active;synchronized(viewers){closed=true;active=List.copyOf(viewers.values());viewers.clear();}var scheduler=Bukkit.getPluginManager().getPlugin("CraftEngine");
        for(var view:active){Runnable close=()->{if(showing(view))view.player.closeInventory();};if(Bukkit.isOwnedByCurrentRegion(view.player))close.run();else if(scheduler!=null&&scheduler.isEnabled())view.player.getScheduler().run(scheduler,task->close.run(),null);}
    }
}
