package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
import net.kaleidoscope.lib.hook.BridgeBytecode;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.material.FluidState;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.plugin.injector.WorldStorageInjector;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.AsmVisitorWrapper;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Type;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** 26.3's native jigsaw placement phase. Standalone until the matching geometry and loot can be enabled together. */
public final class VillageKitchenPlacement implements AutoCloseable {
    private static final String POOL = SinglePoolElement.class.getName();
    private static final String TEMPLATE = StructureTemplate.class.getName();
    private static final String LIQUID = LiquidBlockContainer.class.getName();
    private static final String BRIDGE = VillageKitchenNativePhase.class.getName().replace('.', '/');
    private static final String STYLE_PREFIX = "kaleidoscopecookery:village/houses/";
    private static final Map<String, Integer> COUNTS = Map.of(
            STYLE_PREFIX + "plains_kitchen", 7, STYLE_PREFIX + "snowy_kitchen", 10, STYLE_PREFIX + "savanna_kitchen", 13,
            STYLE_PREFIX + "desert_kitchen", 1, STYLE_PREFIX + "taiga_kitchen", 10);

    private static final Field ELEMENT_TEMPLATE = findElementTemplate();

    public record Marker(int x, int y, int z, int level) {
        public Marker {
            if (level < 1 || level > 8 || x < 0 || x > 63 || y < 0 || y > 63 || z < 0 || z > 63) {
                throw new IllegalArgumentException("invalid source kitchen marker");
            }
        }

        Cell cell() {
            return new Cell(this.x, this.y, this.z);
        }
    }

    private record Cell(int x, int y, int z) { }

    private final Instrumentation agent;
    private final VillageKitchenStates states;
    private final Map<String, Map<Cell, Integer>> layouts;
    private final Field callback;
    private final ResettableClassFileTransformer transformer;
    private boolean closed;

    private static Field findElementTemplate() {
        try {
            Field field = SinglePoolElement.class.getDeclaredField("template");
            if (!field.trySetAccessible()) {
                throw new IllegalStateException("Cannot access SinglePoolElement.template");
            }
            return field;
        } catch (NoSuchFieldException error) {
            throw new IllegalStateException("SinglePoolElement.template missing", error);
        }
    }

