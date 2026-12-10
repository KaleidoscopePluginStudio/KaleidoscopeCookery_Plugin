package ict.minesunshineone.kaleido.tundra;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.UUID;

public final class TundraPredictionWireContract {
    public static void main(String[] args) {
        Object first = new Object();
        Object other = new Object();
        TundraPredictionWire.Session gate = new TundraPredictionWire.Session();
        require(!gate.enabled(first), "no handshake by default");
        gate.accept(first, first, true, List.of(159), null, 159);
        require(gate.enabled(first) && !gate.enabled(other), "only the signalling listener may project");
        gate.accept(first, first, false, null, null, 159);
        require(gate.enabled(first), "unrelated registries do not invalidate prediction");
        gate.accept(other, first, true, List.of(), null, 159);
        require(gate.enabled(first), "retired gameplay listener does not disable the current listener");
        gate.accept(first, other, true, List.of(159), null, 159);
        require(!gate.enabled(other), "queued foreign snapshot cannot enable a new connection");
        gate.accept(other, other, true, List.of(159), null, 159);
        require(gate.enabled(other) && !gate.enabled(first), "second connection needs its own authoritative state");
        gate.accept(other, other, true, List.of(), null, 159);
        require(!gate.enabled(other), "explicit restore clears");
        gate.accept(other, other, true, List.of(159, 159), List.of(159), 159);
        require(!gate.enabled(other), "reject malformed marker");
        gate.accept(other, other, true, List.of(159), null, 159);
        gate.accept(other, other, true, null, null, 159);
        require(!gate.enabled(other) && !gate.enabled(null), "missing marker in authoritative entity snapshot clears");
        gate.accept(first, first, true, List.of(159), List.of(159), 159);
        require(gate.syntheticSnow(first) && !gate.syntheticSnow(other), "synthetic tag suppression only on its own active listener");
        gate.accept(first, first, true, List.of(159), List.of(), 159);
        require(gate.enabled(first) && !gate.syntheticSnow(first), "active state without synthetic membership preserves datapack tags");
        gate.accept(first, first, true, List.of(159), List.of(159, 159), 159);
        require(!gate.syntheticSnow(first), "reject a malformed synthetic tag without disabling active prediction");
        gate.accept(first, first, true, List.of(), List.of(159), 159);
        require(!gate.syntheticSnow(first), "no masking from synthetic marker alone");
        UUID uuid = UUID.fromString("12345678-abcd-ef00-1234-000000000abc");
        TundraPredictionWire.Tracked on = new TundraPredictionWire.Tracked(644, uuid, true);
        TundraPredictionWire.Tracked off = new TundraPredictionWire.Tracked(644, uuid, false);
        require(on.equals(TundraPredictionWire.Tracked.read(on.encode())) && off.equals(TundraPredictionWire.Tracked.read(off.encode())),
                "track identity and both transitions losslessly");
        byte[] bad = on.encode();
        bad[bad.length - 1] = 2;
        require(TundraPredictionWire.Tracked.read(bad) == null && TundraPredictionWire.Tracked.read(new byte[0]) == null &&
                TundraPredictionWire.Tracked.read(new byte[22]) == null, "malformed updates are never interpreted as actor state");
        TundraPredictionWire.SelfEffect numb = new TundraPredictionWire.SelfEffect();
        Object local = new Object();
        Object replacement = new Object();
        numb.accept(other, first, local, 644, uuid, on.encode());
        numb.accept(first, first, local, 645, uuid, on.encode());
        numb.accept(first, first, local, 644, UUID.randomUUID(), on.encode());
        numb.accept(first, first, local, 644, uuid, bad);
        require(!numb.enabled(first, local), "numb ignores old connection, foreign entity and malformed payloads");
        numb.accept(first, first, local, 644, uuid, on.encode());
        require(numb.enabled(first, local) && !numb.enabled(first, replacement) && !numb.enabled(other, local),
                "numb bound to both current connection and local entity instance");
        numb.accept(other, first, local, 644, uuid, new byte[0]);
        require(numb.enabled(first, local), "stale reset cannot turn off the current view");
        numb.accept(first, first, local, 644, uuid, off.encode());
        require(!numb.enabled(first, local), "off transition clears");
        numb.accept(first, first, replacement, 644, uuid, on.encode());
        require(numb.enabled(first, replacement), "same connection can rebind after player replacement");
        numb.accept(first, first, replacement, 644, uuid, new byte[0]);
        require(!numb.enabled(first, replacement), "server shutdown clears");
        double theta = TundraPredictionWire.numbAngle(1234567890L);
        require(theta == 1234567890L * 0.0000000022D && TundraPredictionWire.numbX(0) == 24f &&
                TundraPredictionWire.numbY(0) == 0f && TundraPredictionWire.numbY(Math.PI / 2) == 24f &&
                Math.abs(Math.hypot(TundraPredictionWire.numbX(theta), TundraPredictionWire.numbY(theta)) - 24.0) < 2e-6,
                "numb moves in the original GUI-pixel circle and phase");
        require(TundraPredictionWire.speed(0.60f) == 1.3f && TundraPredictionWire.speed(0.98f) == 1.11f &&
                TundraPredictionWire.speed(0.989f) == 1.1055f, "exact Java-float source coefficients");
        require(TundraPredictionWire.tipsyRoll(0) == 0.3f && TundraPredictionWire.tipsyRoll(30.5) > 0 &&
                TundraPredictionWire.tipsyRoll(95.5) < 0 && Math.abs(TundraPredictionWire.tipsyRoll(100.25)) <= 1f,
                "Tavern camera roll retains the source waves and fractional tick");
        AlternateSkewerClock skewer = new AlternateSkewerClock();
        require(skewer.reconcile(null, 100, 100) == 100 && !skewer.adjusted(), "no speculative branch");
        require(skewer.reconcile("alt-first", 100, 96) == 86 && skewer.adjusted(), "same elapsed offset");
        require(skewer.reconcile("alt-first", 100, 81) == 81, "no double correction");
        require(skewer.reconcile(null, 100, 70) == 80 && !skewer.adjusted(), "stack refresh removing marker restores baseline");
        require(skewer.reconcile("alt-first", 100, 97) == 97, "retired marker cannot restart correction");
        require(skewer.reconcile("alt-second", 100, 8) == 8 && !skewer.adjusted(), "too late cannot skip native end");
        require(skewer.reconcile("alt-third", 90, 89) == 89 && !skewer.adjusted(), "do not override an already correct component");
        require(skewer.reconcile("alt-fourth", 100, 95) == 85 && skewer.adjusted(), "fresh token can correct a new use");
        skewer.stopped();
        require(skewer.reconcile("alt-fourth", 100, 100) == 100 && !skewer.adjusted(), "stop cannot reuse a stale marker");
        pressStrike(uuid);
        System.out.println("TUNDRA_PREDICTION_WIRE_CONTRACT_PASS");
    }

