package ict.minesunshineone.addons.item;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.annotation.*;
import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Runs only after a successful native sweep gate, without linking the server class to an addon classloader. */
public final class KnifeHooks implements AutoCloseable {
    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.PARAMETER) public @interface Owner{}
    private final Instrumentation instrumentation;private final ResettableClassFileTransformer transformer;
    public KnifeHooks(String owner){
        try{Class.forName("net.minecraft.world.entity.player.Player").getDeclaredMethod("isSweepAttack",boolean.class,boolean.class,boolean.class);}
        catch(ReflectiveOperationException error){throw new IllegalStateException("Native knife signatures changed",error);}
        Instrumentation agent;try{agent=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException absent){agent=ByteBuddyAgent.install();}instrumentation=agent;
        AtomicReference<Throwable> failure=new AtomicReference<>();AtomicInteger applied=new AtomicInteger();
        transformer=new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
            .with(new AgentBuilder.Listener.Adapter(){
                @Override public void onError(String name,ClassLoader loader,JavaModule module,boolean loaded,Throwable error){failure.compareAndSet(null,error);}
                @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic){applied.incrementAndGet();}
            }).type(named("net.minecraft.world.entity.player.Player"))
            .transform((builder,type,loader,module,domain)->builder.visit(Advice.withCustomMapping().bind(Owner.class,owner).to(SweepAdvice.class).on(named("isSweepAttack").and(takesArguments(boolean.class,boolean.class,boolean.class)).and(returns(boolean.class)))))
            .installOn(instrumentation);
        if(failure.get()!=null||applied.get()==0){transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);throw new IllegalStateException("Native knife hook was not installed",failure.get());}
    }
    @Override public void close(){if(!transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))throw new IllegalStateException("Native knife hook reset rejected");}
    public static final class SweepAdvice {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"})
        public static void exit(@Advice.This Object actor,@Owner String owner,@Advice.Return(readOnly=false) boolean result){
            if(!result)return;var plugin=Bukkit.getPluginManager().getPlugin(owner);
            if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function function){Object callback=function.apply("ictKnifeNoSweep");if(callback instanceof Predicate predicate&&predicate.test(actor))result=false;}
        }
    }
}
