package ict.minesunshineone.addons.bootstrap;

import io.papermc.paper.plugin.bootstrap.*;

/** Preserve the existing enchantment pack identity while sharing native data discovery. */
public final class SourceEnchantmentsBootstrap implements PluginBootstrap {
    @Override public void bootstrap(BootstrapContext context){SourceDataBootstrap.register(context,"enchantment-data.zip","enchantments");}
}
