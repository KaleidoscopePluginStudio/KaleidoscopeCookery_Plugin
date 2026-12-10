package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import com.mojang.datafixers.util.Either;
import com.mojang.datafixers.util.Pair;
import net.kaleidoscope.lib.hook.BridgeBytecode;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.pools.ListPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.method.MethodDescription;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatcher;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Adds the five source pieces to the actual installed house pools without replacing their resources or registry values. */
public final class VillageKitchenPools implements AutoCloseable {
    public static final List<String> STYLES = List.of("plains", "snowy", "savanna", "desert", "taiga");
    public static final String PROCESSORS = "kaleidoscopecookery:village_kitchen_crop_markers";
    public static final int WEIGHT = 4;
    private static final String POOL = StructureTemplatePool.class.getName();

    private static final Field RAW_TEMPLATES = field(StructureTemplatePool.class, "rawTemplates");
    private static final Field SINGLE_TEMPLATE = field(SinglePoolElement.class, "template");
    private static final Field LIST_ELEMENTS = field(ListPoolElement.class, "elements");

    private final Instrumentation agent;
    private final List<Method> methods;
    private final Field redirects;
    private final ResettableClassFileTransformer transformer;
    private boolean closed;

    public static String houseId(String style) {
        return "minecraft:village/" + checkStyle(style) + "/houses";
    }

    public static String kitchenId(String style) {
        return "kaleidoscopecookery:village/houses/" + checkStyle(style) + "_kitchen";
    }

    private static String checkStyle(String style) {
        if (!STYLES.contains(Objects.requireNonNull(style))) {
            throw new IllegalArgumentException("Unexpected village style " + style);
        }
        return style;
    }

    private static Field field(Class<?> clazz, String name) {
        try {
            Field f = clazz.getDeclaredField(name);
            if (!f.trySetAccessible()) {
                throw new IllegalStateException("Cannot access " + clazz.getName() + "." + name);
            }
            return f;
        } catch (NoSuchFieldException error) {
            throw new IllegalStateException("Missing field " + clazz.getName() + "." + name, error);
        }
    }

    /** Call only after the complementary placement and loot bindings have been prepared and verified. */
    public VillageKitchenPools(Instrumentation agent, Map<String, ?> activeHouses, Object processorHolder) {
        this.agent = Objects.requireNonNull(agent);
        try {
            this.methods = List.of(
                    StructureTemplatePool.class.getMethod("size"),
                    StructureTemplatePool.class.getMethod("getMaxSize", StructureTemplateManager.class),
                    StructureTemplatePool.class.getMethod("getRandomTemplate", RandomSource.class),
                    StructureTemplatePool.class.getMethod("getShuffledTemplates", RandomSource.class));
            Map<String, MethodHandle> calls = new HashMap<>();
            for (Method method : this.methods) {
                MethodType adapter = method.getParameterCount() == 0
                        ? MethodType.methodType(Object.class, Object.class)
                        : MethodType.methodType(Object.class, Object.class, Object.class);
                calls.put(method.getName(), MethodHandles.publicLookup().unreflect(method).asType(adapter));
            }
            Map<Object, Object> planned = compose(activeHouses, processorHolder);
            ClassLoader loader = StructureTemplatePool.class.getClassLoader();
            synchronized (loader) {
                Class<?> server = link(loader);
                this.redirects = server.getField("redirects");
                if (!((Map<?, ?>) this.redirects.get(null)).isEmpty()) {
                    throw new IllegalStateException("Village kitchen pools are already bound");
                }
                server.getField("calls").set(null, Map.copyOf(calls));
                this.transformer = this.weave();
                this.redirects.set(null, planned);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind 26.3 Jigsaw house pool overlay", error);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> compose(Map<String, ?> houses, Object rawProcessors) throws IllegalAccessException {
        if (!houses.keySet().equals(Set.copyOf(STYLES))) {
            throw new IllegalArgumentException("Expected five live village house pools");
        }
        if (!(rawProcessors instanceof Holder<?> rawHolder)) {
            throw new IllegalArgumentException("Wrong village crop processor holder");
        }
        Holder<StructureProcessorList> processors = (Holder<StructureProcessorList>) rawHolder;
        ResourceKey<StructureProcessorList> key = processors.unwrapKey()
                .orElseThrow(() -> new IllegalArgumentException("Village processor is not a registered holder"));
        if (!PROCESSORS.equals(key.identifier().toString()) || processors.value() == null) {
            throw new IllegalArgumentException("Wrong village crop processor ID");
        }
        Map<Object, Object> plan = new IdentityHashMap<>();
        Set<String> reserved = new HashSet<>();
        for (String style : STYLES) {
            reserved.add(kitchenId(style));
        }
        for (String style : STYLES) {
            Object rawBase = houses.get(style);
            if (!(rawBase instanceof StructureTemplatePool base) || base.getClass() != StructureTemplatePool.class || plan.containsKey(base)) {
                throw new IllegalArgumentException("Repeated or invalid native pool: " + style);
            }
            List<Pair<StructurePoolElement, Integer>> entries = (List<Pair<StructurePoolElement, Integer>>) RAW_TEMPLATES.get(base);
            Set<Object> checked = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Pair<StructurePoolElement, Integer> row : entries) {
                if (row.getSecond() < 1) {
                    throw new IllegalArgumentException("Invalid existing village pool weight");
                }
                rejectReserved(row.getFirst(), reserved, checked);
            }
            Function<StructureTemplatePool.Projection, ? extends StructurePoolElement> make = StructurePoolElement.legacy(kitchenId(style), processors);
            List<Pair<StructurePoolElement, Integer>> combined = new ArrayList<>(entries.size() + 1);
            combined.addAll(entries);
            combined.add(Pair.of(make.apply(StructureTemplatePool.Projection.RIGID), WEIGHT));
            Holder<StructureTemplatePool> existingFallback = base.getFallback();
            StructureTemplatePool shadow = new StructureTemplatePool(existingFallback, List.copyOf(combined));
            if (shadow.getFallback() != existingFallback) {
                throw new IllegalStateException("Native clone changed the existing fallback holder");
            }
            plan.put(base, shadow);
        }
        return Collections.unmodifiableMap(plan);
    }

    @SuppressWarnings("unchecked")
    private static void rejectReserved(Object element, Set<String> ids, Set<Object> checked) throws IllegalAccessException {
        if (!checked.add(element)) {
            return;
        }
        if (element instanceof SinglePoolElement) {
            Either<Identifier, StructureTemplate> either = (Either<Identifier, StructureTemplate>) SINGLE_TEMPLATE.get(element);
            Optional<Identifier> loc = either.left();
            if (loc.isPresent() && ids.contains(loc.get().toString())) {
                throw new IllegalArgumentException("Kitchen already exists in the installed house pool: " + loc.get());
            }
        } else if (element instanceof ListPoolElement) {
            for (Object child : (List<?>) LIST_ELEMENTS.get(element)) {
                rejectReserved(child, ids, checked);
            }
        }
    }

    private static Class<?> link(ClassLoader loader) throws ClassNotFoundException {
        String name = VillageKitchenPoolNative.class.getName();
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException absent) {
            var files = BridgeBytecode.locator(VillageKitchenPools.class.getClassLoader());
            return new ByteBuddy().redefine(TypePool.Default.of(files).describe(name).resolve(), files)
                    .make().load(loader, ClassLoadingStrategy.Default.INJECTION).getLoaded();
        }
    }

