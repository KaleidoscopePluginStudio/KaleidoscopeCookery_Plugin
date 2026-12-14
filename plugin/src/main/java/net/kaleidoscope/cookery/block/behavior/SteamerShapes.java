package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.lib.block.StateBlockShape;
import net.momirealms.craftengine.core.block.property.Property;

/** The lid and the stove stand are visual only. All three server shapes use the same inset box. */
public final class SteamerShapes {
    private SteamerShapes() { }

    public static StateBlockShape create() {
        return new StateBlockShape("kaleidoscopecookery:steamer", state -> {
            Property<String> type = state.getProperty("type");
            return boxes(state.get(type));
        }, true);
    }

    static double[][] boxes(String type) {
        int height = SteamerBehavior.TYPE_DOUBLE.equals(type) ? 16 : 8;
        return new double[][] {{1, 0, 1, 15, height, 15}};
    }
}
