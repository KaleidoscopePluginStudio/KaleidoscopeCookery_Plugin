package net.kaleidoscope.lib.hud;

import java.util.Objects;
import java.util.function.Consumer;

/** Per-connection diff state. Renew a visible card periodically so lost clears cannot leave it pinned. */
final class BlockHudDelivery {
    private static final byte[] CLEAR = new byte[0];
    static final long RENEW_TICKS = 40;
    private BlockHudSnapshot last;
    private byte[] payload = CLEAR;
    private long sentAt;

    boolean visible() {
        return last != null;
    }

    boolean update(BlockHudSnapshot snapshot, long tick, Consumer<byte[]> send) {
        boolean same = Objects.equals(last, snapshot);
        if (same && (snapshot == null || tick - sentAt < RENEW_TICKS)) return false;
        byte[] next = same ? payload : snapshot == null ? CLEAR : snapshot.encode();
        if (next.length > BlockHudSnapshot.MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Oversized block HUD payload");
        }
        send.accept(next);
        last = snapshot;
        payload = next;
        sentAt = tick;
        return !same;
    }
}
