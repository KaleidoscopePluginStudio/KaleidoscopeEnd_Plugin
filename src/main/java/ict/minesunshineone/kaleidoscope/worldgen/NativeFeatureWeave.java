package ict.minesunshineone.kaleidoscope.worldgen;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.world.gen.CraftEngineFeatures;
import net.momirealms.craftengine.core.world.chunk.ChunkGenerationStage;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.asm.AsmVisitorWrapper;
import net.momirealms.craftengine.libraries.bytebuddy.description.method.MethodDescription;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.Implementation;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Label;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.hasDescriptor;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Weaves the exact 26.3 decorate loop and CE 26.11 wrapper; never calls features from a Bukkit population callback. */
final class NativeFeatureWeave implements AutoCloseable {
    static final String TARGET = "net.minecraft.world.level.chunk.ChunkGenerator";
    static final String CE_TARGET = "net.momirealms.craftengine.bukkit.world.gen.InjectedCustomChunkGenerator";
    private static final String BRIDGE_CLASS = FeatureDecorationBridge.class.getName();
    private static final String BRIDGE = BRIDGE_CLASS.replace('.', '/');
    private static final String CONDITIONAL_FEATURE = "net/momirealms/craftengine/bukkit/world/gen/ConditionalFeature";
    private static final String PLACED_FEATURE_PROXY = "net/momirealms/craftengine/proxy/minecraft/world/level/levelgen/placement/PlacedFeatureProxy";
    private static final String PLACE_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String LEVEL = "Lnet/minecraft/world/level/WorldGenLevel;";
    private static final String WRAPPER = "(" + LEVEL + "Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/StructureManager;)V";
    private final Class<?> bridge;
    private final Object token = new Object();

