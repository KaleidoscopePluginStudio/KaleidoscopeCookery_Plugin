package net.kaleidoscope.lib.hud;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Standalone JVM regression contracts. No Bukkit bootstrap, worlds or live players. */
public final class BlockHudContracts {
    private BlockHudContracts() { }

    public static void main(String[] args) {
        permissionsAndRegions();
        preferences();
        delivery();
        bounds();
        System.out.println("BlockHudContracts: ALL PASSED");
    }

    private static void permissionsAndRegions() {
        check(!BlockHudAccess.checkProtection(() -> true, () -> false, BlockHudContracts::unexpected), "interact denied");
        check(!BlockHudAccess.checkProtection(() -> true, () -> true, () -> false), "container denied");
        check(!BlockHudAccess.checkProtection(() -> false, () -> true, BlockHudContracts::unexpected), "lost region after interact");
        AtomicInteger checks = new AtomicInteger();
        check(!BlockHudAccess.checkProtection(() -> checks.incrementAndGet() == 1, () -> true, () -> true), "lost region after open");
        check(BlockHudAccess.checkProtection(() -> true, () -> true, () -> true), "authorized viewer");
        List<String> chunks = new ArrayList<>();
        check(BlockHudAccess.checkArea(-0.01, -16.01, 16, -16, (x, z) -> chunks.add(x + ":" + z)), "owned bounds");
        check(chunks.equals(List.of("-1:-2", "-1:-1", "0:-2", "0:-1", "1:-2", "1:-1")), "negative edge and exact chunk boundary");
        check(!BlockHudAccess.checkArea(15, 0, 32, 0, (x, z) -> {
            if (x > 1) throw new AssertionError("continued after an unavailable chunk");
            return x == 0;
        }), "unavailable ray chunk");
    }

    private static boolean unexpected() {
        throw new AssertionError("called protection hook after denial");
    }

    /** Called by SafeSchedulerContracts with a scheduler that retires before returning its handle. */
    public static void retireDuringStart(org.bukkit.plugin.Plugin owner, org.bukkit.entity.Player player) {
        var service = BlockHudService.instance();
        service.ensureStarted(owner);
        try {
            service.onPlayerEnhanced(player);
            service.onPlayerEnhanced(player);
        } finally {
            service.stop(owner);
        }
    }

    private static void preferences() {
        String on = "ict_kaleidoscope:client_enhanced/v1";
        String off = "ict_kaleidoscope:client_enhanced_no_hud/v1";
        byte[] empty = new byte[0];
        check(Boolean.TRUE.equals(ClientEnhancedHandshake.blockHudPreference(on, empty)), "legacy ACK");
        check(Boolean.FALSE.equals(ClientEnhancedHandshake.blockHudPreference(off, empty)), "no HUD ACK");
        check(ClientEnhancedHandshake.blockHudPreference(off, new byte[] {0}) == null, "malformed ACK");
        check(ClientEnhancedHandshake.blockHudPreference(on, null) == null, "null ACK");
        check(ClientEnhancedHandshake.blockHudPreference("unrelated", empty) == null, "unrelated channel");
    }

    private static void delivery() {
        BlockHudDelivery state = new BlockHudDelivery();
        List<byte[]> sent = new ArrayList<>();
        BlockHudSnapshot card = BlockHudSnapshot.builder("shelf").bottomCounter("1 / 5").build();
        state.update(null, 0, sent::add);
        check(sent.isEmpty(), "no initial clear");
        check(state.update(card, 2, sent::add), "first send");
        BlockHudSnapshot equal = BlockHudSnapshot.decode(sent.getFirst());
        for (int tick = 4; tick < 42; tick += 2) {
            check(!state.update(equal, tick, sent::add), "equal snapshot");
        }
        check(sent.size() == 1, "no unchanged traffic before renewal");
        state.update(equal, 42, sent::add);
        check(sent.size() == 2 && sent.get(0) == sent.get(1), "renew with identical cached bytes");
        BlockHudSnapshot next = BlockHudSnapshot.builder("shelf").bottomCounter("2 / 5").build();
        try {
            state.update(next, 44, bytes -> { throw new IllegalStateException("transport"); });
            throw new AssertionError("missing transport failure");
        } catch (IllegalStateException expected) {
            check(state.update(next, 46, sent::add), "retry failed send");
        }
        check(next.equals(BlockHudSnapshot.decode(sent.get(2))), "changed counts are sent");
        state.update(null, 48, sent::add);
        state.update(null, 100, sent::add);
        check(!state.visible() && sent.size() == 4 && sent.getLast().length == 0, "clear once, never renew empty");
        check(state.update(next, 102, sent::add), "same card after invalidation");
        byte[] payload = sent.getLast();
        reject(() -> BlockHudSnapshot.decode(Arrays.copyOf(payload, payload.length + 1)));
        reject(() -> BlockHudSnapshot.decode(Arrays.copyOf(payload, payload.length - 1)));
        String large = "x".repeat(50_000);
        BlockHudSnapshot oversized = BlockHudSnapshot.builder(large).subtitle(large).bottomCounter(large).build();
        reject(() -> state.update(oversized, 104, sent::add));
        check(sent.size() == 5, "no oversized send");
    }

    private static void bounds() {
        BlockHudSnapshot.Builder builder = BlockHudSnapshot.builder("bounded");
        BlockHudSnapshot empty = builder.build();
        for (int i = 0; i <= BlockHudSnapshot.MAX_ITEMS; i++) {
            builder.spriteItem("sprite", i, 1).bar("bar", 1, i, "").line("line");
        }
        BlockHudSnapshot full = builder.build();
        check(empty.items().isEmpty() && empty.lines().isEmpty() && empty.bars().isEmpty(), "immutable empty lists");
        check(full.items().size() == BlockHudSnapshot.MAX_ITEMS && full.bars().size() == BlockHudSnapshot.MAX_BARS
                && full.lines().size() == BlockHudSnapshot.MAX_LINES, "builder limits");
        check(full.equals(BlockHudSnapshot.decode(full.encode())), "full card round-trip");
        int overhead = BlockHudSnapshot.builder("").build().encode().length;
        String title = "a".repeat(65535);
        String subtitle = "b".repeat(BlockHudSnapshot.MAX_PAYLOAD_BYTES - overhead - title.length());
        BlockHudSnapshot exact = BlockHudSnapshot.builder(title).subtitle(subtitle).build();
        check(exact.encode().length == BlockHudSnapshot.MAX_PAYLOAD_BYTES, "exact byte limit");
        reject(() -> BlockHudSnapshot.builder(title).subtitle(subtitle + "b").build().encode());
        reject(() -> BlockHudSnapshot.builder(title).subtitle(subtitle).line("extra").build().encode());
    }

    private static void reject(Runnable action) {
        try {
            action.run();
            throw new AssertionError("invalid HUD accepted");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
