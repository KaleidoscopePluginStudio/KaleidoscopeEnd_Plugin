package ict.minesunshineone.kaleidoscope.worldgen;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.*;
import net.momirealms.craftengine.libraries.bytebuddy.description.method.MethodDescription;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.*;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.Implementation;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.*;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Weaves the exact 26.3 decorate loop and CE wrapper; never calls features from a Bukkit population callback. */
final class NativeFeatureWeave implements AutoCloseable {
    static final String TARGET = "net.minecraft.world.level.chunk.ChunkGenerator";
    static final String CE_TARGET = "net.momirealms.craftengine.bukkit.nms.v26_3.worldgen.InjectedCustomChunkGenerator";
    private static final String SERVER = TARGET.replace('.', '/'), CE = CE_TARGET.replace('.', '/');
    private static final String BRIDGE_CLASS = FeatureDecorationBridge.class.getName();
    private static final String BRIDGE = BRIDGE_CLASS.replace('.', '/');
    private static final String VIEW = "net/momirealms/craftengine/bukkit/world/gen/CraftEngineFeatures";
    private static final String PLACED = "net/minecraft/world/level/levelgen/placement/PlacedFeature";
    private static final String LEVEL = "Lnet/minecraft/world/level/WorldGenLevel;";
    private static final String WRAPPER = "(" + LEVEL + "Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/StructureManager;)V";
    private static final String LOOKUP = "(" + LEVEL + ")L" + VIEW + ";";
    private final Class<?> bridge;
    private final Object token = new Object();

