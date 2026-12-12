package ict.minesunshineone.kaleido.tundra;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.world.BossEvent;

/** Local Mojang-named 26.3 contract for the invisible compatible HUD marker. */
public final class EffectStatusInventoryContract {
    private static LerpingBossEvent row(String header, String effect, String clock) {
        var title = Component.empty();
        if (header != null) {
            title.withStyle(style -> style.withInsertion(header));
        }
        var glyph = Component.literal("x");
        if (effect != null) {
            glyph.withStyle(style -> style.withInsertion(effect));
        }
        title.append(glyph).append(Component.literal(clock));
        return new LerpingBossEvent(UUID.randomUUID(), title, 0f, BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.PROGRESS, false, false, false);
    }

    private static void check(boolean value) {
        if (!value) {
            throw new AssertionError();
        }
    }

    public static void main(String[] args) {
        EffectStatusOverlay decoder = new EffectStatusOverlay();
        String marker = "ict_kaleidoscope:effect_hud/v1";
        String slot = "ict_kaleidoscope:status_effect/v1/";
        LerpingBossEvent good = row(marker, slot + "kaleidoscope_tavern:vision/2", " 3 11:50");
        var namedTitle = Component.empty().withStyle(style -> style.withInsertion(marker))
                .append(Component.literal("x").withStyle(style -> style.withInsertion(slot + "kaleidoscopecookery:warmth/0")))
                .append(Component.literal(" ").append(Component.translatableWithFallback("effect.kaleidoscopecookery.warmth", "Warmth")))
                .append(Component.literal(" 4:59"));
        LerpingBossEvent namedGood = new LerpingBossEvent(UUID.randomUUID(), namedTitle, 0f, BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.PROGRESS, false, false, false);
        LerpingBossEvent legacy = row(marker, null, " 0:20");
        LerpingBossEvent ordinary = row(null, slot + "kaleidoscope_tavern:vision/2", " 3 11:50");
        LerpingBossEvent forgedVanilla = row(marker, slot + "minecraft:speed/0", " 0:20");
        LerpingBossEvent badLevel = row(marker, slot + "kaleidoscope_tavern:vision/256", " 257 0:20");
        LerpingBossEvent wrongLabel = row(marker, slot + "kaleidoscope_tavern:vision/2", " 2 11:50");
        List<EffectStatusOverlay.InventoryEntry> decoded = decoder.inventory(List.of(legacy, ordinary, forgedVanilla, badLevel, wrongLabel, good, good, namedGood));
        check(decoded.size() == 2 && decoded.getFirst().id().toString().equals("kaleidoscope_tavern:vision"));
        check(decoded.getFirst().amplifier() == 2 && decoded.getFirst().time().equals("11:50"));
        check(decoded.get(1).id().toString().equals("kaleidoscopecookery:warmth") && decoded.get(1).amplifier() == 0 && decoded.get(1).time().equals("4:59"));
        check(decoder.ordinary(List.of(legacy, ordinary, good, namedGood)).equals(List.of(ordinary)));
        Language original = Language.getInstance();
        Language.inject(new Language() {
            private final Map<String, String> texts = Map.of(
                    "effect.kaleidoscope_tavern.vision", "Vision",
                    "effect.kaleidoscopecookery.tundra_strider", "Tundra Strider"
            );

            @Override
            public String getOrDefault(String key, String fallback) {
                return this.texts.getOrDefault(key, fallback);
            }

            @Override
            public boolean has(String key) {
                return this.texts.containsKey(key);
            }

            @Override
            public boolean isDefaultRightToLeft() {
                return false;
            }

            @Override
            public net.minecraft.util.FormattedCharSequence getVisualOrder(FormattedText text) {
                return original.getVisualOrder(text);
            }
        });
        try {
            check(EffectStatusNames.name(Identifier.parse("kaleidoscope_tavern:vision"), "en_us").getString().equals("Vision"));
            check(EffectStatusNames.name(Identifier.parse("kaleidoscopecookery:tundra_strider"), "en_us").getString().equals("Tundra Strider"));
        } finally {
            Language.inject(original);
        }
        System.out.println("EFFECT_STATUS_INVENTORY_WIRE_PASS");
    }
}
