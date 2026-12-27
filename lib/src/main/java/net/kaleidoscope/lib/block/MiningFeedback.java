package net.kaleidoscope.lib.block;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.DelegatingBlock;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.render.display.DestroyStageDisplayEntitySetting;
import net.momirealms.craftengine.core.block.setting.BlockParticles;
import net.momirealms.craftengine.core.block.setting.BlockSettings;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.core.BlockPosProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.EmptyBlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.CollisionContextProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.VoxelShapeProxy;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/** Give invisible carriers the feedback that terrain models get from the client. CE owns mining and cleanup. */
public final class MiningFeedback {
    private MiningFeedback() { }
    private static final List<String> STAGES = IntStream.range(0, 10)
            .mapToObj(i -> "show:kaleidoscopecookery/crack_" + i).toList();
    private record Bounds(double x, double y, double z, double w, double h, double d) { }
    private static final Bounds CUBE = new Bounds(.5, .5, .5, 1, 1, 1);

    public static void install(Plugin owner, String namespace) {
        var namespaces = new HashSet<String>();
        namespaces.add(namespace);
        for (var plugin : Bukkit.getPluginManager().getPlugins()) {
            if (plugin instanceof AddonPlugin addon && addon.isEnabled()) namespaces.add(addon.namespace());
        }
        boolean models = STAGES.stream().allMatch(id -> CraftEngineItems.byId(id) != null);
        var stages = new HashMap<Bounds, DestroyStageDisplayEntitySetting>();
        var particles = new HashMap<Key, BlockParticles>();
        int hits = 0, cracks = 0;
        for (var block : CraftEngineBlocks.loadedBlocks().values()) {
            if (!namespaces.contains(block.id().namespace())) continue;
            for (var state : block.variantProvider().states()) {
                var carrier = state.visualBlockState().ownerId().value();
                if (!state.hasConstantBlockEntityRenderer() && !carrier.equals("barrier") && !carrier.equals("structure_void")) continue;
                var settings = state.settings();
                if (settings.particles() == BlockParticles.EMPTY) {
                    Key item = settings.itemId() == null ? block.id() : settings.itemId();
                    if (!item.namespace().equals("minecraft") && CraftEngineItems.byId(item) == null) {
                        item = Key.minecraft(settings.hardness() == 0 ? "wheat_seeds" : "oak_planks");
                    }
                    settings.particles(particles.computeIfAbsent(item, MiningFeedback::particles));
                }
                if (settings.particles().hitParticle() != null) hits++;
                if (!models || settings.hardness() <= 0 || settings.destroyStageDisplay() != null) continue;
                var bounds = bounds(state, carrier);
                if (bounds == null) continue;
                // CE normally shares one settings instance across variants. Don't rotate/resize adjacent variants.
                state.setSettings(BlockSettings.ofFullCopy(settings).destroyStageDisplay(
                        stages.computeIfAbsent(bounds, MiningFeedback::display)));
                cracks++;
            }
        }
        owner.getLogger().info("Mining feedback: " + hits + " particle states, " + cracks + " crack states, " + stages.size() + " shapes");
    }

    private static BlockParticles particles(Key key) {
        var hit = Map.of("particle", "minecraft:item", "item", key.asString());
        var burst = Map.of("particle", "minecraft:item", "item", key.asString(), "count", 14, "y", .45, "speed", .075);
        return BlockParticles.fromConfig(ConfigSection.of("particle", Map.of("hit", hit, "break", burst)));
    }

    private static Bounds bounds(ImmutableBlockState state, String carrier) {
        var raw = state.customBlockState().minecraftState();
        var block = (DelegatingBlock) BlockStateUtils.getBlockOwner(raw);
        var shape = block.shapeDelegate().value();
        // Never invoke world-dependent behavior against an empty level.
        if (!(shape instanceof StateBlockShape || shape instanceof FixedBlockShape)) {
            return carrier.equals("barrier") ? CUBE : null;
        }
        var outline = shape.getShape(block, raw, EmptyBlockGetterProxy.GETTER_INSTANCE, BlockPosProxy.ZERO,
                CollisionContextProxy.INSTANCE.empty());
        if (VoxelShapeProxy.INSTANCE.isEmpty(outline)) return null;
        var box = VoxelShapeProxy.INSTANCE.bounds(outline);
        var a = AABBProxy.INSTANCE;
        double x = a.getMinX(box), y = a.getMinY(box), z = a.getMinZ(box);
        double w = a.getMaxX(box) - x, h = a.getMaxY(box) - y, d = a.getMaxZ(box) - z;
        return new Bounds(x + w / 2, y + h / 2, z + d / 2, w, h, d);
    }

    private static DestroyStageDisplayEntitySetting display(Bounds b) {
        return DestroyStageDisplayEntitySetting.fromConfig(ConfigSection.of("destroy_stages", Map.of(
                "items", STAGES, "position", List.of(b.x, b.y, b.z),
                "scale", List.of(b.w + .004, b.h + .004, b.d + .004))));
    }
}
