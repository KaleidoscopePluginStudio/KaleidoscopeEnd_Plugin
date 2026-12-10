package ict.minesunshineone.end.compat;

import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.returns;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Multi-version (1.21.1-26.3) EnchantmentMenu.getEnchantmentList hook via NativeHookRegistry. */
final class ConchMenuHook implements AutoCloseable {
    public static final String KEY_CONCH = "kaleidoscope_end:conch";

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final BiFunction<Object, Object[], Object> callback;

    ConchMenuHook(BiFunction<Object, Object[], Object> callback) {
        this.serverLoader = EnchantmentMenu.class.getClassLoader();
        this.callback = callback;
        NativeHookInstaller.bind(this.serverLoader, KEY_CONCH, callback);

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
                .type(named("net.minecraft.world.inventory.EnchantmentMenu"))
                .transform((builder, type, loader, module, domain) -> builder.visit(
                        Advice.to(EnchantList.class).on(named("getEnchantmentList").and(takesArguments(4)).and(returns(List.class)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.get() != 1) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            NativeHookInstaller.unbind(this.serverLoader, KEY_CONCH, callback);
            throw new IllegalStateException("Native conch menu hook not installed", failure.get());
        }
    }

    @Override
    public void close() {
        NativeHookInstaller.unbind(this.serverLoader, KEY_CONCH, this.callback);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Native conch menu reset rejected");
        }
    }

    public static final class EnchantList {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object menu, @Advice.AllArguments Object[] args, @Advice.Return(readOnly = false) List result) {
            Object callback = NativeHookRegistry.get(KEY_CONCH);
            if (callback instanceof BiFunction modify) {
                result = (List) modify.apply(menu, new Object[]{args[0], args[1], args[2], args[3], result});
            }
        }
    }
}
