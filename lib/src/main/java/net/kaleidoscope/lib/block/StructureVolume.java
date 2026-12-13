package net.kaleidoscope.lib.block;

import java.util.List;
import java.util.stream.IntStream;
import net.momirealms.craftengine.core.world.BlockPos;

/** Rectangular footprint in persistent Y/Z/X order. The anchor occupies a slot but no part ID. */
public final class StructureVolume {
    private final int width, depth, layerSize, anchor;
    private final List<Integer> slots;

    public StructureVolume(int width, int height, int depth, int anchor) {
        if (width <= 0 || height <= 0 || depth <= 0) throw new IllegalArgumentException("Empty volume");
        this.width = width;
        this.depth = depth;
        this.layerSize = Math.multiplyExact(width, depth);
        int size = Math.multiplyExact(layerSize, height);
        if (anchor < 0 || anchor >= size) throw new IllegalArgumentException("Invalid anchor");
        this.anchor = anchor;
        this.slots = IntStream.range(0, size).boxed().toList();
    }

    public List<Integer> slots() { return slots; }
    public int anchor() { return anchor; }
    public int layer(int slot) { return slot / layerSize; }
    public int index(int slot) { return slot % layerSize; }
    public int slot(int layer, int index) { return layer * layerSize + index; }
    public int part(int slot) { return slot < anchor ? slot : slot - 1; }
    public int slotFromPart(int part) { return part < anchor ? part : part + 1; }

    public BlockPos at(BlockPos root, int slot) { return move(root, anchor, slot); }
    public BlockPos origin(BlockPos at, int slot) { return move(at, slot, anchor); }

    private BlockPos move(BlockPos at, int from, int to) {
        return at.offset(to % width - from % width, layer(to) - layer(from), to / width % depth - from / width % depth);
    }
}
