package net.kaleidoscope.lib.world.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import net.kaleidoscope.lib.compat.EntityClassResolver;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.world.gen.CraftEngineFeatures;
import net.momirealms.craftengine.core.world.chunk.ChunkGenerationStage;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.asm.AsmVisitorWrapper;
import net.momirealms.craftengine.libraries.bytebuddy.description.method.MethodDescription;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.Implementation;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Label;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.hasDescriptor;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) decorator weaver supporting both MC 26.3 addVanillaDecorations/FeaturePlacer
 * and MC 1.21.1-26.1 applyBiomeDecoration/ChunkGenerator, paired with CE 26.11 InjectedCustomChunkGenerator.
 */
public final class NativeFeatureWeave implements AutoCloseable {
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
            boolean hasVanillaSplit = hasAddVanillaDecorations(ChunkGenerator.class);
            boolean hasFeaturePlacer = EntityClassResolver.resolveOptional(
                    "net.minecraft.world.level.levelgen.placement.FeaturePlacer") != null;
            this.bridge = NativeHookInstaller.injectClass(serverLoader, FeatureDecorationBridge.class);
            synchronized (this.bridge) {
                Field registry = this.bridge.getField("providers");
                Object[][] prior = (Object[][]) registry.get(null);
                Object[][] priorCallbacks = (Object[][]) this.bridge.getField("stageCallbacks").get(null);
                Object[][] next = Arrays.copyOf(prior, prior.length + 1);
                next[prior.length] = new Object[] {this.token, resolve, place};
                if (prior.length == 0 && priorCallbacks.length == 0) {
                    Field methodField = this.bridge.getField("featuresMethod");
                    methodField.set(null, featuresMethod);
                    try {
                        this.bridge.getField("restore").set(null, install(hasVanillaSplit, hasFeaturePlacer));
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

    /**
     * Registers a stage-filtered callback invoked during ChunkGenerator biome decoration
     * with {@code new Object[] {level, origin, features, random, placer, seed, stage, captured}},
     * sharing the single ref-counted ChunkGenerator / InjectedCustomChunkGenerator ASM hook.
     */
    public static AutoCloseable registerStageCallback(int stage, Consumer<Object[]> callback) {
        if (callback == null) {
            throw new IllegalArgumentException("Stage callback cannot be null");
        }
        try {
            ClassLoader serverLoader = ChunkGenerator.class.getClassLoader();
            Class<?> ceClass = Class.forName(CE_TARGET, true, BukkitCraftEngine.class.getClassLoader());
            ceClass.getDeclaredMethod("beginStage", Object.class, ChunkGenerationStage.class);
            Method featuresMethod = ceClass.getDeclaredMethod("features", Object.class);
            featuresMethod.setAccessible(true);
            ceClass.getDeclaredMethod("placeFeatures", CraftEngineFeatures.class, Object.class, Object.class, Object.class);
            ceClass.getDeclaredMethod("finishDecoration", Object.class, Object.class, Object.class, Runnable.class);
            boolean hasVanillaSplit = hasAddVanillaDecorations(ChunkGenerator.class);
            boolean hasFeaturePlacer = EntityClassResolver.resolveOptional(
                    "net.minecraft.world.level.levelgen.placement.FeaturePlacer") != null;
            Class<?> bridge = NativeHookInstaller.injectClass(serverLoader, FeatureDecorationBridge.class);
            Object token = new Object();
            synchronized (bridge) {
                Field callbacksField = bridge.getField("stageCallbacks");
                Object[][] priorCallbacks = (Object[][]) callbacksField.get(null);
                Object[][] priorProviders = (Object[][]) bridge.getField("providers").get(null);
                Object[][] next = Arrays.copyOf(priorCallbacks, priorCallbacks.length + 1);
                next[priorCallbacks.length] = new Object[] {token, Integer.valueOf(stage), callback};
                if (priorProviders.length == 0 && priorCallbacks.length == 0) {
                    Field methodField = bridge.getField("featuresMethod");
                    methodField.set(null, featuresMethod);
                    try {
                        bridge.getField("restore").set(null, install(hasVanillaSplit, hasFeaturePlacer));
                    } catch (RuntimeException | Error failure) {
                        methodField.set(null, null);
                        throw failure;
                    }
                }
                callbacksField.set(null, next);
            }
            return () -> {
                synchronized (bridge) {
                    try {
                        Field callbacksField = bridge.getField("stageCallbacks");
                        Object[][] prior = (Object[][]) callbacksField.get(null);
                        int index = 0;
                        while (index < prior.length && prior[index][0] != token) {
                            index++;
                        }
                        if (index == prior.length) {
                            return;
                        }
                        Object[][] next = new Object[prior.length - 1][];
                        System.arraycopy(prior, 0, next, 0, index);
                        System.arraycopy(prior, index + 1, next, index, next.length - index);
                        callbacksField.set(null, next);
                        Object[][] remainingProviders = (Object[][]) bridge.getField("providers").get(null);
                        if (next.length == 0 && remainingProviders.length == 0) {
                            Field restore = bridge.getField("restore");
                            ((Runnable) restore.get(null)).run();
                            restore.set(null, null);
                            bridge.getField("featuresMethod").set(null, null);
                        }
                    } catch (ReflectiveOperationException error) {
                        throw new IllegalStateException(error);
                    }
                }
            };
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot register feature decoration stage callback", error);
        }
    }

    private static boolean hasAddVanillaDecorations(Class<?> generatorClass) {
        for (Method method : generatorClass.getDeclaredMethods()) {
            if ("addVanillaDecorations".equals(method.getName()) && method.getParameterCount() == 3) {
                return true;
            }
        }
        return false;
    }

    private static Runnable install(boolean hasVanillaSplit, boolean hasFeaturePlacer) {
        NativeHookInstaller.InstalledHook installed = NativeHookInstaller.retransform(
                "Native source feature decoration",
                Set.of(TARGET, CE_TARGET),
                (builder, type, l, module, domain) ->
                        TARGET.equals(type.getName()) ? nativeVisitor(builder, hasVanillaSplit, hasFeaturePlacer) : ceVisitor(builder));
        return installed::close;
    }

    static DynamicType.Builder<?> nativeVisitor(DynamicType.Builder<?> builder, boolean hasVanillaSplit, boolean hasFeaturePlacer) {
        String loopMethod = hasVanillaSplit ? "addVanillaDecorations" : "applyBiomeDecoration";
        return builder
                .visit(Advice.to(ApplyDecorationAdvice.class).on(named("applyBiomeDecoration").and(hasDescriptor(WRAPPER))))
                .visit(new AsmVisitorWrapper.ForDeclaredMethods()
                        .method(named(loopMethod).and(hasDescriptor(WRAPPER)), new StageVisitor(hasFeaturePlacer))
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
                            && CONDITIONAL_FEATURE.equals(owner)
                            && "feature".equals(name)
                            && "Ljava/lang/Object;".equals(descriptor)) {
                        super.visitInsn(Opcodes.DUP);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "markFeature", "(Ljava/lang/Object;)V", false);
                        this.featureGets++;
                    }
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean itf) {
                    if (opcode == Opcodes.INVOKEINTERFACE
                            && PLACED_FEATURE_PROXY.equals(owner)
                            && "place".equals(name)
                            && PLACE_DESCRIPTOR.equals(descriptor)) {
                        Label legacy = new Label();
                        Label end = new Label();
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "shouldSkip", "()Z", false);
                        super.visitJumpInsn(Opcodes.IFEQ, legacy);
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
        private final boolean expectFeaturePlacer;

        StageVisitor(boolean expectFeaturePlacer) {
            this.expectFeaturePlacer = expectFeaturePlacer;
        }

        @Override
        public MethodVisitor wrap(TypeDescription type, MethodDescription method, MethodVisitor visitor,
                                  Implementation.Context context, TypePool pool, int writerFlags, int readerFlags) {
            if (!"net.minecraft.world.level.WorldGenLevel".equals(method.getParameters().get(0).getType().asErasure().getName())) {
                throw new IllegalStateException("Unexpected decoration world parameter");
            }
            boolean usePlacer = this.expectFeaturePlacer;
            return new MethodVisitor(Opcodes.ASM9, visitor) {
                int origin = -1;
                int features = -1;
                int random = -1;
                int placer = -1;
                int seed = -1;
                int stage = -1;
                int lastVar = -1;
                int lastOpcode = -1;
                int biomes = -1;
                int biomeSets;
                int hooks;
                int seedCalls;
                int featureFields;
                int originCalls;
                int randomConstructors;
                int placerConstructors;
                boolean originStore;
                boolean seedStore;
                boolean featureCast;
                boolean featuresStore;
                boolean randomStore;
                boolean placerStore;
                boolean biomeStore;

                @Override
                public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                    if (opcode == Opcodes.GETFIELD
                            && TARGET.replace('.', '/').equals(owner)
                            && "featuresPerStep".equals(name)
                            && "Ljava/util/function/Supplier;".equals(descriptor)) {
                        this.featureCast = true;
                        this.featureFields++;
                    }
                    super.visitFieldInsn(opcode, owner, name, descriptor);
                }

                @Override
                public void visitTypeInsn(int opcode, String typeName) {
                    if (this.featureCast && opcode == Opcodes.CHECKCAST && "java/util/List".equals(typeName)) {
                        this.featuresStore = true;
                        this.featureCast = false;
                    }
                    super.visitTypeInsn(opcode, typeName);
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
                    if ("net/minecraft/core/SectionPos".equals(owner) && "origin".equals(name)
                            && "()Lnet/minecraft/core/BlockPos;".equals(descriptor)) {
                        this.originStore = true;
                        this.originCalls++;
                    }
                    if ("net/minecraft/world/level/levelgen/WorldgenRandom".equals(owner)) {
                        if ("<init>".equals(name) && "(Lnet/minecraft/util/RandomSource;)V".equals(descriptor)) {
                            this.randomStore = true;
                            this.randomConstructors++;
                        }
                        if ("setDecorationSeed".equals(name) && "(JII)J".equals(descriptor) && this.seed < 0) {
                            this.seedStore = true;
                        }
                        if ("setFeatureSeed".equals(name) && "(JII)V".equals(descriptor)) {
                            if (this.lastOpcode != Opcodes.ILOAD || (this.stage >= 0 && this.stage != this.lastVar)) {
                                throw new IllegalStateException("Decoration step local changed");
                            }
                            this.stage = this.lastVar;
                            this.seedCalls++;
                        }
                    }
                    if ("it/unimi/dsi/fastutil/objects/ObjectArraySet".equals(owner) && "<init>".equals(name)
                            && "()V".equals(descriptor)) {
                        this.biomeStore = true;
                        this.biomeSets++;
                    }
                    if (usePlacer && "net/minecraft/world/level/levelgen/placement/FeaturePlacer".equals(owner)
                            && "<init>".equals(name)
                            && "(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;)V".equals(descriptor)) {
                        this.placerStore = true;
                        this.placerConstructors++;
                    }
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                }

                @Override
                public void visitIincInsn(int variable, int increment) {
                    if (variable == this.stage) {
                        if (increment != 1 || this.origin < 0 || this.features < 0 || this.seed < 0
                                || this.random < 0 || this.biomes < 0 || (usePlacer && this.placer < 0)) {
                            throw new IllegalStateException("Native decoration loop layout changed");
                        }
                        super.visitVarInsn(Opcodes.ALOAD, 1);
                        super.visitVarInsn(Opcodes.ALOAD, this.origin);
                        super.visitVarInsn(Opcodes.ALOAD, this.features);
                        super.visitVarInsn(Opcodes.ALOAD, this.random);
                        // >=26.3 passes FeaturePlacer local; <26.3 passes `this` (ChunkGenerator).
                        super.visitVarInsn(Opcodes.ALOAD, usePlacer ? this.placer : 0);
                        super.visitVarInsn(Opcodes.LLOAD, this.seed);
                        super.visitVarInsn(Opcodes.ILOAD, this.stage);
                        super.visitVarInsn(Opcodes.ALOAD, this.biomes);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "decorate",
                                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;JILjava/util/Set;)V",
                                false);
                        this.hooks++;
                    }
                    super.visitIincInsn(variable, increment);
                }

                @Override
                public void visitEnd() {
                    int expectedPlacers = usePlacer ? 1 : 0;
                    if (this.hooks != 1 || this.seedCalls != 2 || this.featureFields != 1 || this.originCalls != 1
                            || this.randomConstructors != 1 || this.placerConstructors != expectedPlacers || this.biomeSets != 1) {
                        throw new IllegalStateException("Unexpected native decoration layout: " + this.hooks + "/"
                                + this.seedCalls + "/" + this.featureFields + "/" + this.originCalls + "/"
                                + this.randomConstructors + "/" + this.placerConstructors + "/" + this.biomeSets);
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
                Object[][] remainingCallbacks = (Object[][]) this.bridge.getField("stageCallbacks").get(null);
                if (next.length == 0 && remainingCallbacks.length == 0) {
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
