package net.kaleidoscope.lib.hud;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.kaleidoscope.lib.effect.EffectCategory;
import net.momirealms.craftengine.core.util.Key;

/**
 * Binary wire codec for {@code ict_kaleidoscope:effect_sync/v1}.
 */
public final class EffectSyncWire {
    public static final int VERSION = 1;
    public static final int MAX_EFFECTS = 256;

    public static final int CATEGORY_BENEFICIAL = 0;
    public static final int CATEGORY_NEUTRAL = 1;
    public static final int CATEGORY_HARMFUL = 2;

    public record EffectEntry(
            String effectId,
            int amplifier,
            int remainingTicks,
            int category,
            int rgbColor,
            String displayName
    ) {
        public EffectEntry {
            Objects.requireNonNull(effectId, "effectId");
            amplifier = Math.max(0, Math.min(255, amplifier));
            remainingTicks = Math.max(0, remainingTicks);
            category = Math.max(CATEGORY_BENEFICIAL, Math.min(CATEGORY_HARMFUL, category));
            displayName = displayName == null ? "" : displayName;
        }
    }

    public record Packet(String sourceKey, List<EffectEntry> effects) {
        public Packet {
            sourceKey = sourceKey == null ? "" : sourceKey;
            effects = effects == null ? List.of() : List.copyOf(effects);
        }
    }

    private EffectSyncWire() { }

    public static int encodeCategory(EffectCategory category) {
        if (category == null) {
            return CATEGORY_NEUTRAL;
        }
        return switch (category) {
            case BENEFICIAL -> CATEGORY_BENEFICIAL;
            case NEUTRAL -> CATEGORY_NEUTRAL;
            case HARMFUL -> CATEGORY_HARMFUL;
        };
    }

    public static EffectCategory decodeCategory(int code) {
        return switch (code) {
            case CATEGORY_BENEFICIAL -> EffectCategory.BENEFICIAL;
            case CATEGORY_HARMFUL -> EffectCategory.HARMFUL;
            default -> EffectCategory.NEUTRAL;
        };
    }

    public static String translationKey(String effectId) {
        if (effectId == null || effectId.isEmpty()) {
            return "";
        }
        Key key = Key.of(effectId);
        return "effect." + key.namespace() + "." + key.value().replace('/', '.');
    }

    public static byte[] encode(String sourceKey, List<EffectEntry> effects) {
        Objects.requireNonNull(sourceKey, "sourceKey");
        List<EffectEntry> list = effects == null ? List.of() : effects;
        int count = Math.min(list.size(), MAX_EFFECTS);
        ByteArrayOutputStream out = new ByteArrayOutputStream(32 + count * 48);
        WireCodec.writeU8(out, VERSION);
        WireCodec.writeUtf8(out, sourceKey);
        WireCodec.writeU16(out, count);
        for (int i = 0; i < count; i++) {
            EffectEntry entry = list.get(i);
            WireCodec.writeUtf8(out, entry.effectId());
            WireCodec.writeU8(out, entry.amplifier());
            WireCodec.writeI32(out, entry.remainingTicks());
            WireCodec.writeU8(out, entry.category());
            WireCodec.writeI32(out, entry.rgbColor());
            WireCodec.writeUtf8(out, entry.displayName());
        }
        return out.toByteArray();
    }

    public static Packet decode(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return null;
        }
        ByteBuffer buf = ByteBuffer.wrap(payload);
        int version = WireCodec.readU8(buf);
        if (version != VERSION) {
            throw new IllegalArgumentException("Unsupported effect_sync version: " + version);
        }
        String sourceKey = WireCodec.readUtf8(buf);
        int count = WireCodec.readU16(buf);
        if (count > MAX_EFFECTS) {
            throw new IllegalArgumentException("Too many synced effects: " + count);
        }
        List<EffectEntry> effects = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String effectId = WireCodec.readUtf8(buf);
            int amplifier = WireCodec.readU8(buf);
            int remainingTicks = WireCodec.readI32(buf);
            int category = WireCodec.readU8(buf);
            int rgbColor = WireCodec.readI32(buf);
            String displayName = WireCodec.readUtf8(buf);
            effects.add(new EffectEntry(effectId, amplifier, remainingTicks, category, rgbColor, displayName));
        }
        return new Packet(sourceKey, effects);
    }
}
