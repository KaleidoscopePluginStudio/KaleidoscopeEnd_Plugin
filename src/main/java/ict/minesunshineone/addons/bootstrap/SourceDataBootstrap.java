package ict.minesunshineone.addons.bootstrap;

import io.papermc.paper.plugin.bootstrap.*;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.*;
import java.nio.file.*;
import java.util.Locale;

/** Only Paper/JDK types may load before CraftEngine and the native registries are ready. */
public final class SourceDataBootstrap implements PluginBootstrap {
    @Override public void bootstrap(BootstrapContext context){
        register(context,"source-data.zip","source_data");
    }
    static void register(BootstrapContext context,String resource,String suffix){
        Path target=context.getDataDirectory().resolve(".generated/"+resource);
        try(var input=SourceDataBootstrap.class.getResourceAsStream("/"+resource)){
            if(input==null)throw new IOException("Missing embedded source enchantments");Files.createDirectories(target.getParent());Files.copy(input,target,StandardCopyOption.REPLACE_EXISTING);
        }catch(IOException error){throw new IllegalStateException("Cannot prepare native source enchantment pack",error);}
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.DATAPACK_DISCOVERY,event->{
            String name=context.getConfiguration().getName().toLowerCase(Locale.ROOT)+"_"+suffix;
            try{
                var pack=event.registrar().discoverPack(target,name,config->config.autoEnableOnServerStart(true));
                if(pack==null)throw new IOException("Embedded enchantment data was not discovered");
                preparePlainTitle(pack);
            }catch(IOException|ReflectiveOperationException error){throw new IllegalStateException("Cannot discover native source enchantment pack",error);}
        });
    }

    private static void preparePlainTitle(io.papermc.paper.datapack.DiscoveredDatapack discovered)throws ReflectiveOperationException{
        // 26.3 compares pack titles before CraftRegistry exists; seed only our literal title's native cache.
        var field=discovered.getClass().getDeclaredField("pack");field.setAccessible(true);Object pack=field.get(discovered);
        var titleMethod=pack.getClass().getMethod("getTitle");Object title=titleMethod.invoke(pack);
        if(!title.getClass().getName().equals("io.papermc.paper.adventure.AdventureComponent"))return;
        var cache=title.getClass().getDeclaredField("vanilla");cache.setAccessible(true);
        cache.set(title,titleMethod.getReturnType().getMethod("literal",String.class).invoke(null,((net.kyori.adventure.text.TextComponent)discovered.getTitle()).content()));
    }
}
