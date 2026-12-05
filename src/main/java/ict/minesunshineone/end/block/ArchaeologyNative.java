package ict.minesunshineone.end.block;

import ict.minesunshineone.end.block.entity.ArchaeologyController;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.MemberSubstitution;
import net.momirealms.craftengine.libraries.bytebuddy.description.modifier.*;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.MethodCall;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import net.momirealms.craftengine.proxy.minecraft.core.Vec3iProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.*;
import org.bukkit.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.*;
import java.lang.reflect.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Native pulses only. shortcut: stock client carrier audio stays generic; revisit with verified client support. */
public final class ArchaeologyNative implements AutoCloseable {
    private final JavaPlugin plugin;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Field entityLookup, soundLookup, callback;
    private final Constructor<?> adapterConstructor;
    private final BiFunction<Object,Object,Object> vanillaEntity;
    private final Function<Object,Object> vanillaBlock;
    private final Object brushState, brushBlock;
    @SuppressWarnings("unchecked") public ArchaeologyNative(JavaPlugin plugin) {
        this.plugin=plugin;
        ArchaeologyDrops.verify();
        try {
            Class<?> item=Class.forName("net.minecraft.world.item.BrushItem"),getter=Class.forName("net.minecraft.world.level.BlockGetter"),
                pos=Class.forName("net.minecraft.core.BlockPos"),state=Class.forName("net.minecraft.world.level.block.state.BlockState"),
                base=Class.forName("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase"),block=Class.forName("net.minecraft.world.level.block.Block"),
                entity=Class.forName("net.minecraft.world.level.block.entity.BlockEntity"),brushable=Class.forName("net.minecraft.world.level.block.entity.BrushableBlockEntity");
            MethodHandles.Lookup lookup=MethodHandles.publicLookup();
            vanillaEntity=(BiFunction<Object,Object,Object>)MethodHandleProxies.asInterfaceInstance(BiFunction.class,lookup.findVirtual(getter,"getBlockEntity",MethodType.methodType(entity,pos)).asType(MethodType.methodType(Object.class,Object.class,Object.class)));
            vanillaBlock=(Function<Object,Object>)MethodHandleProxies.asInterfaceInstance(Function.class,lookup.findVirtual(base,"getBlock",MethodType.methodType(block)).asType(MethodType.methodType(Object.class,Object.class)));
            brushBlock=Class.forName("net.minecraft.world.level.block.Blocks").getField("SUSPICIOUS_SAND").get(null);
            brushState=block.getMethod("defaultBlockState").invoke(brushBlock);
            String bridgeName="net.minecraft.world.item.IctEndBrushBridge";Class<?> bridge;
            try { bridge=Class.forName(bridgeName,false,item.getClassLoader()); }
            catch(ClassNotFoundException missing){bridge=new ByteBuddy().subclass(Object.class).name(bridgeName)
                .defineField("entityLookup",BiFunction.class,Visibility.PUBLIC,Ownership.STATIC,FieldManifestation.VOLATILE)
                .defineField("soundLookup",Function.class,Visibility.PUBLIC,Ownership.STATIC,FieldManifestation.VOLATILE)
                .defineMethod("entity",entity,Visibility.PUBLIC,Ownership.STATIC).withParameters(getter,pos)
                .intercept(MethodCall.invoke(BiFunction.class.getMethod("apply",Object.class,Object.class)).onField("entityLookup").withArgument(0,1).withAssigner(Assigner.DEFAULT,Assigner.Typing.DYNAMIC))
                .defineMethod("soundBlock",block,Visibility.PUBLIC,Ownership.STATIC).withParameters(base)
                .intercept(MethodCall.invoke(Function.class.getMethod("apply",Object.class)).onField("soundLookup").withArgument(0).withAssigner(Assigner.DEFAULT,Assigner.Typing.DYNAMIC))
                .make().load(item.getClassLoader(),ClassLoadingStrategy.UsingLookup.of(MethodHandles.privateLookupIn(item,MethodHandles.lookup()))).getLoaded();}
            entityLookup=bridge.getField("entityLookup");soundLookup=bridge.getField("soundLookup");
            String adapterName="net.minecraft.world.level.block.entity.IctEndBrushAdapter";Class<?> adapter;
            try { adapter=Class.forName(adapterName,false,brushable.getClassLoader()); }
            catch(ClassNotFoundException missing){adapter=new ByteBuddy().subclass(brushable).name(adapterName)
                .defineField("ictBrush",Function.class,Visibility.PUBLIC)
                .defineMethod("ictBrushCall",boolean.class,Visibility.PUBLIC).withParameters(Object[].class)
                .intercept(MethodCall.invoke(Function.class.getMethod("apply",Object.class)).onField("ictBrush").withArgument(0).withAssigner(Assigner.DEFAULT,Assigner.Typing.DYNAMIC))
                .method(named("brush").and(takesArguments(5)))
                .intercept(MethodCall.invoke(named("ictBrushCall")).withArgumentArray())
                .make().load(brushable.getClassLoader(),ClassLoadingStrategy.UsingLookup.of(MethodHandles.privateLookupIn(brushable,MethodHandles.lookup()))).getLoaded();}
            callback=adapter.getField("ictBrush");adapterConstructor=adapter.getConstructor(pos,state);
            entityLookup.set(null,(BiFunction<Object,Object,Object>)this::entity);soundLookup.set(null,(Function<Object,Object>)this::soundBlock);
            Instrumentation agent;try{agent=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException missing){agent=ByteBuddyAgent.install();}instrumentation=agent;
            AtomicReference<Throwable> failure=new AtomicReference<>();AtomicInteger applied=new AtomicInteger();
            Method entityMethod=bridge.getMethod("entity",getter,pos),soundMethod=bridge.getMethod("soundBlock",base);
            transformer=new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter(){
                    @Override public void onError(String name,ClassLoader loader,JavaModule module,boolean loaded,Throwable error){failure.compareAndSet(null,error);}
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic){applied.incrementAndGet();}
                }).type(is(item)).transform((builder,type,loader,module,domain)->builder
                    .visit(MemberSubstitution.strict()
                        .method(named("getBlockEntity").and(takesArguments(pos)).and(returns(entity))).replaceWith(entityMethod)
                        .method(named("getBlock").and(takesArguments(0)).and(returns(block))).replaceWith(soundMethod)
                        .on(named("onUseTick").and(takesArguments(4)))))
                .installOn(instrumentation);
            if(failure.get()!=null||applied.get()!=1){transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);entityLookup.set(null,vanillaEntity);soundLookup.set(null,vanillaBlock);throw new IllegalStateException("Native archaeology brush hook not installed",failure.get());}
        } catch(ReflectiveOperationException error){throw new IllegalStateException("Native archaeology API changed",error);}
    }
    private Object soundBlock(Object state){return plugin.isEnabled()&&ArchaeologyBehavior.from(BlockStateUtils.getNullableCustomBlockState(state))!=null?brushBlock:vanillaBlock.apply(state);}
    private Object entity(Object level,Object pos){
        if(!plugin.isEnabled())return vanillaEntity.apply(level,pos);
        int x=Vec3iProxy.INSTANCE.getX(pos),y=Vec3iProxy.INSTANCE.getY(pos),z=Vec3iProxy.INSTANCE.getZ(pos);World world=LevelProxy.INSTANCE.getWorld(level);
        if(!world.isChunkLoaded(x>>4,z>>4)||!Bukkit.isOwnedByCurrentRegion(world,x>>4,z>>4))return null;
        var state=BlockStateUtils.getNullableCustomBlockState(BlockGetterProxy.INSTANCE.getBlockState(level,pos));
        if(ArchaeologyBehavior.from(state)==null)return vanillaEntity.apply(level,pos);
        var storage=BukkitAdaptor.adapt(world).storageWorld().getBlockEntityAtIfLoaded(new net.momirealms.craftengine.core.world.BlockPos(x,y,z),true);
        var controller=storage==null?null:storage.controller.get(ArchaeologyController.class,0);
        return controller==null?null:controller.adapter(this);
    }
    public Object adapter(Object pos,Function<Object[],Boolean> brush){try{Object value=adapterConstructor.newInstance(pos,brushState);callback.set(value,brush);return value;}catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot create native brush adapter",error);}}
    @Override public void close(){
        boolean reset=transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
        try{entityLookup.set(null,vanillaEntity);soundLookup.set(null,vanillaBlock);}catch(IllegalAccessException error){throw new IllegalStateException(error);}
        if(!reset)throw new IllegalStateException("Native archaeology brush reset rejected");
    }
}
