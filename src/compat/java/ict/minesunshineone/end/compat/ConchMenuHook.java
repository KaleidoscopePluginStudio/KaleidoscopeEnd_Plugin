package ict.minesunshineone.end.compat;

import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

import java.util.List;
import java.util.function.BiFunction;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.returns;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Multi-version (1.21.1-26.3) EnchantmentMenu.getEnchantmentList hook via NativeHookRegistry slot. */
final class ConchMenuHook implements AutoCloseable {
    public static final String KEY_CONCH = "kaleidoscope_end:conch";

    private final NativeHookInstaller.SlottedHook hook;

    ConchMenuHook(BiFunction<Object, Object[], Object> callback) {
        this.hook = NativeHookInstaller.installSlotted(
                EnchantmentMenu.class.getClassLoader(),
                KEY_CONCH,
                callback,
                named("net.minecraft.world.inventory.EnchantmentMenu"),
                1,
                slot -> (builder, type, loader, module, domain) -> builder.visit(
                        NativeHookInstaller.adviceForSlot(EnchantList.class, slot)
                                .on(named("getEnchantmentList").and(takesArguments(4)).and(returns(List.class)))));
    }

    @Override
    public void close() {
        this.hook.close();
    }

    public static final class EnchantList {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object menu, @Advice.AllArguments Object[] args,
                                @Advice.Return(readOnly = false) List result,
                                @NativeHookInstaller.HookSlot int slot) {
            if ((NativeHookRegistry.activeMask & (1L << slot)) == 0L || result == null || result.isEmpty()) {
                return;
            }
            Object callback = NativeHookRegistry.getSlot(slot);
            if (callback instanceof BiFunction modify) {
                result = (List) modify.apply(menu, new Object[]{args[0], args[1], args[2], args[3], result});
            }
        }
    }
}