    private static void pressStrike(UUID uuid) {
        byte[] cue = ByteBuffer.allocate(OilPressMotion.WIRE_BYTES)
                .putInt(210)
                .putLong(uuid.getMostSignificantBits())
                .putLong(uuid.getLeastSignificantBits())
                .putInt(140)
                .putInt(402)
                .array();
        require(new OilPressMotion.Strike(210, uuid, 140, 402).equals(OilPressMotion.Strike.read(cue)),
                "strike handshake and actor identity");
        ByteBuffer.wrap(cue).putInt(cue.length - Integer.BYTES, -2);
        require(OilPressMotion.Strike.read(cue) == null && OilPressMotion.Strike.read(new byte[29]) == null
                && OilPressMotion.Strike.read(null) == null, "invalid strike body ignored");
        OilPressMotion.Clock clock = new OilPressMotion.Clock();
        require(clock.fraction(50, 0) < 0 && clock.accept(140, 50), "new actor has no speculative strike");
        require(!clock.accept(140, 51) && !clock.accept(139, 52) && clock.fraction(50, 0) == 0,
                "stale or duplicate cue cannot restart animation");
        require(clock.fraction(55, 0.5F) == 5.5F / 9F && clock.fraction(56, 0) == 6F / 9F && clock.fraction(59, 0) < 0,
                "six-tick impact, fractional recovery and tick-nine expiry");
        OilPressMotion.ToolPose strike = OilPressMotion.firstPerson(clock.fraction(56, 0));
        require(close(strike.x(), 0) && close(strike.y(), -0.26F) && close(strike.z(), -0.96F)
                && close(strike.xRot(), 36F) && close(strike.scale(), 1.35F), "first-person original impact pose");
        OilPressMotion.ToolPose third = OilPressMotion.thirdPerson(clock.fraction(56, 0), true);
        require(close(third.y(), 0.46F) && close(third.z(), -0.54F) && close(third.xRot(), 90F)
                && close(OilPressMotion.arm(6F / 9F, 0.5F), -0.72F), "original third-person strike pose");
        require(close(OilPressMotion.thirdPerson(1, true).x(), -0.34F) && close(OilPressMotion.thirdPerson(1, false).x(), 0.34F)
                && close(OilPressMotion.firstPerson(1).xRot(), 0) && close(OilPressMotion.arm(1, 0.5F), 0.5F),
                "handed recovery and return to unmodified pose");
    }

    private static boolean close(float a, float b) {
        return Math.abs(a - b) < 1E-5F;
    }

    private static void require(boolean accepted, String detail) {
        if (!accepted) {
            throw new AssertionError(detail);
        }
    }
}
