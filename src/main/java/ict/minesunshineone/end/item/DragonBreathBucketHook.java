package ict.minesunshineone.end.item;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Only reached when native empty-bucket air use is permitted by the server. */
public final class DragonBreathBucketHook implements AutoCloseable {
    private final Instrumentation instrumentation;private final ResettableClassFileTransformer transformer;
    public DragonBreathBucketHook(){
        try{Class.forName("net.minecraft.world.item.BucketItem");}catch(ClassNotFoundException error){throw new IllegalStateException("Native bucket API changed",error);}
        Instrumentation agent;try{agent=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException missing){agent=ByteBuddyAgent.install();}instrumentation=agent;
        AtomicReference<Throwable> failure=new AtomicReference<>();AtomicInteger applied=new AtomicInteger();
        transformer=new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
            .with(new AgentBuilder.Listener.Adapter(){
                @Override public void onError(String name,ClassLoader loader,JavaModule module,boolean loaded,Throwable error){failure.compareAndSet(null,error);}
                @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic){applied.incrementAndGet();}
            }).type(named("net.minecraft.world.item.BucketItem"))
            .transform((builder,type,loader,module,domain)->builder.visit(Advice.to(Use.class).on(named("use").and(takesArguments(3)))))
            .installOn(instrumentation);
        if(failure.get()!=null||applied.get()!=1){transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);throw new IllegalStateException("Native dragon-breath bucket hook not installed",failure.get());}
    }
    @Override public void close(){if(!transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))throw new IllegalStateException("Native dragon-breath bucket reset rejected");}
    public static final class Use {
        @Advice.OnMethodEnter(skipOn=Advice.OnNonDefaultValue.class) @SuppressWarnings({"rawtypes","unchecked"}) public static Object enter(@Advice.Argument(1) Object player,@Advice.Argument(2) Object hand){
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeEndPlugin");if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function function){Object callback=function.apply("ictDragonBreathBucket");if(callback instanceof BiFunction collect)return collect.apply(player,hand);}return null;
        }
        @Advice.OnMethodExit public static void exit(@Advice.Enter Object result,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object returned){if(result!=null)returned=result;}
    }
}
