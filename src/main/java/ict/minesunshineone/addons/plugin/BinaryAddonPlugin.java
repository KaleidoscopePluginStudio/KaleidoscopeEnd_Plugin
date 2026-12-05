package ict.minesunshineone.addons.plugin;

import ict.minesunshineone.addons.util.SourceItems;
import ict.minesunshineone.addons.block.entity.render.ItemDisplaySlots;
import ict.minesunshineone.addons.effect.EffectProfiles;
import ict.minesunshineone.addons.effect.LivingEffects;
import ict.minesunshineone.addons.item.NativeConsumptionBridge;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.*;
import java.nio.file.Path;
import java.util.*;

public abstract class BinaryAddonPlugin extends JavaPlugin implements TabCompleter {
    private EffectProfiles profiles;
    private NativeConsumptionBridge consumption;
    private ict.minesunshineone.addons.item.KnifeSupport knives;
    private DollContent dolls;
    private ict.minesunshineone.addons.loot.LootEquipment lootEquipment;
    private ict.minesunshineone.addons.ui.RecipeGuide recipeGuide;
    public Object nativeCallback(String name){if(!isEnabled())return null;return name.startsWith("ictDoll")&&dolls!=null?dolls.callback(name):knives!=null?knives.callback(name):null;}
    private String kitchenExactStatus = "未安装厨房";
    private final List<net.momirealms.craftengine.core.plugin.config.ConfigParser> parsers = new ArrayList<>();
    public LivingEffects effects() { return null; }
    public java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, org.bukkit.inventory.ItemStack> ictNativeConsumptionDispatcher() { return consumption == null ? null : consumption.nativeDispatcher(); }
    public java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, org.bukkit.inventory.ItemStack> ictNativeConsumptionHandler() { return consumption == null ? null : consumption.nativeHandler(); }
    public java.util.function.Function<org.bukkit.entity.LivingEntity, AutoCloseable> ictNativeConsumptionNesting() { return consumption == null ? null : consumption.nativeNesting(); }
    public java.util.function.BiFunction<org.bukkit.entity.LivingEntity, org.bukkit.inventory.ItemStack, Boolean> ictNativeConsumptionGate() { return consumption == null ? null : consumption.nativeGate(); }
    public java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, org.bukkit.inventory.ItemStack> ictNestedFoodHandler() {
        return isEnabled() ? (actor, food) -> { consumed(actor, food); afterConsumed(actor, food); } : null;
    }
    public java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, org.bukkit.inventory.ItemStack> ictNativeConsumptionAfter() { return isEnabled() ? this::afterConsumed : null; }
    public java.util.function.BiFunction<org.bukkit.entity.LivingEntity, Map<String, Object>, Boolean> ictBinaryEffectApply() {
        return isEnabled() && effects() != null ? (actor, data) -> effects().apply(actor, (String) data.get("id"), (Integer) data.get("duration"), (Integer) data.get("amplifier")) : null;
    }
    public java.util.function.BiFunction<org.bukkit.entity.LivingEntity, String, Boolean> ictBinaryEffectActive() { return isEnabled() && effects() != null ? (actor, id) -> effects().has(actor.getUniqueId(), id) : null; }
    public java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, String> ictBinaryEffectRemove() { return isEnabled() && effects() != null ? effects()::remove : null; }
    public java.util.function.Function<org.bukkit.entity.LivingEntity, Map<String, Integer>> ictEffectDurations() { return isEnabled() && effects() != null ? effects()::durations : null; }
    public java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, Map<String, Integer>> ictBoostNewEffects() { return isEnabled() && effects() != null ? effects()::boostNew : null; }
    private void consumed(org.bukkit.entity.LivingEntity actor, org.bukkit.inventory.ItemStack food) {
        if (food.getType() == Material.MILK_BUCKET && effects() != null) effects().cure(actor);
        profiles.apply(actor, food);
        onConsumed(actor, food);
    }
    private void afterConsumed(org.bukkit.entity.LivingEntity actor, org.bukkit.inventory.ItemStack food) {
        profiles.finish(actor, food);
        onAfterConsumed(actor, food);
    }
    protected void onConsumed(org.bukkit.entity.LivingEntity actor, org.bukkit.inventory.ItemStack food) { }
    protected void onAfterConsumed(org.bukkit.entity.LivingEntity actor, org.bukkit.inventory.ItemStack food) { }
    protected final void registerParser(net.momirealms.craftengine.core.plugin.config.ConfigParser parser) {
        var existing = net.momirealms.craftengine.core.registry.BuiltInRegistries.CONFIG_PARSER.getValue(parser.type());
        if (existing != null) {
            try {
                if (!getName().equals(existing.getClass().getMethod("binaryParserOwner").invoke(existing))) throw new IllegalStateException("Another plugin owns parser " + parser.type());
                existing.getClass().getMethod("activate", net.momirealms.craftengine.core.plugin.config.ConfigParser.class).invoke(existing, parser);
                parsers.add(existing); return;
            } catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot reactivate parser " + parser.type(), error); }
        }
        var managed = new ManagedConfigParser(getName(), parser); parsers.add(managed);
        if (!net.momirealms.craftengine.core.plugin.CraftEngine.instance().packManager().registerConfigSectionParser(managed)) {
            parsers.remove(managed); managed.deactivate(); throw new IllegalStateException("Config section is already registered: " + parser.type());
        }
    }
    private void retireParsers() {
        RuntimeException failure = null;
        for (var parser : parsers) try { parser.getClass().getMethod("deactivate").invoke(parser); }
        catch (ReflectiveOperationException error) { if (failure == null) failure = new IllegalStateException("Cannot retire addon config parser", error); else failure.addSuppressed(error); }
        parsers.clear(); if (failure != null) throw failure;
    }
    public abstract String namespace();
    public abstract String command();
    protected final void registerRecipeGuide(java.util.function.Supplier<List<ict.minesunshineone.addons.ui.RecipeGuide.Entry>> recipes){
        recipeGuide=new ict.minesunshineone.addons.ui.RecipeGuide(this);
        String name=command()+"recipe";
        if(getPluginMeta() instanceof org.bukkit.plugin.PluginDescriptionFile){
            Objects.requireNonNull(getCommand(name)).setExecutor((sender,command,label,args)->{openRecipeGuide(sender,recipes);return true;});
        }else getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS,event->event.registrar().register(name,new io.papermc.paper.command.brigadier.BasicCommand(){
            @Override public void execute(io.papermc.paper.command.brigadier.CommandSourceStack source,String[] args){openRecipeGuide(source.getSender(),recipes);}
            @Override public String permission(){return namespace()+".recipe.browse";}
        }));
    }
    private void openRecipeGuide(CommandSender sender,java.util.function.Supplier<List<ict.minesunshineone.addons.ui.RecipeGuide.Entry>> recipes){
        if(!sender.hasPermission(namespace()+".recipe.browse")){sender.sendMessage("没有配方浏览权限");return;}
        if(!(sender instanceof org.bukkit.entity.Player player)){sender.sendMessage("该命令仅限玩家使用");return;}
        Runnable open=()->{if(isEnabled())recipeGuide.open(player,recipes.get());};
        if(Bukkit.isOwnedByCurrentRegion(player))open.run();else player.getScheduler().run(this,task->open.run(),null);
    }
    @Override public void onLoad() {
        Path root = getDataFolder().toPath().getParent().resolve("CraftEngine/resources/" + namespace());
        try { ContentInstaller.install(getResource("pack.zip"), root, getServer().getPluginManager().getPlugin("KaleidoscopeCookeryPlugin") != null); }
        catch (IOException error) { throw new IllegalStateException("Cannot install " + namespace() + " CE content", error); }
    }
    @Override public void onEnable() {
        saveDefaultConfig();
        if(getPluginMeta() instanceof org.bukkit.plugin.PluginDescriptionFile)Objects.requireNonNull(getCommand(command())).setTabCompleter(this);
        else getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS,event->event.registrar().register(command(),new io.papermc.paper.command.brigadier.BasicCommand(){
            @Override public void execute(io.papermc.paper.command.brigadier.CommandSourceStack source,String[] args){handleCommand(source.getSender(),command(),args);}
            @Override public java.util.Collection<String> suggest(io.papermc.paper.command.brigadier.CommandSourceStack source,String[] args){return onTabComplete(source.getSender(),null,command(),args.length==0?new String[]{""}:args);}
            @Override public String permission(){return namespace()+".admin";}
        }));
        lootEquipment=new ict.minesunshineone.addons.loot.LootEquipment(this);
        ict.minesunshineone.addons.loot.SourceLoot.register(namespace(),this::isEnabled,lootEquipment);
        var kitchen = getServer().getPluginManager().getPlugin("KaleidoscopeCookeryPlugin");
        if (kitchen != null && kitchen.isEnabled()) {
            try {
                var loader = kitchen.getClass().getClassLoader();
                Class.forName("net.kaleidoscope.cookery.recipe.FoodRecipeRegistry", false, loader).getMethod("findExactRecipe",
                        Class.forName("net.kaleidoscope.cookery.recipe.ApplianceType", false, loader), List.class,
                        Class.forName("net.momirealms.craftengine.core.util.Key", false, loader));
                kitchenExactStatus = "接口存在";
            } catch (ReflectiveOperationException missing) {
                kitchenExactStatus = "缺少接口，需要兼容厨房构建";
                getLogger().warning("当前厨房缺少 pot_exact_foods / stock_exact_foods 接口，附属的炒锅/高汤锅精确配方需要兼容厨房构建。");
            }
        }
        profiles = new EffectProfiles(this);
        getServer().getPluginManager().registerEvents(new ict.minesunshineone.addons.item.NativeItemUses(namespace()),this);
        consumption = NativeConsumptionBridge.register(this, this::consumed);
        try(var resource=getResource("knife.yml")){if(resource!=null)knives=new ict.minesunshineone.addons.item.KnifeSupport(this);}
        catch(IOException error){throw new IllegalStateException("Cannot read knife profile",error);}
        try(var resource=getResource("dolls.yml")){if(resource!=null)dolls=new DollContent(this,namespace());}
        catch(IOException error){throw new IllegalStateException("Cannot read source doll profile",error);}
        registerParser(profiles);
        getServer().getPluginManager().registerEvents(new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
            public void quit(org.bukkit.event.player.PlayerQuitEvent event) { if(recipeGuide!=null)recipeGuide.quit(event.getPlayer());ItemDisplaySlots.forget(event.getPlayer().getUniqueId(), event.getPlayer()); }
            @org.bukkit.event.EventHandler public void close(org.bukkit.event.inventory.InventoryCloseEvent event){if(recipeGuide!=null&&event.getPlayer() instanceof org.bukkit.entity.Player player)recipeGuide.closed(player,event.getInventory());}
        }, this);
    }
    @Override public void onDisable() {
        try { if(lootEquipment!=null)lootEquipment.close(); } finally { closeContent(); }
    }
    private void closeContent() {
        try { if(recipeGuide!=null)recipeGuide.close(); }
        finally {try { if(dolls!=null)dolls.close(); }
        finally { try { if(knives!=null)knives.close(); }
        finally { try { retireParsers(); }
        finally {
            try { if (consumption != null) consumption.close(); }
            finally { try { if (effects() != null) effects().close(); } finally { ItemDisplaySlots.close(this); } }
        } } }
    }}
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return handleCommand(sender,label,args);
    }
    private boolean handleCommand(CommandSender sender,String label,String[] args){
        if (!sender.hasPermission(namespace() + ".admin")) { sender.sendMessage("没有管理权限"); return true; }
        try {
            if (args.length == 0 || args[0].equals("status")) {
                long count = CraftEngineItems.loadedItems().keySet().stream().filter(key -> key.namespace().equals(namespace())).count();
                sender.sendMessage(getName() + " CE物品=" + count + "；实际用途与验收状态见 BINARY_PORT_PLAN.md");
                sender.sendMessage("厨房精确配方：" + kitchenExactStatus);
                var unresolved = profiles.unresolved();
                if (!unresolved.isEmpty()) sender.sendMessage("尚无效果提供者：" + String.join(", ", unresolved));
            } else if (args[0].equals("reload")) { reloadConfig(); sender.sendMessage("插件设置已重载；CE内容请用 /ce reload all"); }
            else if (args[0].equals("give") && args.length >= 3) {
                var player = Bukkit.getPlayerExact(args[1]); if (player == null) throw new IllegalArgumentException("玩家未在线");
                String id = args[2].contains(":") ? args[2] : namespace() + ":" + args[2];
                int count = args.length > 3 ? Integer.parseInt(args[3]) : 1;
                if (count < 1 || count > 64) throw new IllegalArgumentException("数量应为1..64");
                player.getScheduler().run(this, task -> {
                    var stack = SourceItems.create(id, count);
                    if (stack == null) { player.sendMessage("CE物品不存在：" + id); return; }
                    player.getInventory().addItem(stack).values().forEach(left -> player.getWorld().dropItem(player.getLocation(), left));
                }, null);
            } else sender.sendMessage("/" + label + " status | reload | give <玩家> <ID> [数量]");
        } catch (IllegalArgumentException error) { sender.sendMessage(error.getMessage()); }
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(namespace() + ".admin")) return List.of();
        var options = args.length == 1 ? List.of("status", "reload", "give") : args.length == 2 && args[0].equals("give") ? Bukkit.getOnlinePlayers().stream().map(p -> p.getName()).toList()
                : args.length == 3 && args[0].equals("give") ? CraftEngineItems.loadedItems().keySet().stream().filter(key -> key.namespace().equals(namespace())).map(Object::toString).sorted().toList() : List.<String>of();
        return options.stream().filter(value -> value.startsWith(args[args.length - 1])).toList();
    }
}