    NativeFeatureWeave(ClassLoader loader, Function<Object, Object[]> resolve, Consumer<Object[]> place) {
        try {
            ClassLoader serverLoader = Class.forName(TARGET).getClassLoader();
            Class.forName(CE_TARGET, true, BukkitCraftEngine.class.getClassLoader());
            synchronized (serverLoader) {
                bridge = link(loader, serverLoader);
            }
            synchronized (bridge) {
                Field registry = bridge.getField("providers");
                var prior = (Object[][]) registry.get(null);
                var next = java.util.Arrays.copyOf(prior, prior.length + 1);
                next[prior.length] = new Object[]{token, resolve, place};
                if (prior.length == 0) bridge.getField("restore").set(null, install());
                registry.set(null, next);
            }
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot link source feature decoration bridge", error); }
    }

    private static Class<?> link(ClassLoader loader, ClassLoader serverLoader) {
        try { return Class.forName(BRIDGE_CLASS, false, serverLoader); }
        catch (ClassNotFoundException missing) {
            var locator = BridgeBytecode.locator(loader);
            return new ByteBuddy().redefine(TypePool.Default.of(locator).describe(BRIDGE_CLASS).resolve(), locator)
                    .make().load(serverLoader, ClassLoadingStrategy.Default.INJECTION).getLoaded();
        }
    }

    private static Runnable install() {
        Instrumentation agent;
        try { agent = ByteBuddyAgent.getInstrumentation(); }
        catch (IllegalStateException absent) { agent = ByteBuddyAgent.install(); }
        var instrumentation = agent;
        var failure = new AtomicReference<Throwable>();
        Set<String> changed = ConcurrentHashMap.newKeySet();
        var transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader l, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }
                    @Override public void onTransformation(TypeDescription type, ClassLoader l, JavaModule module, boolean loaded, DynamicType bytecode) {
                        changed.add(type.getName());
                    }
                }).type(namedOneOf(TARGET, CE_TARGET))
                .transform((builder, type, l, module, domain) -> type.getName().equals(TARGET) ? nativeVisitor(builder) : ceVisitor(builder))
                .installOn(agent);
        if (failure.get() != null || !changed.containsAll(Set.of(TARGET, CE_TARGET))) {
            transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native source feature decoration weaving failed: " + changed, failure.get());
        }
        return () -> {
            if (!transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))
                throw new IllegalStateException("Cannot restore native source decoration hook");
        };
    }

    static DynamicType.Builder<?> nativeVisitor(DynamicType.Builder<?> builder) {
        return builder.visit(new AsmVisitorWrapper.ForDeclaredMethods()
                .method(named("addVanillaDecorations").and(hasDescriptor(WRAPPER)), new StageVisitor())
                .writerFlags(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES));
    }

    static DynamicType.Builder<?> ceVisitor(DynamicType.Builder<?> builder) {
        var match = named("applyBiomeDecoration").and(hasDescriptor(WRAPPER));
        return builder.visit(Advice.to(Capture.class).on(match)).visit(new AsmVisitorWrapper.ForDeclaredMethods()
                .method(match, new WrapperVisitor()).writerFlags(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES));
    }

    public static final class Capture {
        @Advice.OnMethodEnter public static void enter() { FeatureDecorationBridge.begin(); }
        @Advice.OnMethodExit(onThrowable = Throwable.class) public static void exit() { FeatureDecorationBridge.end(); }
    }

    static final class WrapperVisitor implements AsmVisitorWrapper.ForDeclaredMethods.MethodVisitorWrapper {
        @Override public MethodVisitor wrap(TypeDescription type, MethodDescription method, MethodVisitor visitor, Implementation.Context context,
                                            TypePool pool, int writerFlags, int readerFlags) {
            return new MethodVisitor(Opcodes.ASM9, visitor) {
                int saves, nativeCalls, oldLookups, oldPlaces, placedStore = -1;
                boolean findPlacedStore;
                @Override public void visitTypeInsn(int opcode, String type) {
                    super.visitTypeInsn(opcode, type);
                    if (opcode == Opcodes.CHECKCAST && type.equals(PLACED)) findPlacedStore = true;
                }
                @Override public void visitVarInsn(int opcode, int variable) {
                    super.visitVarInsn(opcode, variable);
                    if (findPlacedStore && opcode == Opcodes.ASTORE) { placedStore = variable; findPlacedStore = false; }
                }
                @Override public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean itf) {
                    if (owner.equals("net/momirealms/craftengine/bukkit/world/BukkitWorldManager") && name.equals("handleChunkGenerate")) {
                        if (!descriptor.endsWith(")Ljava/lang/Runnable;")) throw new IllegalStateException("CE capture signature changed");
                        super.visitMethodInsn(opcode, owner, name, descriptor, itf);
                        super.visitInsn(Opcodes.DUP);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "tracked", "(Ljava/lang/Object;)V", false);
                        saves++;
                        return;
                    }
                    if (owner.equals(SERVER) && name.equals("applyBiomeDecoration") && descriptor.equals(WRAPPER)) {
                        if (saves != 1) throw new IllegalStateException("Native decoration was not preceded by CE storage injection");
                        super.visitVarInsn(Opcodes.ALOAD, 0); super.visitVarInsn(Opcodes.ALOAD, 1);
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CE, "getFeatures", LOOKUP, false);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "pin", "(Ljava/lang/Object;)V", false);
                        nativeCalls++;
                    }
                    if (owner.equals(CE) && name.equals("getFeatures") && descriptor.equals(LOOKUP)) {
                        if (nativeCalls != 1) throw new IllegalStateException("CE feature loop moved before native decoration");
                        // Use the very same immutable world/dimension view even if CE reloads during this chunk.
                        super.visitInsn(Opcodes.POP2);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "pinned", "()Ljava/lang/Object;", false);
                        super.visitTypeInsn(Opcodes.CHECKCAST, VIEW);
                        oldLookups++;
                        return;
                    }
                    if (owner.equals(PLACED) && name.equals("place")) {
                        if (oldLookups != 1 || placedStore < 0 || !descriptor.equals("(" + LEVEL + "L" + SERVER
                                + ";Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z")) {
                            throw new IllegalStateException("CE legacy placement stack layout changed");
                        }
                        Label legacy = new Label(), end = new Label();
                        super.visitVarInsn(Opcodes.ALOAD, placedStore);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "skipLegacy", "(Ljava/lang/Object;)Z", false);
                        super.visitJumpInsn(Opcodes.IFEQ, legacy);
                        for (int i = 0; i < 5; i++) super.visitInsn(Opcodes.POP);
                        super.visitInsn(Opcodes.ICONST_0);
                        super.visitJumpInsn(Opcodes.GOTO, end);
                        super.visitLabel(legacy);
                        super.visitMethodInsn(opcode, owner, name, descriptor, itf);
                        super.visitLabel(end);
                        oldPlaces++;
                        return;
                    }
                    super.visitMethodInsn(opcode, owner, name, descriptor, itf);
                }
                @Override public void visitEnd() {
                    if (saves != 1 || nativeCalls != 1 || oldLookups != 1 || oldPlaces != 1)
                        throw new IllegalStateException("Unexpected CE decoration wrapper layout: " + saves + "/" + nativeCalls + "/" + oldLookups + "/" + oldPlaces);
                    super.visitEnd();
                }
            };
        }
    }

    static final class StageVisitor implements AsmVisitorWrapper.ForDeclaredMethods.MethodVisitorWrapper {
        @Override public MethodVisitor wrap(TypeDescription type,MethodDescription method,MethodVisitor visitor,Implementation.Context context,TypePool pool,int writerFlags,int readerFlags) {
            if(!method.getParameters().get(0).getType().asErasure().getName().equals("net.minecraft.world.level.WorldGenLevel"))throw new IllegalStateException("Unexpected decoration world parameter");
            return new MethodVisitor(Opcodes.ASM9,visitor) {
                int origin=-1,features=-1,random=-1,placer=-1,seed=-1,stage=-1,lastVar=-1,lastOpcode=-1,biomes=-1,biomeSets,hooks,seedCalls,featureFields,originCalls,randomConstructors,placerConstructors;
                boolean originStore,seedStore,featureCast,featuresStore,randomStore,placerStore,biomeStore;
                @Override public void visitFieldInsn(int opcode,String owner,String name,String descriptor) {
                    if(opcode==Opcodes.GETFIELD && owner.equals(TARGET.replace('.','/')) && name.equals("featuresPerStep") && descriptor.equals("Ljava/util/function/Supplier;")){featureCast=true;featureFields++;}
                    super.visitFieldInsn(opcode,owner,name,descriptor);
                }
                @Override public void visitTypeInsn(int opcode,String type) {
                    if(featureCast && opcode==Opcodes.CHECKCAST && type.equals("java/util/List")){featuresStore=true;featureCast=false;}
                    super.visitTypeInsn(opcode,type);
                }
                @Override public void visitVarInsn(int opcode,int variable) {
                    if(originStore && opcode==Opcodes.ASTORE){origin=variable;originStore=false;}
                    if(seedStore && opcode==Opcodes.LSTORE){seed=variable;seedStore=false;}
                    if(featuresStore && opcode==Opcodes.ASTORE){features=variable;featuresStore=false;}
                    if(randomStore && opcode==Opcodes.ASTORE){random=variable;randomStore=false;}
                    if(placerStore && opcode==Opcodes.ASTORE){placer=variable;placerStore=false;}
                    if(biomeStore && opcode==Opcodes.ASTORE){biomes=variable;biomeStore=false;}
                    lastVar=variable;lastOpcode=opcode;super.visitVarInsn(opcode,variable);
                }
                @Override public void visitMethodInsn(int opcode,String owner,String name,String descriptor,boolean isInterface) {
                    if(owner.equals("net/minecraft/core/SectionPos") && name.equals("origin") && descriptor.equals("()Lnet/minecraft/core/BlockPos;")){originStore=true;originCalls++;}
                    if(owner.equals("net/minecraft/world/level/levelgen/WorldgenRandom")) {
                        if(name.equals("<init>") && descriptor.equals("(Lnet/minecraft/util/RandomSource;)V")){randomStore=true;randomConstructors++;}
                        if(name.equals("setDecorationSeed") && descriptor.equals("(JII)J") && seed<0)seedStore=true;
                        if(name.equals("setFeatureSeed") && descriptor.equals("(JII)V")) {
                            if(lastOpcode!=Opcodes.ILOAD || stage>=0 && stage!=lastVar)throw new IllegalStateException("Decoration step local changed");
                            stage=lastVar;seedCalls++;
                        }
                    }
                    if(owner.equals("it/unimi/dsi/fastutil/objects/ObjectArraySet") && name.equals("<init>") && descriptor.equals("()V")){biomeStore=true;biomeSets++;}
                    if(owner.equals("net/minecraft/world/level/levelgen/placement/FeaturePlacer") && name.equals("<init>") && descriptor.equals("(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;)V")){placerStore=true;placerConstructors++;}
                    super.visitMethodInsn(opcode,owner,name,descriptor,isInterface);
                }
                @Override public void visitIincInsn(int variable,int increment) {
                    if(variable==stage) {
                        if(increment!=1||origin<0||features<0||seed<0||random<0||placer<0||biomes<0)throw new IllegalStateException("Native decoration loop layout changed");
                        super.visitVarInsn(Opcodes.ALOAD,1);super.visitVarInsn(Opcodes.ALOAD,origin);super.visitVarInsn(Opcodes.ALOAD,features);
                        super.visitVarInsn(Opcodes.ALOAD,random);super.visitVarInsn(Opcodes.ALOAD,placer);super.visitVarInsn(Opcodes.LLOAD,seed);super.visitVarInsn(Opcodes.ILOAD,stage);super.visitVarInsn(Opcodes.ALOAD,biomes);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,BRIDGE,"decorate","(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;JILjava/util/Set;)V",false);hooks++;
                    }
                    super.visitIincInsn(variable,increment);
                }
                @Override public void visitEnd() {
                    if(hooks!=1||seedCalls!=2||featureFields!=1||originCalls!=1||randomConstructors!=1||placerConstructors!=1||biomeSets!=1)throw new IllegalStateException("Unexpected native decoration layout: "+hooks+"/"+seedCalls+"/"+featureFields+"/"+originCalls+"/"+randomConstructors+"/"+placerConstructors+"/"+biomeSets);
                    super.visitEnd();
                }
            };
        }
    }
    @Override public void close() {
        synchronized (bridge) {
            try {
                Field registry = bridge.getField("providers");
                var prior = (Object[][]) registry.get(null);
                int index = 0;
                while (index < prior.length && prior[index][0] != token) index++;
                if (index == prior.length) return;
                var next = new Object[prior.length - 1][];
                System.arraycopy(prior, 0, next, 0, index);
                System.arraycopy(prior, index + 1, next, index, next.length - index);
                registry.set(null, next);
                if (next.length == 0) {
                    Field restore = bridge.getField("restore");
                    ((Runnable) restore.get(null)).run();
                    restore.set(null, null);
                }
            } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        }
    }
}