    NativeFeatureWeave(ClassLoader loader, Function<Object, Object[]> resolve, Consumer<Object[]> place) {
        try {
            ClassLoader serverLoader = ChunkGenerator.class.getClassLoader();
            Class<?> ceClass = Class.forName(CE_TARGET, true, BukkitCraftEngine.class.getClassLoader());
            ceClass.getDeclaredMethod("beginStage", Object.class, ChunkGenerationStage.class);
            Method featuresMethod = ceClass.getDeclaredMethod("features", Object.class);
            featuresMethod.setAccessible(true);
            ceClass.getDeclaredMethod("placeFeatures", CraftEngineFeatures.class, Object.class, Object.class, Object.class);
            ceClass.getDeclaredMethod("finishDecoration", Object.class, Object.class, Object.class, Runnable.class);
            synchronized (serverLoader) {
                this.bridge = link(loader, serverLoader);
            }
            synchronized (this.bridge) {
                Field registry = this.bridge.getField("providers");
                Object[][] prior = (Object[][]) registry.get(null);
                Object[][] next = Arrays.copyOf(prior, prior.length + 1);
                next[prior.length] = new Object[]{this.token, resolve, place};
                if (prior.length == 0) {
                    Field methodField = this.bridge.getField("featuresMethod");
                    methodField.set(null, featuresMethod);
                    try {
                        this.bridge.getField("restore").set(null, install());
                    } catch (RuntimeException | Error failure) {
                        methodField.set(null, null);
                        throw failure;
                    }
                }
                registry.set(null, next);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot link source feature decoration bridge", error);
        }
    }

    private static Class<?> link(ClassLoader loader, ClassLoader serverLoader) {
        try {
            return Class.forName(BRIDGE_CLASS, false, serverLoader);
        } catch (ClassNotFoundException missing) {
            ClassFileLocator locator = BridgeBytecode.locator(loader);
            return new ByteBuddy()
                    .redefine(TypePool.Default.of(locator).describe(BRIDGE_CLASS).resolve(), locator)
                    .make()
                    .load(serverLoader, ClassLoadingStrategy.Default.INJECTION)
                    .getLoaded();
        }
    }

    private static Runnable install() {
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException absent) {
            agent = ByteBuddyAgent.install();
        }
        Instrumentation instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> changed = ConcurrentHashMap.newKeySet();
        ResettableClassFileTransformer transformer = new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader l, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader l, JavaModule module, boolean loaded, DynamicType bytecode) {
                        changed.add(type.getName());
                    }
                })
                .type(namedOneOf(TARGET, CE_TARGET))
                .transform((builder, type, l, module, domain) -> type.getName().equals(TARGET) ? nativeVisitor(builder) : ceVisitor(builder))
                .installOn(agent);
        if (failure.get() != null || !changed.containsAll(Set.of(TARGET, CE_TARGET))) {
            transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native source feature decoration weaving failed: " + changed, failure.get());
        }
        return () -> {
            if (!transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                throw new IllegalStateException("Cannot restore native source decoration hook");
            }
        };
    }

    static DynamicType.Builder<?> nativeVisitor(DynamicType.Builder<?> builder) {
        return builder
                .visit(Advice.to(ApplyDecorationAdvice.class).on(named("applyBiomeDecoration").and(hasDescriptor(WRAPPER))))
                .visit(new AsmVisitorWrapper.ForDeclaredMethods()
                        .method(named("addVanillaDecorations").and(hasDescriptor(WRAPPER)), new StageVisitor())
                        .writerFlags(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES));
    }

    static DynamicType.Builder<?> ceVisitor(DynamicType.Builder<?> builder) {
        return builder
                .visit(Advice.to(BeginStageAdvice.class).on(named("beginStage").and(takesArguments(2))))
                .visit(Advice.to(FeaturesAdvice.class).on(named("features").and(takesArguments(1))))
                .visit(Advice.to(FinishDecorationAdvice.class).on(named("finishDecoration").and(takesArguments(4))))
                .visit(new AsmVisitorWrapper.ForDeclaredMethods()
                        .method(named("placeFeatures").and(takesArguments(4)), new PlaceFeaturesVisitor())
                        .writerFlags(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES));
    }

    public static final class BeginStageAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object logic,
                                @Advice.Argument(1) Object stage,
                                @Advice.Return Object save) {
            if (stage instanceof Enum<?> value && "FEATURE".equals(value.name())) {
                FeatureDecorationBridge.begin(logic, save);
            }
        }
    }

    public static final class FeaturesAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter() {
            return FeatureDecorationBridge.isPinned();
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter boolean skipped,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result) {
            if (skipped) {
                result = FeatureDecorationBridge.pinned();
            }
        }
    }

    public static final class FinishDecorationAdvice {
        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit() {
            FeatureDecorationBridge.end();
        }
    }

    public static final class ApplyDecorationAdvice {
        @Advice.OnMethodEnter
        public static boolean enter(@Advice.Argument(0) Object level) {
            return FeatureDecorationBridge.ensurePinned(level);
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter boolean entered, @Advice.Thrown Throwable thrown) {
            if (entered && thrown != null) {
                FeatureDecorationBridge.end();
            }
        }
    }

    static final class PlaceFeaturesVisitor implements AsmVisitorWrapper.ForDeclaredMethods.MethodVisitorWrapper {
        @Override
        public MethodVisitor wrap(TypeDescription type, MethodDescription method, MethodVisitor visitor,
                                  Implementation.Context context, TypePool pool, int writerFlags, int readerFlags) {
            return new MethodVisitor(Opcodes.ASM9, visitor) {
                int featureGets;
                int placeCalls;

                @Override
                public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                    super.visitFieldInsn(opcode, owner, name, descriptor);
                    if (opcode == Opcodes.GETFIELD
                            && owner.equals(CONDITIONAL_FEATURE)
                            && name.equals("feature")
                            && descriptor.equals("Ljava/lang/Object;")) {
                        super.visitInsn(Opcodes.DUP);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "markFeature", "(Ljava/lang/Object;)V", false);
                        this.featureGets++;
                    }
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean itf) {
                    if (opcode == Opcodes.INVOKEINTERFACE
                            && owner.equals(PLACED_FEATURE_PROXY)
                            && name.equals("place")
                            && descriptor.equals(PLACE_DESCRIPTOR)) {
                        Label legacy = new Label();
                        Label end = new Label();
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "shouldSkip", "()Z", false);
                        super.visitJumpInsn(Opcodes.IFEQ, legacy);
                        // Pop receiver (PlacedFeatureProxy.INSTANCE) + 5 arguments (feature, level, generator, random, origin).
                        for (int i = 0; i < 6; i++) {
                            super.visitInsn(Opcodes.POP);
                        }
                        super.visitInsn(Opcodes.ICONST_0);
                        super.visitJumpInsn(Opcodes.GOTO, end);
                        super.visitLabel(legacy);
                        super.visitMethodInsn(opcode, owner, name, descriptor, itf);
                        super.visitLabel(end);
                        this.placeCalls++;
                        return;
                    }
                    super.visitMethodInsn(opcode, owner, name, descriptor, itf);
                }

                @Override
                public void visitEnd() {
                    if (this.featureGets != 1 || this.placeCalls != 1) {
                        throw new IllegalStateException("Unexpected CE placeFeatures layout: " + this.featureGets + "/" + this.placeCalls);
                    }
                    super.visitEnd();
                }
            };
        }
    }

    static final class StageVisitor implements AsmVisitorWrapper.ForDeclaredMethods.MethodVisitorWrapper {
        @Override
        public MethodVisitor wrap(TypeDescription type, MethodDescription method, MethodVisitor visitor,
                                  Implementation.Context context, TypePool pool, int writerFlags, int readerFlags) {
            if (!method.getParameters().get(0).getType().asErasure().getName().equals("net.minecraft.world.level.WorldGenLevel")) {
                throw new IllegalStateException("Unexpected decoration world parameter");
            }
            return new MethodVisitor(Opcodes.ASM9, visitor) {
                int origin = -1, features = -1, random = -1, placer = -1, seed = -1, stage = -1, lastVar = -1, lastOpcode = -1, biomes = -1;
                int biomeSets, hooks, seedCalls, featureFields, originCalls, randomConstructors, placerConstructors;
                boolean originStore, seedStore, featureCast, featuresStore, randomStore, placerStore, biomeStore;

                @Override
                public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                    if (opcode == Opcodes.GETFIELD && owner.equals(TARGET.replace('.', '/')) && name.equals("featuresPerStep") && descriptor.equals("Ljava/util/function/Supplier;")) {
                        this.featureCast = true;
                        this.featureFields++;
                    }
                    super.visitFieldInsn(opcode, owner, name, descriptor);
                }

                @Override
                public void visitTypeInsn(int opcode, String type) {
                    if (this.featureCast && opcode == Opcodes.CHECKCAST && type.equals("java/util/List")) {
                        this.featuresStore = true;
                        this.featureCast = false;
                    }
                    super.visitTypeInsn(opcode, type);
                }

                @Override
                public void visitVarInsn(int opcode, int variable) {
                    if (this.originStore && opcode == Opcodes.ASTORE) {
                        this.origin = variable;
                        this.originStore = false;
                    }
                    if (this.seedStore && opcode == Opcodes.LSTORE) {
                        this.seed = variable;
                        this.seedStore = false;
                    }
                    if (this.featuresStore && opcode == Opcodes.ASTORE) {
                        this.features = variable;
                        this.featuresStore = false;
                    }
                    if (this.randomStore && opcode == Opcodes.ASTORE) {
                        this.random = variable;
                        this.randomStore = false;
                    }
                    if (this.placerStore && opcode == Opcodes.ASTORE) {
                        this.placer = variable;
                        this.placerStore = false;
                    }
                    if (this.biomeStore && opcode == Opcodes.ASTORE) {
                        this.biomes = variable;
                        this.biomeStore = false;
                    }
                    this.lastVar = variable;
                    this.lastOpcode = opcode;
                    super.visitVarInsn(opcode, variable);
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                    if (owner.equals("net/minecraft/core/SectionPos") && name.equals("origin") && descriptor.equals("()Lnet/minecraft/core/BlockPos;")) {
                        this.originStore = true;
                        this.originCalls++;
                    }
                    if (owner.equals("net/minecraft/world/level/levelgen/WorldgenRandom")) {
                        if (name.equals("<init>") && descriptor.equals("(Lnet/minecraft/util/RandomSource;)V")) {
                            this.randomStore = true;
                            this.randomConstructors++;
                        }
                        if (name.equals("setDecorationSeed") && descriptor.equals("(JII)J") && this.seed < 0) {
                            this.seedStore = true;
                        }
                        if (name.equals("setFeatureSeed") && descriptor.equals("(JII)V")) {
                            if (this.lastOpcode != Opcodes.ILOAD || (this.stage >= 0 && this.stage != this.lastVar)) {
                                throw new IllegalStateException("Decoration step local changed");
                            }
                            this.stage = this.lastVar;
                            this.seedCalls++;
                        }
                    }
                    if (owner.equals("it/unimi/dsi/fastutil/objects/ObjectArraySet") && name.equals("<init>") && descriptor.equals("()V")) {
                        this.biomeStore = true;
                        this.biomeSets++;
                    }
                    if (owner.equals("net/minecraft/world/level/levelgen/placement/FeaturePlacer") && name.equals("<init>") && descriptor.equals("(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;)V")) {
                        this.placerStore = true;
                        this.placerConstructors++;
                    }
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                }

                @Override
                public void visitIincInsn(int variable, int increment) {
                    if (variable == this.stage) {
                        if (increment != 1 || this.origin < 0 || this.features < 0 || this.seed < 0 || this.random < 0 || this.placer < 0 || this.biomes < 0) {
                            throw new IllegalStateException("Native decoration loop layout changed");
                        }
                        super.visitVarInsn(Opcodes.ALOAD, 1);
                        super.visitVarInsn(Opcodes.ALOAD, this.origin);
                        super.visitVarInsn(Opcodes.ALOAD, this.features);
                        super.visitVarInsn(Opcodes.ALOAD, this.random);
                        super.visitVarInsn(Opcodes.ALOAD, this.placer);
                        super.visitVarInsn(Opcodes.LLOAD, this.seed);
                        super.visitVarInsn(Opcodes.ILOAD, this.stage);
                        super.visitVarInsn(Opcodes.ALOAD, this.biomes);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "decorate", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;JILjava/util/Set;)V", false);
                        this.hooks++;
                    }
                    super.visitIincInsn(variable, increment);
                }

                @Override
                public void visitEnd() {
                    if (this.hooks != 1 || this.seedCalls != 2 || this.featureFields != 1 || this.originCalls != 1 || this.randomConstructors != 1 || this.placerConstructors != 1 || this.biomeSets != 1) {
                        throw new IllegalStateException("Unexpected native decoration layout: " + this.hooks + "/" + this.seedCalls + "/" + this.featureFields + "/" + this.originCalls + "/" + this.randomConstructors + "/" + this.placerConstructors + "/" + this.biomeSets);
                    }
                    super.visitEnd();
                }
            };
        }
    }

    @Override
    public void close() {
        synchronized (this.bridge) {
            try {
                Field registry = this.bridge.getField("providers");
                Object[][] prior = (Object[][]) registry.get(null);
                int index = 0;
                while (index < prior.length && prior[index][0] != this.token) {
                    index++;
                }
                if (index == prior.length) {
                    return;
                }
                Object[][] next = new Object[prior.length - 1][];
                System.arraycopy(prior, 0, next, 0, index);
                System.arraycopy(prior, index + 1, next, index, next.length - index);
                registry.set(null, next);
                if (next.length == 0) {
                    Field restore = this.bridge.getField("restore");
                    ((Runnable) restore.get(null)).run();
                    restore.set(null, null);
                    this.bridge.getField("featuresMethod").set(null, null);
                }
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        }
    }
}
