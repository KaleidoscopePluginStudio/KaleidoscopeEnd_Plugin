package ict.minesunshineone.kaleidoscope.worldgen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/** Server-loader boundary: only JDK types. A CE feature view and its provider plans are pinned per wrapper call. */
public final class FeatureDecorationBridge {
    // Mutated under the server-loaded bridge's class monitor. Published arrays are never modified.
    public static volatile Object[][] providers = new Object[0][];
    public static Runnable restore;
    private static final ThreadLocal<ArrayDeque<Object[]>> CONTEXT = new ThreadLocal<>();

    private FeatureDecorationBridge() {}

    public static void begin() {
        var stack = CONTEXT.get();
        if (stack == null) { stack = new ArrayDeque<>(); CONTEXT.set(stack); }
        stack.addLast(new Object[3]); // View, tracked storage, list of pinned callback/plan pairs.
    }

    public static void tracked(Object save) { CONTEXT.get().getLast()[1] = save instanceof Runnable; }

    @SuppressWarnings("unchecked")
    public static void pin(Object view) {
        var frame = CONTEXT.get().getLast();
        frame[0] = view;
        if (view == null) return;
        ArrayList<Object[]> plans = null;
        for (var provider : providers) {
            var resolved = ((Function<Object, Object[]>) provider[1]).apply(view);
            if (resolved == null) continue;
            if (plans == null) plans = new ArrayList<>();
            plans.add(new Object[]{provider[2], resolved});
        }
        frame[2] = plans;
    }

    public static Object pinned() { return CONTEXT.get().getLast()[0]; }

    @SuppressWarnings("unchecked")
    public static boolean skipLegacy(Object placed) {
        var plans = (List<Object[]>) CONTEXT.get().getLast()[2];
        if (plans != null) for (var plan : plans)
            for (Object entry : (Object[]) ((Object[]) plan[1])[0]) if (entry == placed) return true;
        return false;
    }

    public static void end() {
        var stack = CONTEXT.get();
        if (stack != null) {
            stack.removeLast();
            if (stack.isEmpty()) CONTEXT.remove();
        }
    }

    @SuppressWarnings("unchecked")
    public static void decorate(Object level, Object origin, List<?> features, Object random, Object placer,
                                long seed, int stage, Set<?> biomes) {
        var stack = CONTEXT.get();
        if (stack == null) return;
        var frame = stack.getLast();
        var plans = (List<Object[]>) frame[2];
        if (plans == null || !Boolean.TRUE.equals(frame[1])) return;
        for (var plan : plans)
            ((Consumer<Object[]>) plan[0]).accept(new Object[]{level, origin, features, random, placer, seed, stage, biomes, plan[1]});
    }
}
