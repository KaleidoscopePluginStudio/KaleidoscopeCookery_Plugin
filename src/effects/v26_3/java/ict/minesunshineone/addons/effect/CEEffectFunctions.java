package ict.minesunshineone.addons.effect;

import java.lang.reflect.Method;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.plugin.config.ConfigConstants;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.context.CommonConditions;
import net.momirealms.craftengine.core.plugin.context.CommonConditionType;
import net.momirealms.craftengine.core.plugin.context.CommonFunctionType;
import net.momirealms.craftengine.core.plugin.context.Condition;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.PlayerOptionalContext;
import net.momirealms.craftengine.core.plugin.context.SimpleContext;
import net.momirealms.craftengine.core.plugin.context.function.AbstractConditionalFunction;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.number.NumberProvider;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.plugin.context.selector.PlayerSelector;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.registry.Registries;
import net.momirealms.craftengine.core.registry.WritableRegistry;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.ResourceKey;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** CE function factories also provide a shared ABI between the independent addon JARs. */
public final class CEEffectFunctions {
    private record FactoryAccess(Method owner, Method category) { }
    private record PluginAccess(Method apply, Method active, Method remove) { }

    private static final ClassValue<FactoryAccess> FACTORY_ACCESS = new ClassValue<>() {
        @Override
        protected FactoryAccess computeValue(Class<?> type) {
            return new FactoryAccess(findMethod(type, "binaryOwner"), findMethod(type, "binaryEffectCategory"));
        }
    };

    private static final ClassValue<PluginAccess> PLUGIN_ACCESS = new ClassValue<>() {
        @Override
        protected PluginAccess computeValue(Class<?> type) {
            return new PluginAccess(
                    findMethod(type, "ictBinaryEffectApply"),
                    findMethod(type, "ictBinaryEffectActive"),
                    findMethod(type, "ictBinaryEffectRemove"));
        }
    };

    private CEEffectFunctions() { }

