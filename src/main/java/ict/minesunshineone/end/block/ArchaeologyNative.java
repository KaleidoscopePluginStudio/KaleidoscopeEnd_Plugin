package ict.minesunshineone.end.block;

import ict.minesunshineone.end.block.entity.ArchaeologyController;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BrushItem;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.MemberSubstitution;
import net.momirealms.craftengine.libraries.bytebuddy.description.modifier.FieldManifestation;
import net.momirealms.craftengine.libraries.bytebuddy.description.modifier.Ownership;
import net.momirealms.craftengine.libraries.bytebuddy.description.modifier.Visibility;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.MethodCall;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Function;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.is;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.returns;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Native pulses only. shortcut: stock client carrier audio stays generic; revisit with verified client support. */
public final class ArchaeologyNative implements AutoCloseable {
    private static final BiFunction<Object, Object, Object> VANILLA_ENTITY =
            (level, pos) -> ((BlockGetter) level).getBlockEntity((BlockPos) pos);
    private static final Function<Object, Object> VANILLA_BLOCK =
            state -> ((BlockBehaviour.BlockStateBase) state).getBlock();

    private final JavaPlugin plugin;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Field entityLookup;
    private final Field soundLookup;
    private final Field callback;
    private final Constructor<?> adapterConstructor;
    private final Block brushBlock = Blocks.SUSPICIOUS_SAND;
    private final BlockState brushState = Blocks.SUSPICIOUS_SAND.defaultBlockState();

