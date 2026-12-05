package ict.minesunshineone.end.item;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

public final class ConchMenuHook implements AutoCloseable {
    private final Instrumentation instrumentation;private final ResettableClassFileTransformer transformer;
    public ConchMenuHook(){
        Instrumentation agent;try{agent=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException absent){agent=ByteBuddyAgent.install();}instrumentation=agent;
        AtomicReference<Throwable> failure=new AtomicReference<>();AtomicInteger applied=new AtomicInteger();
        transformer=new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
            .with(new AgentBuilder.Listener.Adapter(){@Override public void onError(String name,ClassLoader loader,JavaModule module,boolean loaded,Throwable error){failure.compareAndSet(null,error);}@Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic){applied.incrementAndGet();}})
            .type(named("net.minecraft.world.inventory.EnchantmentMenu")).transform((builder,type,loader,module,domain)->builder.visit(Advice.to(EnchantList.class).on(named("getEnchantmentList").and(takesArguments(4)).and(returns(List.class))))).installOn(instrumentation);
        if(failure.get()!=null||applied.get()!=1){transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);throw new IllegalStateException("Native conch menu hook not installed",failure.get());}
    }
    @Override public void close(){if(!transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))throw new IllegalStateException("Native conch menu reset rejected");}
    public static final class EnchantList {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object menu,@Advice.AllArguments Object[] args,@Advice.Return(readOnly=false) List result){
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin");if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function function){Object callback=function.apply("ictConchEnchanting");if(callback instanceof BiFunction modify)result=(List)modify.apply(menu,new Object[]{args[0],args[1],args[2],args[3],result});}
        }
    }
}