    private static Method findMethod(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    public static boolean registered(String id) {
        CommonFunctionType<?> type = BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id));
        if (type == null) {
            return false;
        }
        Object factory = type.factory();
        Method ownerMethod = FACTORY_ACCESS.get(factory.getClass()).owner();
        if (ownerMethod == null) {
            return true;
        }
        try {
            String owner = (String) ownerMethod.invoke(factory);
            return callback(owner, PluginAccess::apply) instanceof BiFunction<?, ?, ?>;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot resolve custom effect provider", error);
        }
    }

    @SuppressWarnings("unchecked")
    public static void register(LivingEffects effects) {
        for (String id : effects.supportedIds()) {
            if (BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id)) != null) {
                continue;
            }
            String owner = effects.ownerName();
            Key key = Key.of(id);
            CommonFunctionType<Apply> type = new CommonFunctionType<>(key, new Factory(owner, id, effects.category(id)));
            ((WritableRegistry<CommonFunctionType<? extends Function<Context>>>) BuiltInRegistries.COMMON_FUNCTION_TYPE)
                    .register(ResourceKey.create(Registries.COMMON_FUNCTION_TYPE.location(), key), type);
            CommonConditions.register(key, section -> new Condition<Context>() {
                @Override
                public boolean test(Context context) {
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
        for (CommonFunctionType<?> type : BuiltInRegistries.COMMON_FUNCTION_TYPE) {
            Object factory = type.factory();
            Method categoryMethod = FACTORY_ACCESS.get(factory.getClass()).category();
            if (categoryMethod == null) {
                continue;
            }
            try {
                if (!"beneficial".equals(categoryMethod.invoke(factory))) {
                    continue;
                }
                String id = BuiltInRegistries.COMMON_FUNCTION_TYPE.getKey(type).asString();
                if (registered(id)) {
                    ids.add(id);
                }
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Cannot read custom effect category", error);
            }
        }
        return Set.copyOf(ids);
    }

    public static boolean apply(LivingEntity player, String id, int ticks, int amplifier) {
        if (!registered(id)) {
            return false;
        }
        CommonFunctionType<?> type = BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id));
        if (type == null) {
            return false;
        }
        Function<Context> function = type.factory().create(ConfigSection.ofRoot(Map.of("duration", ticks, "amplifier", amplifier)));
        function.run(context(player));
        return true;
    }

    @SuppressWarnings("unchecked")
    public static void removeHarmful(LivingEntity actor, String id) {
        CommonFunctionType<?> type = BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id));
        if (type == null) {
            return;
        }
        Object factory = type.factory();
        FactoryAccess access = FACTORY_ACCESS.get(factory.getClass());
        if (access.category() == null || access.owner() == null) {
            return;
        }
        try {
            if (!"harmful".equals(access.category().invoke(factory))) {
                return;
            }
            String owner = (String) access.owner().invoke(factory);
            Object handler = callbackOptional(owner, PluginAccess::remove);
            if (handler instanceof BiConsumer<?, ?>) {
                ((BiConsumer<LivingEntity, String>) handler).accept(actor, id);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot remove declared harmful food effect " + id, error);
        }
    }

    private static Object callback(String owner, java.util.function.Function<PluginAccess, Method> selector) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin(owner);
        if (plugin == null || !plugin.isEnabled()) {
            return null;
        }
        Method method = selector.apply(PLUGIN_ACCESS.get(plugin.getClass()));
        if (method == null) {
            throw new IllegalStateException("Missing effect provider callback on " + owner);
        }
        try {
            return method.invoke(plugin);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot call effect provider " + owner, error);
        }
    }

    private static Object callbackOptional(String owner, java.util.function.Function<PluginAccess, Method> selector) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin(owner);
        if (plugin == null || !plugin.isEnabled()) {
            return null;
        }
        Method method = selector.apply(PLUGIN_ACCESS.get(plugin.getClass()));
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(plugin);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot call effect provider " + owner, error);
        }
    }

    @SuppressWarnings("unchecked")
    public static boolean activeOwner(String owner, LivingEntity target, String id) {
        Object handler = callback(owner, PluginAccess::active);
        return handler instanceof BiFunction<?, ?, ?> && ((BiFunction<LivingEntity, String, Boolean>) handler).apply(target, id);
    }

    @SuppressWarnings("unchecked")
    private static void applyOwner(String owner, LivingEntity target, String id, int ticks, int amplifier) {
        Object handler = callback(owner, PluginAccess::apply);
        if (handler instanceof BiFunction<?, ?, ?>) {
            ((BiFunction<LivingEntity, Map<String, Object>, Boolean>) handler).apply(target, Map.of("id", id, "duration", ticks, "amplifier", amplifier));
        }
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
            this.owner = owner;
            this.id = id;
            this.duration = duration;
            this.amplifier = amplifier;
            this.selector = selector;
        }

        @Override
        protected void runInternal(Context context) {
            int ticks = this.duration.getInt(context);
            int level = this.amplifier.getInt(context);
            if (this.selector == null) {
                DirectContextParameters.getOptionalLivingEntity(context).ifPresent(target ->
                        applyOwner(this.owner, (LivingEntity) target.platformEntity(), this.id, ticks, level));
            } else {
                for (net.momirealms.craftengine.core.entity.player.Player target : this.selector.get(context)) {
                    applyOwner(this.owner, (Player) target.platformPlayer(), this.id, ticks, level);
                }
            }
        }
    }

    public static final class Factory extends AbstractConditionalFunction.AbstractFactory<Context, Apply> {
        private final String owner;
        private final String id;
        private final String category;

        Factory(String owner, String id, String category) {
            super(CommonConditions::fromConfig);
            this.owner = owner;
            this.id = id;
            this.category = category;
        }

        public String binaryOwner() {
            return this.owner;
        }

        public String binaryEffectCategory() {
            return this.category;
        }

        @Override
        public Apply create(ConfigSection section) {
            return new Apply(this.getPredicates(section), this.owner, this.id, section.getNumber("duration", ConfigConstants.CONSTANT_TWENTY),
                    section.getNumber("amplifier", ConfigConstants.CONSTANT_ZERO), this.getPlayerSelector(section));
        }
    }
}
