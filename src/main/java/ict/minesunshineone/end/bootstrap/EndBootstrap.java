package ict.minesunshineone.end.bootstrap;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import net.kaleidoscope.lib.plugin.SourceDataBootstrap;

/** Local Paper PluginBootstrap so createPlugin() resolves KaleidoscopeEndPlugin from End's classloader. */
public final class EndBootstrap implements PluginBootstrap {
    @Override
    public void bootstrap(BootstrapContext context) {
        SourceDataBootstrap.register(context, "enchantment-data.zip", "enchantments");
    }
}
