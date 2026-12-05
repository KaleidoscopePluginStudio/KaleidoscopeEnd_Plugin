package ict.minesunshineone.addons.entity;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.annotation.*;
import java.lang.instrument.Instrumentation;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.*;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

public final class DollEntityHooks implements AutoCloseable {
    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.PARAMETER) public @interface Owner{}
    private final Instrumentation agent;private final ResettableClassFileTransformer transformer;
    public DollEntityHooks(String owner){
        try{var entity=Class.forName("net.minecraft.world.entity.Entity");entity.getDeclaredMethod("moonrise$isHardColliding");entity.getDeclaredMethod("canBeCollidedWith",entity);entity.getDeclaredMethod("getPickResult");Class.forName("net.minecraft.world.entity.Interaction").getDeclaredMethod("tick");}
        catch(ReflectiveOperationException error){throw new IllegalStateException("Native entity-doll signatures changed",error);}
        Instrumentation value;try{value=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException missing){value=ByteBuddyAgent.install();}agent=value;
        AtomicReference<Throwable> failure=new AtomicReference<>();Set<String> applied=ConcurrentHashMap.newKeySet();Set<String> targets=Set.of("net.minecraft.world.entity.Entity","net.minecraft.world.entity.Interaction");
        transformer=new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
            .with(new AgentBuilder.Listener.Adapter(){@Override public void onError(String name,ClassLoader loader,JavaModule module,boolean loaded,Throwable error){failure.compareAndSet(null,error);}@Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic){applied.add(type.getName());}})
            .type(namedOneOf(targets.toArray(String[]::new))).transform((builder,type,loader,module,domain)->{
                if(type.getName().endsWith(".Interaction"))return builder.visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Tick.class).on(named("tick").and(takesArguments(0))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Positive.class).on(named("canBeHitByProjectile").and(takesArguments(0))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(IgnoreTriggers.class).on(named("isIgnoringBlockTriggers").and(takesArguments(0))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Movement.class).on(named("getPistonPushReaction").and(takesArguments(0))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Attack.class).on(named("skipAttackInteraction").and(takesArguments(1))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Hurt.class).on(named("hurtServer").and(takesArguments(3))));
                return builder.visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Positive.class).on(named("moonrise$isHardColliding").or(named("canBeCollidedWith"))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Movement.class).on(named("getMovementEmission").and(takesArguments(0))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Tick.class).on(named("inactiveTick").and(takesArguments(0))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Ride.class).on(named("rideTick").and(takesArguments(0))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Attachment.class).on(named("getPassengerAttachmentPoint").and(takesArguments(3))))
                    .visit(Advice.withCustomMapping().bind(Owner.class,owner).to(Pick.class).on(named("getPickResult").and(takesArguments(0))));
            }).installOn(agent);
        if(failure.get()!=null||!applied.containsAll(targets)){transformer.reset(agent,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);throw new IllegalStateException("Native entity-doll hooks not installed",failure.get());}
    }
    @Override public void close(){if(!transformer.reset(agent,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))throw new IllegalStateException("Native entity-doll hook reset rejected");}
    public static final class Tick {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object actor,@Owner String owner){if(!actor.getClass().getName().equals("net.minecraft.world.entity.Interaction"))return;var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictDollTick");if(callback instanceof Consumer tick)tick.accept(actor);}}
    }
    public static final class Positive {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object actor,@Owner String owner,@Advice.Return(readOnly=false) boolean value){if(value||!actor.getClass().getName().equals("net.minecraft.world.entity.Interaction"))return;var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictDollOwns");if(callback instanceof Predicate owns&&owns.test(actor))value=true;}}
    }
    public static final class IgnoreTriggers {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object actor,@Owner String owner,@Advice.Return(readOnly=false) boolean value){if(!value)return;var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictDollOwns");if(callback instanceof Predicate owns&&owns.test(actor))value=false;}}
    }
    public static final class Attack {
        @Advice.OnMethodEnter @SuppressWarnings({"rawtypes","unchecked"}) public static boolean enter(@Advice.This Object actor,@Owner String owner){var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictDollOwns");return callback instanceof Predicate owns&&owns.test(actor);}return false;}
        @Advice.OnMethodExit public static void exit(@Advice.Enter boolean ours,@Advice.Return(readOnly=false) boolean value){if(ours)value=true;}
    }
    public static final class Hurt {
        @Advice.OnMethodEnter(skipOn=Advice.OnNonDefaultValue.class) @SuppressWarnings({"rawtypes","unchecked"}) public static Boolean enter(@Advice.This Object actor,@Advice.Argument(1) Object source,@Advice.Argument(2) float amount,@Owner String owner){var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictDollHurt");if(callback instanceof BiFunction hurt)return (Boolean)hurt.apply(actor,new Object[]{source,amount});}return null;}
        @Advice.OnMethodExit public static void exit(@Advice.Enter Boolean ours,@Advice.Return(readOnly=false) boolean value){if(ours!=null)value=ours;}
    }
    public static final class Pick {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object actor,@Owner String owner,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object value){if(!actor.getClass().getName().equals("net.minecraft.world.entity.Interaction"))return;var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictDollPick");if(callback instanceof Function pick){Object item=pick.apply(actor);if(item!=null)value=item;}}}
    }
    public static final class Movement {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object actor,@Owner String owner,@Advice.Origin("#m") String method,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object value){if(!actor.getClass().getName().equals("net.minecraft.world.entity.Interaction"))return;var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictDollOwns");if(callback instanceof Predicate owns&&owns.test(actor))value=Enum.valueOf(((Enum)value).getDeclaringClass(),method.equals("getMovementEmission")?"NONE":"NORMAL");}}
    }
    public static final class Ride {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object actor,@Owner String owner){if(!actor.getClass().getName().equals("net.minecraft.world.entity.Interaction"))return;var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictDollPose");if(callback instanceof Consumer update)update.accept(actor);}}
    }
    public static final class Attachment {
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.This Object actor,@Owner String owner,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object value){if(!actor.getClass().getName().equals("net.minecraft.world.entity.Interaction"))return;var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin!=null&&plugin.isEnabled()&&plugin instanceof Function getter){Object callback=getter.apply("ictDollAttachment");if(callback instanceof Function attachment){Object pos=attachment.apply(actor);if(pos!=null)value=pos;}}}
    }
}
