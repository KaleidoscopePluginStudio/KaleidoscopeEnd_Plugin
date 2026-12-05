package ict.minesunshineone.addons.item;

import ict.minesunshineone.addons.util.SourceItems;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.*;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

public final class KnifeSupport implements Listener,AutoCloseable {
    private final JavaPlugin plugin;private final String item,ingredient;private final KnifeHooks hooks;
    private boolean closed;
    private final Predicate<Object> noSweep=this::blocksSweep;
    public KnifeSupport(JavaPlugin plugin){
        this.plugin=plugin;YamlConfiguration data;
        try(var reader=new InputStreamReader(Objects.requireNonNull(plugin.getResource("knife.yml")),StandardCharsets.UTF_8)){data=YamlConfiguration.loadConfiguration(reader);}
        catch(IOException error){throw new IllegalStateException("Cannot read knife profile",error);}
        item=Objects.requireNonNull(data.getString("knife-repair.item"));ingredient=Objects.requireNonNull(data.getString("knife-repair.ingredient"));
        hooks=new KnifeHooks(plugin.getName());try{Bukkit.getPluginManager().registerEvents(this,plugin);}catch(RuntimeException error){hooks.close();throw error;}
    }
    public Object callback(String key){return !closed&&key.equals("ictKnifeNoSweep")?noSweep:null;}
    private boolean blocksSweep(Object nativePlayer){var actor=EntityProxy.INSTANCE.getBukkitEntity(nativePlayer);return actor instanceof Player player&&Bukkit.isOwnedByCurrentRegion(player)&&SourceItems.id(player.getInventory().getItemInMainHand()).equals(item);}
    // CE's earlier HIGHEST listener rejects different custom IDs before this material repair is supplied.
    @EventHandler(priority=EventPriority.HIGHEST) public void prepare(PrepareAnvilEvent event){
        if(closed||!(event.getView().getPlayer() instanceof Player actor)||!Bukkit.isOwnedByCurrentRegion(actor))return;
        var view=event.getView();var inventory=view.getTopInventory();var left=inventory.getItem(0);var right=inventory.getItem(1);
        if(!SourceItems.id(left).equals(item)||right==null||right.isEmpty())return;
        String rightId=SourceItems.id(right);
        if(!rightId.equals(ingredient)){
            if(!rightId.equals(item)&&!rightId.equals("minecraft:enchanted_book"))event.setResult(null);
            return;
        }
        if(left.getAmount()!=1||!(left.getItemMeta() instanceof Damageable damage)||!damage.hasDamage()||damage.isUnbreakable()){event.setResult(null);return;}
        var result=left.clone();var meta=(Damageable)result.getItemMeta();String rename=view.getRenameText();
        String oldName=ChatColor.stripColor(meta.hasDisplayName()?meta.getDisplayName():meta.hasItemName()?meta.getItemName():"");
        boolean renameChanged=rename==null||rename.isBlank()?meta.hasDisplayName():!rename.equals(oldName);
        int priorLeft=meta instanceof Repairable repairable?repairable.getRepairCost():0,priorRight=right.getItemMeta() instanceof Repairable repairable?repairable.getRepairCost():0;
        int maximum=ItemStackUtils.wrap(left).maxDamage();if(maximum<=0||damage.getDamage()>=maximum){event.setResult(null);return;}
        var repair=KnifeRepairRules.repair(maximum,damage.getDamage(),right.getAmount(),priorLeft,priorRight,renameChanged);
        if(repair==null){event.setResult(null);return;}
        meta.setDamage(repair.damage());if(renameChanged){if(rename==null||rename.isBlank())meta.setDisplayName(null);else meta.displayName(net.kyori.adventure.text.Component.text(rename));}
        if(meta instanceof Repairable repairable)repairable.setRepairCost(repair.priorWork());result.setItemMeta(meta);
        view.setRepairCost(repair.levels());view.setRepairItemCountCost(repair.materials());
        event.setResult(actor.getGameMode()!=GameMode.CREATIVE&&repair.levels()>=view.getMaximumRepairCost()?null:result);
    }
    @Override public void close(){closed=true;HandlerList.unregisterAll(this);hooks.close();}
}
