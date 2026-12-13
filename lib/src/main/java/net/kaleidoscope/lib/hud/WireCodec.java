package net.kaleidoscope.lib.hud;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Shared big-endian binary encoding helpers for client enhancement payloads.
 */
final class WireCodec {
    static final int MAX_UTF8_BYTES = 0xFFFF;

    private WireCodec() { }

    static void writeU8(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
    }

    static void writeU16(ByteArrayOutputStream out, int value) {
        if (value < 0 || value > 0xFFFF) {
            throw new IllegalArgumentException("u16 out of range: " + value);
        }
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    static void writeI32(ByteArrayOutputStream out, int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    static void writeF32(ByteArrayOutputStream out, float value) {
        writeI32(out, Float.floatToIntBits(value));
    }

    static void writeUtf8(ByteArrayOutputStream out, String value) {
        if (value == null || value.isEmpty()) {
            writeU16(out, 0);
            return;
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_UTF8_BYTES) {
            throw new IllegalArgumentException("UTF-8 string exceeds 65535 bytes: " + bytes.length);
        }
        writeU16(out, bytes.length);
        out.write(bytes, 0, bytes.length);
    }

    static int readU8(ByteBuffer buf) {
        ensureRemaining(buf, 1);
        return buf.get() & 0xFF;
    }

    static int readU16(ByteBuffer buf) {
        ensureRemaining(buf, 2);
        return buf.getShort() & 0xFFFF;
    }

    static int readI32(ByteBuffer buf) {
        ensureRemaining(buf, 4);
        return buf.getInt();
    }

    static float readF32(ByteBuffer buf) {
        ensureRemaining(buf, 4);
        return buf.getFloat();
    }

    static String readUtf8(ByteBuffer buf) {
        int len = readU16(buf);
        if (len == 0) {
            return "";
        }
        ensureRemaining(buf, len);
        byte[] bytes = new byte[len];
        buf.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void ensureRemaining(ByteBuffer buf, int needed) {
        if (buf.remaining() < needed) {
            throw new IllegalArgumentException("Truncated payload: need " + needed + " bytes, remaining " + buf.remaining());
        }
    }
}
