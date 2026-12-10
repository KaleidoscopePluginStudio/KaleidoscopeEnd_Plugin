package ict.minesunshineone.end.compat;

import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.item.BucketItem;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Only reached when native empty-bucket air use is permitted by the server. */
final class DragonBreathBucketHook implements AutoCloseable {
    public static final String KEY_BREATH_BUCKET = "kaleidoscope_end:breath_bucket";

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final BiFunction<Object, Object, Object> callback;

    DragonBreathBucketHook(BiFunction<Object, Object, Object> callback) {
        this.serverLoader = BucketItem.class.getClassLoader();
        this.callback = callback;
        NativeHookInstaller.bind(this.serverLoader, KEY_BREATH_BUCKET, callback);

        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger applied = new AtomicInteger();
        this.transformer = new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        applied.incrementAndGet();
                    }
                })
                .type(named("net.minecraft.world.item.BucketItem"))
                .transform((builder, type, loader, module, domain) -> builder.visit(
                        Advice.to(Use.class).on(named("use").and(takesArguments(3)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.get() != 1) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            NativeHookInstaller.unbind(this.serverLoader, KEY_BREATH_BUCKET, callback);
            throw new IllegalStateException("Native dragon-breath bucket hook not installed", failure.get());
        }
    }

    @Override
    public void close() {
        NativeHookInstaller.unbind(this.serverLoader, KEY_BREATH_BUCKET, this.callback);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native dragon-breath bucket reset rejected");
        }
    }

    public static final class Use {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Object enter(@Advice.Argument(1) Object player, @Advice.Argument(2) Object hand) {
            Object callback = NativeHookRegistry.get(KEY_BREATH_BUCKET);
            return callback instanceof BiFunction collect ? collect.apply(player, hand) : null;
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object result,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object returned) {
            if (result != null) {
                returned = result;
            }
        }
    }
}
