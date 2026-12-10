package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.cookery.effect.compat.TundraSnowProjection;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagNetworkSerialization.NetworkPayload;
import java.util.Map;

/** Packet copy contract, independent from the owning-region integration fixture. */
public final class TundraSnowProjectionContract {
    private static final Identifier SNOW = Identifier.withDefaultNamespace("powder_snow_walkable_mobs");
    private static final Identifier OTHER = Identifier.withDefaultNamespace("test_unrelated");

    public static void main(String[] args) {
        var baseline = new NetworkPayload(Map.of(SNOW, IntList.of(2, 7), OTHER, IntList.of(9)));
        int player = 17;
        var projected = TundraSnowProjection.addLocalPlayer(baseline, player);
        require(projected != baseline && projected.tags().get(SNOW).equals(IntList.of(2, 7, player)), "only append the player");
        var marker = TundraSnowProjection.PREDICTION;
        var synthetic = TundraSnowProjection.SYNTHETIC_SNOW;
        require(projected.tags().get(synthetic).equals(IntList.of(player)) && !baseline.tags().containsKey(synthetic),
                "label just the fabricated membership on the recipient's copy");
        require(projected.tags().get(marker).equals(IntList.of(player)) && !baseline.tags().containsKey(marker), "mark only the recipient copy");
        var restored = TundraSnowProjection.restorable(baseline);
        require(restored.tags().get(marker).isEmpty() && restored.tags().get(synthetic).isEmpty() && restored.tags().get(SNOW).equals(IntList.of(2,7)) &&
                TundraSnowProjection.restorable(restored) == restored, "restore original snow and explicitly clear readiness");
        var authorityAllowsPlayer = new NetworkPayload(Map.of(SNOW, IntList.of(player), marker, IntList.of(99), synthetic, IntList.of(player)));
        var cleaned = TundraSnowProjection.restorable(authorityAllowsPlayer);
        require(cleaned.tags().get(marker).isEmpty() && cleaned.tags().get(SNOW).equals(IntList.of(player)) &&
                TundraSnowProjection.addLocalPlayer(cleaned, player).tags().get(marker).equals(IntList.of(player)),
                "reserved marker is set by authoritative effect, independent of vanilla snow membership");
        require(TundraSnowProjection.addLocalPlayer(cleaned, player).tags().get(synthetic).isEmpty(),
                "datapack membership must remain visible to other players during the recipient's effect");
        require(projected.tags().get(OTHER).equals(baseline.tags().get(OTHER)), "preserve unrelated membership");
        require(baseline.tags().get(SNOW).equals(IntList.of(2, 7)), "do not change authority");
        require(TundraSnowProjection.addLocalPlayer(projected, player) == projected, "do not duplicate the player");
        require(TundraSnowProjection.addLocalPlayer(baseline, -1) == baseline, "reject invalid network ID");
        var omitted = new NetworkPayload(Map.of(OTHER, IntList.of(7)));
        var empty = TundraSnowProjection.restorable(omitted);
        require(!omitted.tags().containsKey(SNOW) && empty.tags().get(SNOW).isEmpty() && empty.tags().get(OTHER).equals(IntList.of(7)),
                "explicitly clear an overlay after an authoritative removal");
        var sibling = new NetworkPayload(Map.of(OTHER, IntList.of(40)));
        var original = new ClientboundUpdateTagsPacket(Map.of(Registries.ENTITY_TYPE, baseline, Registries.BLOCK, sibling));
        var changed = TundraSnowProjection.replaceEntityTypes(original, projected);
        require(changed.tags().get(Registries.BLOCK) == sibling && changed.tags().get(Registries.ENTITY_TYPE) == projected &&
                original.tags().get(Registries.ENTITY_TYPE) == baseline, "keep sibling registries and source packet");
        require(TundraSnowProjection.replaceEntityTypes(original, baseline) == original, "no-op keeps packet identity");
        var siblingOnly = new ClientboundUpdateTagsPacket(Map.of(Registries.BLOCK, sibling));
        require(TundraSnowProjection.replaceEntityTypes(siblingOnly, projected) == siblingOnly, "no injection into unrelated updates");
        System.out.println("TUNDRA_SNOW_PROJECTION_CONTRACT_PASS");
    }

    private static void require(boolean value, String why) {
        if (!value) throw new AssertionError(why);
    }
}
