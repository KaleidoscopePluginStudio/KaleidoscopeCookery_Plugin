package net.kaleidoscope.lib.world.compat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.kaleidoscope.lib.world.SourceFeatureDecoration;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.momirealms.craftengine.bukkit.world.BukkitWorldManager;
import net.momirealms.craftengine.bukkit.world.gen.ConditionalFeature;
import net.momirealms.craftengine.bukkit.world.gen.CraftEngineFeatures;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.core.HolderProxy;

/**
 * Multi-version (1.21.1-26.3) native implementation backing {@link SourceFeatureDecoration}.
 */
public final class SourceFeatureDecorationCompat implements AutoCloseable, Runnable {
    private static volatile Method featurePlacerMethod;
    private static volatile Method legacyPlaceWithBiomeCheck;

    private record ResolvedProfile(SourceFeatureDecoration.Profile source, int step) { }

    private final NativeFeatureWeave hook;
    private final BooleanSupplier enabled;
    private final List<ResolvedProfile> profiles;
    private volatile boolean closed;
    private volatile Object[][] published;

    public SourceFeatureDecorationCompat(ClassLoader loader, List<SourceFeatureDecoration.Profile> profiles) {
        this(loader, profiles, () -> true);
    }

    public SourceFeatureDecorationCompat(ClassLoader loader, List<SourceFeatureDecoration.Profile> profiles,
                                         BooleanSupplier enabled) {
        this.enabled = enabled;
        List<ResolvedProfile> resolved = new ArrayList<>(profiles.size());
        for (SourceFeatureDecoration.Profile profile : profiles) {
            int ordinal = GenerationStep.Decoration.valueOf(profile.decorationStepName()).ordinal();
            resolved.add(new ResolvedProfile(profile, ordinal));
        }
        this.profiles = List.copyOf(resolved);
        this.published = new Object[][] {new Object[resolved.size()], new Object[resolved.size()]};
        this.hook = new NativeFeatureWeave(loader, this::resolve, this::decorate);
    }

    @Override
    public void run() {
        if (this.closed) {
            return;
        }
        Object[] next = new Object[this.profiles.size()];
        for (int i = 0; i < next.length; i++) {
            next[i] = registered(this.profiles.get(i).source());
        }
        this.published = new Object[][] {next, this.published[0]};
    }

    private static Object registered(SourceFeatureDecoration.Profile profile) {
        Object holder = BukkitWorldManager.instance().placedFeatureHolderById(profile.key());
        return holder == null ? null : HolderProxy.INSTANCE.value(holder);
    }

    private Object[] resolve(Object raw) {
        if (this.closed) {
            return null;
        }
        CraftEngineFeatures view = (CraftEngineFeatures) raw;
        if (view.features.isEmpty()) {
            return null;
        }
        Object[][] known = this.published;
        Object[] current = known[0];
        Object[] older = known[1];
        Object[] placed = null;
        ConditionalFeature[] conditions = null;
        for (int i = 0; i < this.profiles.size(); i++) {
            Object live = registered(this.profiles.get(i).source());
            for (ConditionalFeature entry : view.features) {
                if (entry.feature != live && entry.feature != current[i] && entry.feature != older[i]) {
                    continue;
                }
                if (placed == null) {
                    placed = new Object[this.profiles.size()];
                    conditions = new ConditionalFeature[this.profiles.size()];
                }
                placed[i] = entry.feature;
                conditions[i] = entry;
                break;
            }
        }
        return placed == null ? null : new Object[] {placed, conditions};
    }

    @SuppressWarnings("unchecked")
    private void decorate(Object[] args) {
        int step = (int) args[6];
        boolean relevant = false;
        for (ResolvedProfile profile : this.profiles) {
            if (profile.step() == step) {
                relevant = true;
                break;
            }
        }
        // resolve() must still claim disabled features so CE's fallback cannot place them.
        if (!relevant || this.closed || !this.enabled.getAsBoolean()) {
            return;
        }
        List<FeatureSorter.StepFeatureData> featuresByStep = (List<FeatureSorter.StepFeatureData>) args[2];
        Set<?> biomes = (Set<?>) args[7];
        Object[] plan = (Object[]) args[8];
        ConditionalFeature[] conditions = (ConditionalFeature[]) plan[1];
        WorldGenLevel level = (WorldGenLevel) args[0];
        BlockPos origin = (BlockPos) args[1];
        WorldgenRandom random = (WorldgenRandom) args[3];
        Object placerOrGenerator = args[4];
        long chunkSeed = (long) args[5];
        boolean labeled = false;
        try {
            List<PlacedFeature> nativeFeatures = step < featuresByStep.size()
                    ? featuresByStep.get(step).features()
                    : List.of();
            for (int i = 0; i < conditions.length; i++) {
                ConditionalFeature entry = conditions[i];
                ResolvedProfile profile = this.profiles.get(i);
                if (entry == null || profile.step() != step
                        || nativeFeatures.contains(entry.feature) || !hasBiome(entry, biomes)) {
                    continue;
                }
                PlacedFeature placedFeature = (PlacedFeature) entry.feature;
                seed(level, placedFeature, random, origin, chunkSeed, nativeFeatures.size() + profile.source().slot(), step);
                level.setCurrentlyGenerating(profile.source().label());
                labeled = true;
                placeWithBiomeCheck(placedFeature, level, placerOrGenerator, random, origin);
            }
        } finally {
            if (labeled) {
                level.setCurrentlyGenerating(null);
            }
        }
    }

    private static void placeWithBiomeCheck(
            PlacedFeature placedFeature, WorldGenLevel level, Object placerOrGenerator,
            WorldgenRandom random, BlockPos origin) {
        try {
            if (!(placerOrGenerator instanceof ChunkGenerator)) {
                Method method = featurePlacerMethod;
                if (method == null) {
                    method = placerOrGenerator.getClass().getMethod(
                            "placeWithBiomeCheck", PlacedFeature.class, RandomSource.class, BlockPos.class);
                    featurePlacerMethod = method;
                }
                method.invoke(placerOrGenerator, placedFeature, random, origin);
                return;
            }
            Method method = legacyPlaceWithBiomeCheck;
            if (method == null) {
                method = PlacedFeature.class.getMethod("placeWithBiomeCheck",
                        WorldGenLevel.class, ChunkGenerator.class, RandomSource.class, BlockPos.class);
                legacyPlaceWithBiomeCheck = method;
            }
            method.invoke(placedFeature, level, placerOrGenerator, random, origin);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot place feature via placeWithBiomeCheck", error);
        }
    }

    private static boolean hasBiome(ConditionalFeature entry, Set<?> biomes) {
        for (Object holder : biomes) {
            if (entry.isAllowedBiome(Key.of(HolderProxy.INSTANCE.getRegisteredName(holder)))) {
                return true;
            }
        }
        return false;
    }

    private static void seed(WorldGenLevel level, PlacedFeature placed, WorldgenRandom random,
                             BlockPos origin, long population, int index, int step) {
        long custom = level.getMinecraftWorld().paperConfig().featureSeeds.features.getLong(placed.feature());
        if (custom != -1L) {
            population = random.setDecorationSeed(custom, origin.getX(), origin.getZ());
        }
        random.setFeatureSeed(population, index, step);
    }

    @Override
    public void close() {
        this.closed = true;
        this.hook.close();
    }
}
