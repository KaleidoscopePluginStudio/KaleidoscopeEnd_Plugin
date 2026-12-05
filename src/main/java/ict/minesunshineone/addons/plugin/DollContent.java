package ict.minesunshineone.addons.plugin;

import ict.minesunshineone.addons.block.*;
import ict.minesunshineone.addons.item.GuardedBlockItemBehavior;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviors;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviors;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class DollContent implements AutoCloseable {
    private final List<StateBlockShape> shapes=new ArrayList<>();
    private final ict.minesunshineone.addons.entity.DollEntities entities;
    public DollContent(JavaPlugin plugin,String namespace){
        List<String> ids;
        try(var reader=new InputStreamReader(Objects.requireNonNull(plugin.getResource("dolls.yml")),StandardCharsets.UTF_8)){ids=YamlConfiguration.loadConfiguration(reader).getStringList("blocks");}
        catch(IOException error){throw new IllegalStateException("Cannot load source doll IDs",error);}
        var type=Key.of(namespace+":doll");BlockBehaviors.register(type,(block,section)->new DollBehavior(block,plugin));
        ItemBehaviors.register(type,(pack,path,item,section)->new GuardedBlockItemBehavior(item,Key.of(section.getString("block"))){@Override protected ImmutableBlockState updateBlockStateProperties(ImmutableBlockState state,net.momirealms.craftengine.core.item.Item stack){return state;}});
        entities=new ict.minesunshineone.addons.entity.DollEntities(plugin,namespace,ids);
        ItemBehaviors.register(Key.of(namespace+":entity_doll"),(pack,path,item,section)->new ict.minesunshineone.addons.item.DollEntityItemBehavior(entities));
        for(String id:ids){var shape=new StateBlockShape(id,state->new double[][]{{2,0,2,14,12,14}},true);shapes.add(shape);plugin.getServer().getPluginManager().registerEvents(shape,plugin);shape.bind();}
    }
    public Object callback(String name){return entities.callback(name);}
    @Override public void close(){try{entities.close();}finally{for(var shape:shapes){HandlerList.unregisterAll(shape);shape.close();}shapes.clear();}}
}
