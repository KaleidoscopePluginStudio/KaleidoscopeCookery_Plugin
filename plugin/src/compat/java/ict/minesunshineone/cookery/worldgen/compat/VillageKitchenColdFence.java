package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import com.mojang.datafixers.util.Either;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.loot.LootTable;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Prevent unresolved markers or an unopened village chest from being consumed during startup. */
final class VillageKitchenColdFence {
    private static final String POOL = SinglePoolElement.class.getName();
    private static final String CONTAINER = RandomizableContainer.class.getName();
    private static final Set<String> TABLES = Set.of("kaleidoscope_cookery:chest/village_chest", "kaleidoscope_cookery:chest/village_hide_chest");
    private final Field ready;

    @SuppressWarnings("unchecked")
    VillageKitchenColdFence(Instrumentation agent) {
        try {
            ClassLoader loader = SinglePoolElement.class.getClassLoader();
            Field elementPath = SinglePoolElement.class.getDeclaredField("template");
            if (!elementPath.trySetAccessible()) {
                throw new IllegalAccessException("SinglePoolElement.template");
            }
            Method unpack = RandomizableContainer.class.getMethod("unpackLootTable", Player.class, boolean.class);
            Method place = SinglePoolElement.class.getMethod("place",
                    StructureTemplateManager.class, WorldGenLevel.class, StructureManager.class, ChunkGenerator.class,
                    BlockPos.class, BlockPos.class, Rotation.class, BoundingBox.class, RandomSource.class,
                    LiquidSettings.class, boolean.class);
            Set<String> ids = new HashSet<>();
            for (String style : VillageKitchenPools.STYLES) {
                ids.add(VillageKitchenPools.kitchenId(style));
            }
            synchronized (loader) {
                Class<?> bridge = NativeHookInstaller.injectClass(loader, VillageKitchenColdNative.class);
                this.ready = bridge.getField("ready");
                Field kitchen = bridge.getField("kitchen");
                Field chest = bridge.getField("unopenedBox");
                if (kitchen.get(null) != null || chest.get(null) != null) {
                    throw new IllegalStateException("Village cold fence is already installed");
                }
                Predicate<Object> kitchenScope = object -> {
                    try {
                        Either<Identifier, StructureTemplate> either = (Either<Identifier, StructureTemplate>) elementPath.get(object);
                        return either.left().map(Object::toString).filter(ids::contains).isPresent();
                    } catch (IllegalAccessException failure) {
                        throw nativeFailure(failure);
                    }
                };
                Predicate<Object> chestScope = object -> {
                    ResourceKey<LootTable> key = ((RandomizableContainer) object).getLootTable();
                    return key != null && TABLES.contains(key.identifier().toString());
                };
                NativeHookInstaller.InstalledHook transform = weave(agent, place, unpack);
                try {
                    kitchen.set(null, kitchenScope);
                    chest.set(null, chestScope);
                    this.ready.setBoolean(null, false);
                } catch (IllegalAccessException error) {
                    transform.close();
                    throw error;
                }
            }
        } catch (ReflectiveOperationException error) {
            throw nativeFailure(error);
        }
    }

    void ready(boolean value) {
        try {
            this.ready.setBoolean(null, value);
        } catch (IllegalAccessException problem) {
            throw nativeFailure(problem);
        }
    }

    private static NativeHookInstaller.InstalledHook weave(Instrumentation agent, Method place, Method unpack) {
        return NativeHookInstaller.retransform(
                agent,
                "Native village boot fence",
                Set.of(POOL, CONTAINER),
                (builder, type, seen, module, domain) -> type.getName().equals(POOL)
                        ? builder.visit(Advice.to(GuardPlacement.class).on(named(place.getName()).and(takesArguments(place.getParameterTypes())).and(returns(boolean.class))))
                        : builder.visit(Advice.to(GuardUnpack.class).on(named(unpack.getName()).and(takesArguments(unpack.getParameterTypes())).and(returns(void.class)))));
    }

    public static final class GuardPlacement {
        @Advice.OnMethodEnter
        public static void entry(@Advice.This Object element) {
            VillageKitchenColdNative.checkKitchen(element);
        }
    }

    public static final class GuardUnpack {
        @Advice.OnMethodEnter
        public static void entry(@Advice.This Object chest) {
            VillageKitchenColdNative.checkChest(chest);
        }
    }

    private static IllegalStateException nativeFailure(ReflectiveOperationException problem) {
        return new IllegalStateException("Native village startup fence could not read the existing record", problem);
    }
}
