package net.kaleidoscope.lib.block;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;

/** Separate JavaExec entry point. No running server or Bukkit singleton needed. */
public final class StructureContracts {
    private StructureContracts() { }

    public static void main(String[] args) throws InterruptedException {
        geometry();
        neighbors();
        scopes();
        rollback();
    }

    private static void geometry() {
        for (Direction facing : StructureNeighbors.HORIZONTAL) {
            String name = facing.name().toLowerCase(Locale.ROOT);
            Direction left = facing.counterClockWise();
            check(StructureNeighbors.sides(facing).equals(List.of(facing.clockWise(), left)), "viewer sides");
            int[][] expected = {{0, 0}, {left.stepX(), left.stepZ()}, {facing.stepX(), facing.stepZ()},
                    {left.stepX() + facing.stepX(), left.stepZ() + facing.stepZ()}};
            for (int i = 0; i < 4; i++) {
                var part = GridMultiBlockStructure.TABLE_2X2_PARTS.get(i);
                check(Arrays.equals(expected[i], GridMultiBlockStructure.offset2x2(name, part)), name + "/" + part);
            }
        }
        var root = new BlockPos(-16, -32, 15);
        var volume = new StructureVolume(3, 3, 3, 4);
        var ids = new HashSet<Integer>();
        for (int slot : volume.slots()) {
            BlockPos at = volume.at(root, slot);
            check(at.equals(root.offset(slot % 3 - 1, slot / 9, slot / 3 % 3 - 1)), "Y/Z/X slot " + slot);
            if (slot == volume.anchor()) continue;
            int id = volume.part(slot);
            check(id == (slot < 4 ? slot : slot - 1) && ids.add(id), "persistent part index");
            check(volume.origin(at, volume.slotFromPart(id)).equals(root), "root lookup " + id);
        }
        check(ids.size() == 26 && ids.contains(0) && ids.contains(25), "outer parts");
        var other = new StructureVolume(2, 4, 5, 19);
        for (int slot : other.slots()) {
            check(other.origin(other.at(root, slot), slot).equals(root), "non-square inverse");
            check(other.slot(other.layer(slot), other.index(slot)) == slot, "layer/index");
        }
    }

    private static void neighbors() {
        check(StructureNeighbors.position(false, false) == 0 && StructureNeighbors.position(true, false) == 1
                && StructureNeighbors.position(true, true) == 2 && StructureNeighbors.position(false, true) == 3, "line IDs");
        List<BlockPos> borders = new ArrayList<>();
        StructureNeighbors.adjacentChunks(new BlockPos(-16, 60, -1), borders::add);
        check(borders.size() == 2 && borders.contains(new BlockPos(-17, 60, -1))
                && borders.contains(new BlockPos(-16, 60, 0)), "negative chunk boundaries");
        var cells = List.of(1, 2, 3);
        check(StructureNeighbors.snapshot(cells, i -> i != 3, i -> {
            throw new AssertionError("read before complete preflight");
        }) == null, "unknown before read");
        var ready = new AtomicBoolean(true);
        check(StructureNeighbors.snapshot(cells, i -> ready.get(), i -> {
            if (i == 3) ready.set(false);
            return i;
        }) == null, "detach while reading");
        var views = StructureNeighbors.snapshot(cells, i -> true, i -> i == 2 ? null : i);
        check(views.equals(Arrays.asList(1, null, 3)), "known empty is not unavailable");
    }

    private static void scopes() throws InterruptedException {
        var edits = new StructureEdits();
        var first = new StructureEdits.Key(UUID.randomUUID(), 1, 2, 3);
        var second = new StructureEdits.Key(UUID.randomUUID(), 1, 2, 3);
        try (var outer = edits.enter(first)) {
            try (var inner = edits.enter(second)) {
                check(edits.contains(first) && edits.contains(second), "world isolation");
            }
            try {
                edits.enter(second, first);
                throw new AssertionError("overlap accepted");
            } catch (IllegalStateException expected) {
                check(!edits.contains(second) && edits.contains(first), "atomic overlap rejection");
            }
            var isolated = new AtomicBoolean();
            Thread worker = new Thread(() -> isolated.set(!edits.contains(first)));
            worker.start();
            worker.join();
            check(isolated.get(), "region thread isolation");
        }
        check(!edits.contains(first), "scope released");
    }

    private static void rollback() {
        var restored = new ArrayList<Integer>();
        try {
            StructurePlacement.ordered(4, i -> true, i -> i != 2, i -> i != 1, restored::add);
            throw new AssertionError("ignored false write");
        } catch (StructurePlacement.Rejected expected) {
            check(restored.equals(List.of(2, 0)), "reverse order; skip foreign and unattempted cells");
        }
        restored.clear();
        try {
            StructurePlacement.ordered(4, i -> i != 2, i -> true, i -> true, restored::add);
            throw new AssertionError("overwrote changed target");
        } catch (StructurePlacement.Rejected expected) {
            check(restored.equals(List.of(1, 0)), "pre-write conflict");
        }
        restored.clear();
        try {
            StructurePlacement.ordered(2, i -> true, i -> true, i -> i == 1, restored::add);
            throw new AssertionError("missed post-write change");
        } catch (StructurePlacement.Rejected expected) {
            check(restored.equals(List.of(1)), "post-write conflict");
        }
        restored.clear();
        var cause = new IllegalArgumentException("callback");
        try {
            StructurePlacement.ordered(3, i -> true, i -> {
                if (i == 1) throw cause;
                return true;
            }, i -> true, i -> { restored.add(i); return i != 1; });
            throw new AssertionError("rollback failure hidden");
        } catch (IllegalStateException expected) {
            check(expected.getCause() == cause && cause.getSuppressed().length == 1
                    && restored.equals(List.of(1, 0)), "restoration continues after failure");
        }
        restored.clear();
        StructurePlacement.ordered(27, i -> true, i -> true, i -> true, restored::add);
        check(restored.isEmpty(), "successful transaction");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
