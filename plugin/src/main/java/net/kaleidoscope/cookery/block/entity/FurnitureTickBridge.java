package net.kaleidoscope.cookery.block.entity;

import net.momirealms.craftengine.core.entity.furniture.Furniture;
import net.momirealms.craftengine.core.entity.furniture.behavior.FurnitureController;
import net.momirealms.craftengine.core.entity.furniture.tick.FurnitureTicker;

/** Both CE callback descriptors in one class. No reflective dispatch on the tick path. */
@SuppressWarnings("rawtypes")
record FurnitureTickBridge(FurnitureController owner, Runnable action) implements FurnitureTicker {
    // CE 26.11 passes the controller (which may be a composite).
    public void tick(Furniture furniture, FurnitureController controller) {
        if (furniture == owner.furniture()) tick();
    }

    // CE 26.12 binds the owner when constructing its ticker.
    public void tick() { action.run(); }
}
