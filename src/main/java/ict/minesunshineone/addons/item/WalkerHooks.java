package ict.minesunshineone.addons.item;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.annotation.*;
import java.lang.instrument.Instrumentation;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.*;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

public final class WalkerHooks implements AutoCloseable {
    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.PARAMETER) public @interface Owner{}
    private final Instrumentation instrumentation;private final ResettableClassFileTransformer transformer;
    public WalkerHooks(String owner,boolean lava){
        try{Class.forName("net.minecraft.world.entity.Entity").getDeclaredMethod("collide",Class.forName("net.minecraft.world.phys.Vec3"));Class.forName("net.minecraft.world.entity.LivingEntity").getDeclaredMethod(lava?"tick":"jumpFromGround");}catch(ReflectiveOperationException error){throw new IllegalStateException("Native walker hook signatures changed",error);}
        Instrumentation agent;try{agent=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException absent){agent=ByteBuddyAgent.install();}instrumentation=agent;
        AtomicReference<Throwable> failure=new AtomicReference<>();Set<String> applied=ConcurrentHashMap.newKeySet();Set<String> targets=Set.of("net.minecraft.world.entity.Entity","net.minecraft.world.entity.LivingEntity");
        transformer=new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
            .with(new AgentBuilder.Listener.Adapter(){@Override public void onError(String name,ClassLoader loader,JavaModule module,boolean loaded,Throwable error){failure.compareAndSet(null,error);}@Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic){applied.add(type.getName());}})
            .type(namedOneOf(targets.toArray(String[]::new))).transform((builder,type,loader,module,domain)->type.getName().endsWith(".Entity")?builder.visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Collision.class).on(named("collide").and(takesArguments(1)))):lava?builder.visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Tick.class).on(named("tick").and(takesArguments(0)))):builder.visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Jump.class).on(named("jumpFromGround").and(takesArguments(0))))).installOn(instrumentation);
        if(failure.get()!=null||!applied.containsAll(targets)){transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);throw new IllegalStateException("Native walker hooks not installed",failure.get());}
    }
    @Override public void close(){if(!transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))throw new IllegalStateException("Native walker hooks reset rejected");}
    public static final class Collision {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object actor,@Owner String owner,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object result){var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictWalker");if(callback instanceof BiFunction function){Object changed=function.apply(actor,result);if(changed!=null)result=changed;}}}
    }
    public static final class Tick {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object actor,@Owner String owner){var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictWalker");if(callback instanceof BiFunction function)function.apply(actor,"tick");}}
    }
    public static final class Jump {
        @Advice.OnMethodEnter(skipOn=Advice.OnNonDefaultValue.class) @SuppressWarnings({"rawtypes","unchecked"}) public static boolean enter(@Advice.This Object actor,@Owner String owner){var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictWalker");if(callback instanceof BiFunction function)return Boolean.TRUE.equals(function.apply(actor,"jump"));}return false;}
    }
}
