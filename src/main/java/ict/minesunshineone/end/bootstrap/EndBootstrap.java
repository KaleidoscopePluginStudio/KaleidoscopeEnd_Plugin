package ict.minesunshineone.end.bootstrap;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import net.kaleidoscope.lib.plugin.SourceDataBootstrap;

/** Local Paper PluginBootstrap so createPlugin() resolves KaleidoscopeEndPlugin from End's classloader. */
public final class EndBootstrap implements PluginBootstrap {
    @Override
    public void bootstrap(BootstrapContext context) {
        // This call must live in the addon: an older core cannot know our minimum ABI.
        try {
            net.kaleidoscope.lib.plugin.KaleidoscopeLibVersion.requireApiLevel(null, 3);
        } catch (NoClassDefFoundError | NoSuchMethodError missingApi) {
            throw new IllegalStateException("请先更新 KaleidoscopeCookeryPlugin（需要 kaleidoscope-lib API >= 3）", missingApi);
        }
        SourceDataBootstrap.register(context, "enchantment-data.zip", "enchantments");
    }
}