    public ArchaeologyNative(JavaPlugin plugin) {
        this.plugin = plugin;
        try {
            String bridgeName = "net.minecraft.world.item.IctEndBrushBridge";
            Class<?> bridge;
            try {
                bridge = Class.forName(bridgeName, false, BrushItem.class.getClassLoader());
            } catch (ClassNotFoundException missing) {
                bridge = new ByteBuddy().subclass(Object.class).name(bridgeName)
                        .defineField("entityLookup", BiFunction.class, Visibility.PUBLIC, Ownership.STATIC, FieldManifestation.VOLATILE)
                        .defineField("soundLookup", Function.class, Visibility.PUBLIC, Ownership.STATIC, FieldManifestation.VOLATILE)
                        .defineMethod("entity", BlockEntity.class, Visibility.PUBLIC, Ownership.STATIC).withParameters(BlockGetter.class, BlockPos.class)
                        .intercept(MethodCall.invoke(BiFunction.class.getMethod("apply", Object.class, Object.class)).onField("entityLookup").withArgument(0, 1).withAssigner(Assigner.DEFAULT, Assigner.Typing.DYNAMIC))
                        .defineMethod("soundBlock", Block.class, Visibility.PUBLIC, Ownership.STATIC).withParameters(BlockBehaviour.BlockStateBase.class)
                        .intercept(MethodCall.invoke(Function.class.getMethod("apply", Object.class)).onField("soundLookup").withArgument(0).withAssigner(Assigner.DEFAULT, Assigner.Typing.DYNAMIC))
                        .make().load(BrushItem.class.getClassLoader(), ClassLoadingStrategy.UsingLookup.of(MethodHandles.privateLookupIn(BrushItem.class, MethodHandles.lookup()))).getLoaded();
            }
            this.entityLookup = bridge.getField("entityLookup");
            this.soundLookup = bridge.getField("soundLookup");
            String adapterName = "net.minecraft.world.level.block.entity.IctEndBrushAdapter";
            Class<?> adapter;
            try {
                adapter = Class.forName(adapterName, false, BrushableBlockEntity.class.getClassLoader());
            } catch (ClassNotFoundException missing) {
                adapter = new ByteBuddy().subclass(BrushableBlockEntity.class).name(adapterName)
                        .defineField("ictBrush", Function.class, Visibility.PUBLIC)
                        .defineMethod("ictBrushCall", boolean.class, Visibility.PUBLIC).withParameters(Object[].class)
                        .intercept(MethodCall.invoke(Function.class.getMethod("apply", Object.class)).onField("ictBrush").withArgument(0).withAssigner(Assigner.DEFAULT, Assigner.Typing.DYNAMIC))
                        .method(named("brush").and(takesArguments(5)))
                        .intercept(MethodCall.invoke(named("ictBrushCall")).withArgumentArray())
                        .make().load(BrushableBlockEntity.class.getClassLoader(), ClassLoadingStrategy.UsingLookup.of(MethodHandles.privateLookupIn(BrushableBlockEntity.class, MethodHandles.lookup()))).getLoaded();
            }
            this.callback = adapter.getField("ictBrush");
            this.adapterConstructor = adapter.getConstructor(BlockPos.class, BlockState.class);
            this.entityLookup.set(null, (BiFunction<Object, Object, Object>) this::entity);
            this.soundLookup.set(null, (Function<Object, Object>) this::soundBlock);
            Instrumentation agent;
            try {
                agent = ByteBuddyAgent.getInstrumentation();
            } catch (IllegalStateException missing) {
                agent = ByteBuddyAgent.install();
            }
            this.instrumentation = agent;
            AtomicReference<Throwable> failure = new AtomicReference<>();
            AtomicInteger applied = new AtomicInteger();
            Method entityMethod = bridge.getMethod("entity", BlockGetter.class, BlockPos.class);
            Method soundMethod = bridge.getMethod("soundBlock", BlockBehaviour.BlockStateBase.class);
            this.transformer = new AgentBuilder.Default()
                    .disableClassFormatChanges()
                    .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                    .with(new AgentBuilder.Listener.Adapter() {
                        @Override
                        public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                            failure.compareAndSet(null, error);
                        }

                        @Override
                        public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic) {
                            applied.incrementAndGet();
                        }
                    })
                    .type(is(BrushItem.class))
                    .transform((builder, type, loader, module, domain) -> builder
                            .visit(MemberSubstitution.strict()
                                    .method(named("getBlockEntity").and(takesArguments(BlockPos.class)).and(returns(BlockEntity.class))).replaceWith(entityMethod)
                                    .method(named("getBlock").and(takesArguments(0)).and(returns(Block.class))).replaceWith(soundMethod)
                                    .on(named("onUseTick").and(takesArguments(4)))))
                    .installOn(this.instrumentation);
            if (failure.get() != null || applied.get() != 1) {
                this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
                this.entityLookup.set(null, VANILLA_ENTITY);
                this.soundLookup.set(null, VANILLA_BLOCK);
                throw new IllegalStateException("Native archaeology brush hook not installed", failure.get());
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native archaeology API changed", error);
        }
    }

    private Object soundBlock(Object state) {
        return this.plugin.isEnabled() && ArchaeologyBehavior.from(BlockStateUtils.getNullableCustomBlockState(state)) != null
                ? this.brushBlock
                : VANILLA_BLOCK.apply(state);
    }

    private Object entity(Object level, Object pos) {
        if (!this.plugin.isEnabled()) {
            return VANILLA_ENTITY.apply(level, pos);
        }
        BlockPos blockPos = (BlockPos) pos;
        int x = blockPos.getX();
        int y = blockPos.getY();
        int z = blockPos.getZ();
        World world = LevelProxy.INSTANCE.getWorld(level);
        if (!world.isChunkLoaded(x >> 4, z >> 4) || !Bukkit.isOwnedByCurrentRegion(world, x >> 4, z >> 4)) {
            return null;
        }
        ImmutableBlockState state = BlockStateUtils.getNullableCustomBlockState(((BlockGetter) level).getBlockState(blockPos));
        if (ArchaeologyBehavior.from(state) == null) {
            return VANILLA_ENTITY.apply(level, pos);
        }
        net.momirealms.craftengine.core.block.entity.BlockEntity storage = BukkitAdaptor.adapt(world).storageWorld().getBlockEntityAtIfLoaded(new net.momirealms.craftengine.core.world.BlockPos(x, y, z), true);
        ArchaeologyController controller = storage == null ? null : storage.controller.get(ArchaeologyController.class, 0);
        return controller == null ? null : controller.adapter(this);
    }

    public Object adapter(Object pos, Function<Object[], Boolean> brush) {
        try {
            Object value = this.adapterConstructor.newInstance(pos, this.brushState);
            this.callback.set(value, brush);
            return value;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create native brush adapter", error);
        }
    }

    @Override
    public void close() {
        boolean reset = this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
        try {
            this.entityLookup.set(null, VANILLA_ENTITY);
            this.soundLookup.set(null, VANILLA_BLOCK);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException(error);
        }
        if (!reset) {
            throw new IllegalStateException("Native archaeology brush reset rejected");
        }
    }
}