    /** Layouts are the verified local coordinates of the five source templates, before the crop rule. */
    public VillageKitchenPlacement(Instrumentation agent, Map<String, List<Marker>> sourceLayouts) {
        this.agent = Objects.requireNonNull(agent);
        this.layouts = pin(sourceLayouts);
        this.states = VillageKitchenStates.bind(CraftEngineBlocks::byId);
        try {
            Method poolPlace = SinglePoolElement.class.getMethod("place",
                    StructureTemplateManager.class, WorldGenLevel.class, StructureManager.class, ChunkGenerator.class,
                    BlockPos.class, BlockPos.class, Rotation.class, BoundingBox.class, RandomSource.class,
                    LiquidSettings.class, boolean.class);
            Method templatePlace = StructureTemplate.class.getMethod("placeInWorld",
                    ServerLevelAccessor.class, BlockPos.class, BlockPos.class, StructurePlaceSettings.class,
                    RandomSource.class, int.class);
            Method placeLiquid = LiquidBlockContainer.class.getMethod("placeLiquid",
                    LevelAccessor.class, BlockPos.class, BlockState.class, FluidState.class);

            ClassLoader server = SinglePoolElement.class.getClassLoader();
            synchronized (server) {
                Class<?> bridge = link(server);
                this.callback = bridge.getField("append");
                if (this.callback.get(null) != null) {
                    throw new IllegalStateException("Village kitchen placement is already bound");
                }
                MethodHandle placeHandle = MethodHandles.publicLookup().unreflect(templatePlace).asType(MethodType.methodType(boolean.class,
                        Object.class, Object.class, Object.class, Object.class, Object.class, Object.class, int.class));
                bridge.getField("nativePlace").set(null, placeHandle);
                MethodHandle liquidHandle = MethodHandles.publicLookup().unreflect(placeLiquid).asType(MethodType.methodType(boolean.class,
                        Object.class, Object.class, Object.class, Object.class, Object.class));
                bridge.getField("nativePlaceLiquid").set(null, liquidHandle);
                this.transformer = this.weave(poolPlace, templatePlace, placeLiquid);
                this.callback.set(null, (BiFunction<Object, Object, Object[]>) this::append);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind the 26.3 kitchen processor", error);
        }
    }

    private static Map<String, Map<Cell, Integer>> pin(Map<String, List<Marker>> source) {
        if (!source.keySet().equals(COUNTS.keySet())) {
            throw new IllegalArgumentException("expected five exact kitchen templates");
        }
        Map<String, Map<Cell, Integer>> layouts = new HashMap<>();
        source.forEach((id, list) -> {
            Map<Cell, Integer> positions = new HashMap<>();
            for (Marker marker : list) {
                if (positions.put(marker.cell(), marker.level()) != null) {
                    throw new IllegalArgumentException("duplicate village marker in " + id);
                }
            }
            if (positions.size() != COUNTS.get(id) || positions.values().stream().filter(n -> n <= 2).count() != 1) {
                throw new IllegalArgumentException("unexpected source layout for " + id);
            }
            layouts.put(id, Map.copyOf(positions));
        });
        return Map.copyOf(layouts);
    }

    private static Class<?> link(ClassLoader server) throws ClassNotFoundException {
        String name = VillageKitchenNativePhase.class.getName();
        try {
            return Class.forName(name, false, server);
        } catch (ClassNotFoundException absent) {
            var bytes = BridgeBytecode.locator(VillageKitchenPlacement.class.getClassLoader());
            return new ByteBuddy().redefine(TypePool.Default.of(bytes).describe(name).resolve(), bytes)
                    .make().load(server, ClassLoadingStrategy.Default.INJECTION).getLoaded();
        }
    }

    private ResettableClassFileTransformer weave(Method poolPlace, Method templatePlace, Method placeLiquid) {
        AtomicReference<Throwable> error = new AtomicReference<>();
        Set<String> applied = ConcurrentHashMap.newKeySet();
        Set<String> targets = Set.of(POOL, TEMPLATE);
        ClassLoader serverLoader = SinglePoolElement.class.getClassLoader();
        var poolSignature = named("place").and(takesArguments(poolPlace.getParameterTypes())).and(returns(boolean.class));
        var templateSignature = named("placeInWorld").and(takesArguments(templatePlace.getParameterTypes())).and(returns(boolean.class));
        String placeDescriptor = Type.getMethodDescriptor(templatePlace);
        String liquidDescriptor = Type.getMethodDescriptor(placeLiquid);
        ResettableClassFileTransformer handle = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable failure) {
                        if (targets.contains(name) && loader == serverLoader) {
                            error.compareAndSet(null, failure);
                        }
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType bytes) {
                        if (targets.contains(type.getName()) && loader == serverLoader) {
                            applied.add(type.getName());
                        }
                    }
                }).type(namedOneOf(POOL, TEMPLATE)).transform((builder, type, loader, module, domain) -> {
                    AsmVisitorWrapper.ForDeclaredMethods methods = new AsmVisitorWrapper.ForDeclaredMethods().writerFlags(ClassWriter.COMPUTE_MAXS);
                    return builder.visit(type.getName().equals(POOL)
                            ? methods.method(poolSignature, (t, m, base, ctx, types, w, r) -> wrap(base, placeDescriptor))
                            : methods.method(templateSignature, (t, m, base, ctx, types, w, r) -> maskLiquidCalls(base, liquidDescriptor)));
                }).installOn(this.agent);
        if (!applied.containsAll(targets) || error.get() != null) {
            handle.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            throw new IllegalStateException("Native kitchen placement hook incomplete", error.get());
        }
        return handle;
    }

    private static MethodVisitor wrap(MethodVisitor downstream, String placeDescriptor) {
        return new MethodVisitor(Opcodes.ASM9, downstream) {
            int replacements;

            @Override
            public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                if (opcode == Opcodes.INVOKEVIRTUAL && owner.equals(TEMPLATE.replace('.', '/')) && name.equals("placeInWorld")
                        && descriptor.equals(placeDescriptor)) {
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    String object = "Ljava/lang/Object;";
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "place", "(" + object.repeat(6) + "I" + object + ")Z", false);
                    this.replacements++;
                } else {
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                }
            }

            @Override
            public void visitEnd() {
                if (this.replacements != 1) {
                    throw new IllegalStateException("Native jigsaw placement call layout changed: " + this.replacements);
                }
                super.visitEnd();
            }
        };
    }

    private static MethodVisitor maskLiquidCalls(MethodVisitor downstream, String liquidDescriptor) {
        return new MethodVisitor(Opcodes.ASM9, downstream) {
            int replacements;

            @Override
            public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                if (opcode == Opcodes.INVOKEINTERFACE && owner.equals(LIQUID.replace('.', '/'))
                        && name.equals("placeLiquid") && descriptor.equals(liquidDescriptor)) {
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "placeLiquid", "(" + "Ljava/lang/Object;".repeat(6) + ")Z", false);
                    this.replacements++;
                } else {
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                }
            }

            @Override
            public void visitEnd() {
                if (this.replacements != 2) {
                    throw new IllegalStateException("Native template liquid call layout changed: " + this.replacements);
                }
                super.visitEnd();
            }
        };
    }

    @SuppressWarnings("unchecked")
    private Object[] append(Object element, Object rawSettings) {
        Either<Identifier, StructureTemplate> either;
        try {
            either = (Either<Identifier, StructureTemplate>) ELEMENT_TEMPLATE.get(element);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot read native template ID", error);
        }
        Optional<Identifier> left = either.left();
        if (left.isEmpty()) {
            return null;
        }
        String id = left.get().toString();
        Map<Cell, Integer> layout = this.layouts.get(id);
        if (layout == null) {
            return null;
        }
        StructurePlaceSettings settings = (StructurePlaceSettings) rawSettings;
        Object[] dry = new Object[]{null, new HashSet<BlockPos>()};
        StructureProcessor processor = new StructureProcessor() {
            @Override
            public MapCodec<? extends StructureProcessor> codec() {
                throw new IllegalStateException("Transient village processor cannot be serialized");
            }

            @Override
            public List<StructureTemplate.StructureBlockInfo> finalizeProcessing(
                    ServerLevelAccessor accessor,
                    BlockPos origin,
                    BlockPos pivot,
                    List<StructureTemplate.StructureBlockInfo> source,
                    List<StructureTemplate.StructureBlockInfo> result,
                    StructurePlaceSettings placeSettings) {
                return VillageKitchenPlacement.this.finalizeKitchen(id, layout, dry, accessor, origin, source, result, placeSettings);
            }

            @Override
            public String toString() {
                return "KaleidoscopeKitchenPlacement[" + id + "]";
            }
        };
        settings.addProcessor(processor);
        return new Object[]{(Runnable) () -> settings.popProcessor(processor), dry};
    }

    @SuppressWarnings("unchecked")
    private List<StructureTemplate.StructureBlockInfo> finalizeKitchen(
            String id,
            Map<Cell, Integer> layout,
            Object[] dry,
            ServerLevelAccessor accessor,
            BlockPos origin,
            List<StructureTemplate.StructureBlockInfo> source,
            List<StructureTemplate.StructureBlockInfo> result,
            StructurePlaceSettings settings) {
        if (!(accessor instanceof WorldGenRegion region)) {
            return result;
        }
        BoundingBox bounds = settings.getBoundingBox();
        if (bounds == null || settings.getMirror() != Mirror.NONE) {
            throw new IllegalStateException("Unexpected native placement settings for " + id);
        }

        // 26.3 may clip the native processor's input list before the finalizers run. Validate only this
        // slice, but compute its expected coordinates from the pinned full layout, never from observed lights.
        Map<BlockPos, Integer> needed = new HashMap<>();
        Map<Cell, Integer> sourceExpected = new HashMap<>();
        layout.forEach((local, original) -> {
            BlockPos at = StructureTemplate.calculateRelativePosition(settings, new BlockPos(local.x(), local.y(), local.z())).offset(origin);
            if (bounds.isInside(at)) {
                if (needed.put(at, original) != null) {
                    throw new IllegalStateException("Duplicate clipped kitchen marker in " + id);
                }
                sourceExpected.put(local, original);
            }
        });
        if (needed.isEmpty()) {
            return result;
        }
        if (dry[0] != null && dry[0] != region) {
            throw new IllegalStateException("Multiple native accessors in one kitchen placement");
        }
        dry[0] = region;
        for (StructureTemplate.StructureBlockInfo info : source) {
            BlockPos local = info.pos();
            Integer original = sourceExpected.remove(new Cell(local.getX(), local.getY(), local.getZ()));
            if (original == null) {
                continue;
            }
            if (dryLevel(info.state()) != original || info.nbt() != null) {
                throw new IllegalStateException("Source kitchen marker changed in " + id + " at " + local);
            }
        }
        if (!sourceExpected.isEmpty()) {
            throw new IllegalStateException("Missing clipped source kitchen markers in " + id + ": " + sourceExpected.keySet());
        }
        ChunkPos center = region.getCenter();
        int cx = center.x();
        int cz = center.z();
        ChunkAccess chunk = region.getChunk(cx, cz);
        List<StructureTemplate.StructureBlockInfo> blocks = new ArrayList<>(result.size());
        Set<BlockPos> replaced = new HashSet<>();
        Set<BlockPos> dryPositions = (Set<BlockPos>) dry[1];
        for (StructureTemplate.StructureBlockInfo info : result) {
            BlockPos at = info.pos();
            Integer original = needed.remove(at);
            if (original == null) {
                if (replaced.contains(at)) {
                    throw new IllegalStateException("Duplicate processed kitchen marker in " + id + " at " + at);
                }
                blocks.add(info);
                continue;
            }
            replaced.add(at);
            if ((at.getX() >> 4) != cx || (at.getZ() >> 4) != cz
                    || !WorldStorageInjector.isSectionInjected(chunk.getSection(chunk.getSectionIndex(at.getY())))) {
                throw new IllegalStateException("No owned CE generation section for " + id + " at " + at);
            }
            int level = dryLevel(info.state());
            if ((level != original && (original != 3 || (level != 4 && level != 5))) || info.nbt() != null) {
                throw new IllegalStateException("Processed kitchen marker changed in " + id + " at " + at);
            }
            // Feed the unturned CE state: native StructureTemplate mirrors/rotates this list afterwards.
            BlockState state = (BlockState) this.states.resolve(id, VillageKitchenStates.Turn.NONE, level).customBlockState().minecraftState();
            dryPositions.add(at);
            blocks.add(new StructureTemplate.StructureBlockInfo(at, state, null));
        }
        if (!needed.isEmpty()) {
            throw new IllegalStateException("Native crop chain omitted markers from " + id + ": " + needed.keySet());
        }
        return blocks;
    }

    private static int dryLevel(BlockState state) {
        return state.getBlock() == Blocks.LIGHT && Boolean.FALSE.equals(state.getValue(LightBlock.WATERLOGGED))
                ? state.getValue(LightBlock.LEVEL)
                : -1;
    }

    @Override
    public void close() {
        synchronized (SinglePoolElement.class.getClassLoader()) {
            if (this.closed) {
                return;
            }
            try {
                this.callback.set(null, null);
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot detach village placement callback", error);
            }
            this.closed = true;
            if (!this.transformer.reset(this.agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                throw new IllegalStateException("Native kitchen placement reset rejected");
            }
        }
    }
}
