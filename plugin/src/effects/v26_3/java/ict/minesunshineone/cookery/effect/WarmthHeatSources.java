package ict.minesunshineone.cookery.effect;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;

/** Resolve source tags from the current registries; cache only immutable vanilla lit states. */
public final class WarmthHeatSources {
    public enum Result { HOT, COLD, UNKNOWN }

    private static final NamespacedKey HEAT_TAG = new NamespacedKey("kaleidoscope_cookery", "warmth_heat_source_blocks");
    private static final Key CE_HEAT_TAG = Key.of(HEAT_TAG.toString());
    private static final Set<Block> DEFAULT_HEAT_BLOCKS = Set.of(Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.LAVA, Blocks.MAGMA_BLOCK);
    private final Map<BlockState, Boolean> vanillaLit = new ConcurrentHashMap<>();

    private static boolean nativeTagPresent() {
        // An explicitly empty tag is authoritative too. Only a stock installation without any
        // provider needs the four default source members.
        return Bukkit.getTag(Tag.REGISTRY_BLOCKS, HEAT_TAG, Material.class) != null;
    }

    public boolean isHeat(Object rawState) {
        return this.isHeat((BlockState) rawState, nativeTagPresent());
    }

    private boolean isHeat(BlockState rawState, boolean nativeTagPresent) {
        ImmutableBlockState custom = BlockStateUtils.getOptionalCustomBlockState(rawState).orElse(null);
        if (custom != null && !custom.isEmpty()) {
            // Do not inherit the tag/lit value from a CE block's vanilla carrier.
            Property<?> property = custom.getProperty("lit");
            return property != null && Boolean.TRUE.equals(custom.get(property))
                    || custom.settings().tags().contains(CE_HEAT_TAG);
        }
        if (this.vanillaLit.computeIfAbsent(rawState, state -> state.hasProperty(BlockStateProperties.LIT)
                && Boolean.TRUE.equals(state.getValue(BlockStateProperties.LIT)))) {
            return true;
        }
        return nativeTagPresent ? BlockStateUtils.isTag(rawState, CE_HEAT_TAG)
                : DEFAULT_HEAT_BLOCKS.contains(rawState.getBlock());
    }

    public Result nearby(LivingEntity actor) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            return Result.UNKNOWN;
        }
        Location at = actor.getLocation();
        World world = at.getWorld();
        int x = at.getBlockX();
        int y = at.getBlockY();
        int z = at.getBlockZ();
        int minX = (x - 2) >> 4;
        int minZ = (z - 2) >> 4;
        int known = 0;
        boolean unknown = false;
        for (int cx = minX; cx <= (x + 2) >> 4; cx++) {
            for (int cz = minZ; cz <= (z + 2) >> 4; cz++) {
                if (world.isChunkLoaded(cx, cz) && Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
                    known |= 1 << ((cx - minX) * 2 + cz - minZ);
                } else {
                    unknown = true;
                }
            }
        }
        Level level = (Level) BukkitAdaptor.adapt(world).minecraftWorld();
        BlockPos center = new BlockPos(x, y, z);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight();
        boolean tagPresent = nativeTagPresent();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (y + dy < minY || y + dy >= maxY) {
                        continue;
                    }
                    int bit = (((x + dx) >> 4) - minX) * 2 + ((z + dz) >> 4) - minZ;
                    if ((known & 1 << bit) == 0) {
                        continue;
                    }
                    cursor.setWithOffset(center, dx, dy, dz);
                    if (this.isHeat(level.getBlockState(cursor), tagPresent)) {
                        return Result.HOT;
                    }
                }
            }
        }
        return unknown ? Result.UNKNOWN : Result.COLD;
    }
}
