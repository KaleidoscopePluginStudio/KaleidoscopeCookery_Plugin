package net.kaleidoscope.lib.block;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Shape protocol v1. Coordinates are signed 1/256 block units, not model pixels. */
final class ShapeWire {
    static final int MAX_IDS = 512;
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
            if (carrier.length() > 64 || !carrier.matches("minecraft:[a-z0-9_./-]+")
                    || outline.size() > MAX_BOXES || collision.size() > MAX_BOXES)
                throw new IllegalArgumentException("Invalid shape definition: " + carrier);
            outline = List.copyOf(outline);
            collision = List.copyOf(collision);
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
        if (shapes.size() > MAX_IDS) throw new IllegalArgumentException("Shape dictionary too large");
        int bytes = 3;
        for (var d : shapes) bytes += 5 + d.carrier.length() + 12 * (d.outline.size() + d.collision.size());
        var buf = ByteBuffer.allocate(bytes).put((byte)1).putShort((short)shapes.size());
        int id = 0;
        for (var d : shapes) {
            buf.putShort((short)++id).put((byte)d.carrier.length()).put(d.carrier.getBytes(StandardCharsets.US_ASCII));
            buf.put((byte)d.outline.size());
            for (var box : d.outline) box.write(buf);
            buf.put((byte)d.collision.size());
            for (var box : d.collision) box.write(buf);
        }
        return buf.array();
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