    private ResettableClassFileTransformer weave() {
        AtomicBoolean observed = new AtomicBoolean();
        AtomicReference<Throwable> error = new AtomicReference<>();
        ElementMatcher.Junction<MethodDescription> match = none();
        for (Method call : this.methods) {
            match = match.or(named(call.getName()).and(takesArguments(call.getParameterTypes())).and(returns(call.getReturnType())));
        }
        ElementMatcher.Junction<MethodDescription> targetMethods = match;
        ClassLoader targetLoader = StructureTemplatePool.class.getClassLoader();
        ResettableClassFileTransformer installed = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String n, ClassLoader l, JavaModule m, boolean loaded, Throwable cause) {
                        if (n.equals(POOL) && l == targetLoader) {
                            error.compareAndSet(null, cause);
                        }
                    }

                    @Override
                    public void onTransformation(TypeDescription t, ClassLoader l, JavaModule m, boolean loaded, DynamicType result) {
                        if (t.getName().equals(POOL) && l == targetLoader) {
                            observed.set(true);
                        }
                    }
                }).type(named(POOL)).transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(NativeRedirect.class).on(targetMethods)))
                .installOn(this.agent);
        if (!observed.get() || error.get() != null) {
            installed.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native village kitchen pool wrapper failed", error.get());
        }
        return installed;
    }

    public static final class NativeRedirect {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static Object entry(@Advice.This Object base) {
            return VillageKitchenPoolNative.redirect(base);
        }

        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object shadow, @Advice.Origin("#m") String method,
                                @Advice.AllArguments Object[] args,
                                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result) throws Throwable {
            if (shadow != null) {
                result = VillageKitchenPoolNative.invoke(shadow, method, args);
            }
        }
    }

    @Override
    public void close() {
        synchronized (StructureTemplatePool.class.getClassLoader()) {
            if (this.closed) {
                return;
            }
            try {
                this.redirects.set(null, Map.of());
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot retire village pool identity view", error);
            }
            this.closed = true;
            if (!this.transformer.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                throw new IllegalStateException("Native village pool reset rejected");
            }
        }
    }
}
