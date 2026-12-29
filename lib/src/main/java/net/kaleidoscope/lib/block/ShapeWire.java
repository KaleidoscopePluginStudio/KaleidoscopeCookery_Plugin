package net.kaleidoscope.lib.block;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Shape protocol v1. Coordinates are signed 1/256 block units, not model pixels. */
final class ShapeWire {
    static final int MAX_IDS = 512;
    static final int MAX_LOCAL = 4096; // More than the 15³ distinct cells observable in a single pass.
    static final String APPEND = "shape/append/v1";
    private static final Pattern CARRIER = Pattern.compile("minecraft:[a-z0-9_./-]+");
    static final int MAX_BOXES = 16;
    static final String OFFER = "shape/offer/v1", SECTION = "shape/section/v1";
    record Box(int x0, int y0, int z0, int x1, int y1, int z1) {
        Box {
            if (x0 < -256 || y0 < -256 || z0 < -256 || x1 > 512 || y1 > 512 || z1 > 512
                    || x0 >= x1 || y0 >= y1 || z0 >= z1) throw new IllegalArgumentException("Invalid shape box");
        }
        void write(ByteBuffer buf) {
            buf.putShort((short)x0).putShort((short)y0).putShort((short)z0)
                    .putShort((short)x1).putShort((short)y1).putShort((short)z1);
        }
    }
    record Definition(String carrier, List<Box> outline, List<Box> collision) {
        Definition {
            if (carrier.length() > 64 || !CARRIER.matcher(carrier).matches()
                    || outline.size() > MAX_BOXES || collision.size() > MAX_BOXES)
                throw new IllegalArgumentException("Invalid shape definition: " + carrier);
            outline = List.copyOf(outline);
            collision = outline.equals(collision) ? outline : List.copyOf(collision);
        }
    }
    record Section(int x, int y, int z) {
        ByteBuffer header(int op, int size) {
            return ByteBuffer.allocate(13 + size).put((byte)op).putInt(x).putInt(y).putInt(z);
        }
        byte[] clear() { return header(2, 2).putShort((short)0).array(); }
        byte[] renew() { return header(4, 0).array(); }
    }

    static byte[] dictionary(List<Definition> shapes) {
        return dictionary(shapes, 0);
    }

    // A nonzero first ID denotes a contiguous page. Page 1 starts a fresh dictionary.
    private static byte[] dictionary(List<Definition> shapes, int first) {
        if (shapes.size() > MAX_IDS) throw new IllegalArgumentException("Shape dictionary page too large");
        boolean page = first != 0;
        int bytes = page ? 5 : 3;
        for (var d : shapes) {
            int collision = page && d.collision == d.outline ? 0 : d.collision.size();
            bytes += (page ? 3 : 5) + d.carrier.length() + 12 * (d.outline.size() + collision);
        }
        var buf = ByteBuffer.allocate(bytes).put((byte)(page ? 5 : 1));
        if (page) buf.putShort((short)first);
        buf.putShort((short)shapes.size());
        int id = 0;
        for (var d : shapes) {
            if (!page) buf.putShort((short)++id);
            buf.put((byte)d.carrier.length()).put(d.carrier.getBytes(StandardCharsets.US_ASCII));
            buf.put((byte)d.outline.size());
            for (var box : d.outline) box.write(buf);
            if (page && d.collision == d.outline) buf.put((byte)0xff);
            else {
                buf.put((byte)d.collision.size());
                for (var box : d.collision) box.write(buf);
            }
        }
        return buf.array();
    }

    /** Protocol v1 IDs are per connection. Only assign IDs to shapes seen within reach. */
    static final class LocalDictionary {
        private final List<Definition> definitions;
        private final int[] ids;
        private final java.util.ArrayList<Definition> local = new java.util.ArrayList<>();
        private final boolean pages;
        private int lastSize;
        private List<Definition> lastFull;

        LocalDictionary(List<Definition> definitions, boolean pages) {
            this.pages = pages;
            this.definitions = definitions;
            ids = new int[definitions.size() + 1];
        }

        // True only when old section IDs have been invalidated. Incremental pages retain leases.
        boolean prepare(int[] cells, int size, Consumer<byte[]> send) {
            int from = lastSize;
            if (!include(cells, size)) {
                java.util.Arrays.fill(ids, 0);
                local.clear();
                include(cells, size);
                if (!pages && local.equals(lastFull)) return false;
                from = 0;
            } else if (lastSize == local.size()) return false;
            lastSize = local.size();
            if (!pages) {
                lastFull = lastSize == MAX_IDS ? List.copyOf(local) : null;
                send.accept(dictionary(local));
                return true;
            }
            for (int i = from; i < lastSize; i += MAX_IDS) {
                send.accept(dictionary(local.subList(i, Math.min(lastSize, i + MAX_IDS)), i + 1));
            }
            return from == 0;
        }

        private boolean include(int[] cells, int size) {
            for (int i = 0; i < size; i++) {
                int id = cells[i] & 0xffff;
                if (ids[id] != 0) continue;
                if (local.size() == (pages ? MAX_LOCAL : MAX_IDS)) return false;
                local.add(definitions.get(id - 1));
                ids[id] = local.size();
            }
            return true;
        }

        int encode(int[] cells, int start, int end, int[] output) {
            int size = 0;
            for (int i = start; i < end; i++) {
                int id = ids[cells[i] & 0xffff];
                if (id != 0) output[size++] = (cells[i] & 0xffff0000) | id;
            }
            return size;
        }
    }

    // Sorted sparse cells: high 16 bits = local YZX, low 16 bits = dictionary index. Zero clears a cell.
    static byte[] update(Section at, int[] previous, int[] next, int size, int[] scratch) {
        int changes = 0;
        if (previous != null) {
            int a = 0, b = 0;
            while ((a < previous.length || b < size) && changes < size) {
                int old = a == previous.length ? Integer.MAX_VALUE : previous[a];
                int value = b == size ? Integer.MAX_VALUE : next[b];
                if (old == value) { a++; b++; }
                else if ((old >>> 16) < (value >>> 16)) { scratch[changes++] = old & 0xffff0000; a++; }
                else {
                    if ((old >>> 16) == (value >>> 16)) a++;
                    scratch[changes++] = value;
                    b++;
                }
            }
        }
        boolean delta = previous != null && changes < size;
        if (delta && changes == 0) return null;
        int count = delta ? changes : size;
        var packet = at.header(delta ? 3 : 2, 2 + count * 4).putShort((short)count);
        packet.asIntBuffer().put(delta ? scratch : next, 0, count);
        return packet.array();
    }
    private ShapeWire() { }
}
