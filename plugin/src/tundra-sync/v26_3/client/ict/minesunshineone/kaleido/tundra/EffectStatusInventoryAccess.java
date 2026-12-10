package ict.minesunshineone.kaleido.tundra;

import java.util.List;

/** Read-through view of the current native Boss event ownership, not a second lifetime cache. */
public interface EffectStatusInventoryAccess {
    List<EffectStatusOverlay.InventoryEntry> kaleido$inventoryEffects();
}
