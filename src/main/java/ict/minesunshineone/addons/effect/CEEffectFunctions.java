package ict.minesunshineone.addons.effect;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.ConfigConstants;
import net.momirealms.craftengine.core.plugin.context.*;
import net.momirealms.craftengine.core.plugin.context.function.*;
import net.momirealms.craftengine.core.plugin.context.number.NumberProvider;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.plugin.context.selector.PlayerSelector;
import net.momirealms.craftengine.core.registry.*;
import net.momirealms.craftengine.core.util.*;
import org.bukkit.entity.Player;
import org.bukkit.entity.LivingEntity;
import java.util.*;
import java.util.function.BiFunction;
import org.bukkit.Bukkit;

/** CE function factories also provide a shared ABI between the independent addon JARs. */
public final class CEEffectFunctions {
    private CEEffectFunctions() { }
    public static boolean registered(String id) {
        var type = BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id)); if (type == null) return false;
        try {
            String owner = (String) type.factory().getClass().getMethod("binaryOwner").invoke(type.factory());
            return callback(owner, "ictBinaryEffectApply") instanceof BiFunction<?, ?, ?>;
        } catch (NoSuchMethodException legacyProvider) { return true; }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot resolve custom effect provider", error); }
    }

    @SuppressWarnings("unchecked")
    public static void register(LivingEffects effects) {
        for (String id : effects.supportedIds()) {
            if (BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id)) != null) continue;
            String owner = effects.ownerName();
            Key key = Key.of(id);
            CommonFunctionType<Apply> type = new CommonFunctionType<>(key, new Factory(owner, id, effects.category(id)));
            ((WritableRegistry<CommonFunctionType<? extends Function<Context>>>) BuiltInRegistries.COMMON_FUNCTION_TYPE)
                    .register(ResourceKey.create(Registries.COMMON_FUNCTION_TYPE.location(), key), type);
            CommonConditions.register(key, section -> new Condition<Context>() {
                @Override public boolean test(Context context) {
                    return DirectContextParameters.getOptionalLivingEntity(context)
                            .map(target -> activeOwner(owner, (LivingEntity) target.platformEntity(), id)).orElse(false);
                }
            });
        }
    }

    public static boolean active(LivingEntity player, String id) {
        CommonConditionType<?> type = BuiltInRegistries.COMMON_CONDITION_TYPE.getValue(Key.of(id));
        return type != null && type.factory().create(ConfigSection.ofRoot(Map.of()))
                .test(context(player));
    }
    public static Set<String> beneficialIds() {
        Set<String> ids = new TreeSet<>();
        for (var type : BuiltInRegistries.COMMON_FUNCTION_TYPE) {
            try {
                if (!"beneficial".equals(type.factory().getClass().getMethod("binaryEffectCategory").invoke(type.factory()))) continue;
                String id = BuiltInRegistries.COMMON_FUNCTION_TYPE.getKey(type).asString();
                if (registered(id)) ids.add(id);
            } catch (NoSuchMethodException noCategory) { /* An arbitrary CE function is not a potion effect. */ }
            catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot read custom effect category", error); }
        }
        return Set.copyOf(ids);
    }

    public static boolean apply(LivingEntity player, String id, int ticks, int amplifier) {
        if (!registered(id)) return false;
        CommonFunctionType<?> type = BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id));
        if (type == null) return false;
        Function<Context> function = type.factory().create(ConfigSection.ofRoot(Map.of("duration", ticks, "amplifier", amplifier)));
        function.run(context(player));
        return true;
    }
    @SuppressWarnings("unchecked")
    public static void removeHarmful(LivingEntity actor, String id) {
        var type = BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id));
        if (type == null) return;
        try {
            var factory = type.factory();
            if (!"harmful".equals(factory.getClass().getMethod("binaryEffectCategory").invoke(factory))) return;
            String owner = (String) factory.getClass().getMethod("binaryOwner").invoke(factory);
            var provider = Bukkit.getPluginManager().getPlugin(owner);
            if (provider == null || !provider.isEnabled()) return;
            Object handler = provider.getClass().getMethod("ictBinaryEffectRemove").invoke(provider);
            if (handler instanceof java.util.function.BiConsumer<?, ?>)
                ((java.util.function.BiConsumer<LivingEntity, String>) handler).accept(actor, id);
        } catch (NoSuchMethodException unknownProvider) { /* Arbitrary CE functions are not known removable effects. */ }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot remove declared harmful food effect " + id, error); }
    }
    private static Object callback(String owner, String method) {
        var plugin = Bukkit.getPluginManager().getPlugin(owner); if (plugin == null || !plugin.isEnabled()) return null;
        try { return plugin.getClass().getMethod(method).invoke(plugin); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot call effect provider " + owner, error); }
    }
    @SuppressWarnings("unchecked")
    public static boolean activeOwner(String owner, LivingEntity target, String id) {
        Object handler = callback(owner, "ictBinaryEffectActive");
        return handler instanceof BiFunction<?, ?, ?> && ((BiFunction<LivingEntity, String, Boolean>) handler).apply(target, id);
    }
    @SuppressWarnings("unchecked")
    private static void applyOwner(String owner, LivingEntity target, String id, int ticks, int amplifier) {
        Object handler = callback(owner, "ictBinaryEffectApply");
        if (handler instanceof BiFunction<?, ?, ?>) ((BiFunction<LivingEntity, Map<String, Object>, Boolean>) handler).apply(target, Map.of("id", id, "duration", ticks, "amplifier", amplifier));
    }

    private static Context context(LivingEntity entity) {
        return entity instanceof Player player ? PlayerOptionalContext.of(BukkitAdaptor.adapt(player))
                : SimpleContext.of(ContextHolder.builder(DirectContextParameters.ENTITY, BukkitAdaptor.adapt(entity)).build());
    }

    private static final class Apply extends AbstractConditionalFunction<Context> {
        private final String owner;
        private final String id;
        private final NumberProvider duration;
        private final NumberProvider amplifier;
        private final PlayerSelector<Context> selector;
        Apply(List<Condition<Context>> conditions, String owner, String id, NumberProvider duration, NumberProvider amplifier, PlayerSelector<Context> selector) {
            super(conditions);
            this.owner = owner; this.id = id; this.duration = duration; this.amplifier = amplifier; this.selector = selector;
        }
        @Override protected void runInternal(Context context) {
            int ticks = duration.getInt(context), level = amplifier.getInt(context);
            if (selector == null) DirectContextParameters.getOptionalLivingEntity(context).ifPresent(target ->
                    applyOwner(owner, (LivingEntity) target.platformEntity(), id, ticks, level));
            else for (net.momirealms.craftengine.core.entity.player.Player target : selector.get(context)) {
                applyOwner(owner, (Player) target.platformPlayer(), id, ticks, level);
            }
        }
    }

    public static final class Factory extends AbstractConditionalFunction.AbstractFactory<Context, Apply> {
        private final String owner;
        private final String id;
        private final String category;
        Factory(String owner, String id, String category) { super(CommonConditions::fromConfig); this.owner = owner; this.id = id; this.category = category; }
        public String binaryOwner() { return owner; }
        public String binaryEffectCategory() { return category; }
        public Apply create(ConfigSection section) {
            return new Apply(getPredicates(section), owner, id, section.getNumber("duration", ConfigConstants.CONSTANT_TWENTY),
                    section.getNumber("amplifier", ConfigConstants.CONSTANT_ZERO), getPlayerSelector(section));
        }
    }
}
