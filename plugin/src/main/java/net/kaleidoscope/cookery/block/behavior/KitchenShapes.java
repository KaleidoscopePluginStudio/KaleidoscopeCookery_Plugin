package net.kaleidoscope.cookery.block.behavior;

import java.util.List;
import net.kaleidoscope.lib.block.ClientShapes;
import net.kaleidoscope.lib.block.StateBlockShape;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.type.DoubleBlockHalf;
import net.momirealms.craftengine.core.util.Direction;
import org.bukkit.plugin.Plugin;

/** Cookery shapes in model pixels, baked once per state on CE reload. */
public final class KitchenShapes {
    private static final String NS = "kaleidoscopecookery:";

    private KitchenShapes() { }

    public static void add(Plugin plugin, List<StateBlockShape> shapes) {
        ClientShapes.instance().register(plugin, TeapotBehavior.class, OilPotBehavior.class, PotBehavior.class,
                ChoppingBoardBehavior.class, KitchenwareRacksBehavior.class, EnamelBasinBehavior.class,
                ShawarmaSpitBehavior.class, HangingStringBehavior.class, StockpotBehavior.class, FruitBasketBehavior.class);

        ClientShapes.instance().registerBlock(plugin, NS + "red_lantern");
        shapes.add(StateBlockShape.outlineOnly(NS + "red_lantern", new double[][]{{0, 0, 0, 16, 12, 16}}));

        // Keep the carrier's physics where a taller collision would roll back vanilla movement.
        shapes.add(StateBlockShape.outlineOnly(NS + "teapot", new double[][]{{3, 0, 3, 13, 6, 13}, {5, 6, 5, 11, 8, 11}}));
        shapes.add(StateBlockShape.outlineOnly(NS + "oil_pot", new double[][]{{5, 0, 5, 11, 10, 11}}));
        shapes.add(StateBlockShape.outlineOnly(NS + "pot", new double[][]{{2, 0, 2, 14, 4, 14}}));

        shapes.add(new StateBlockShape(NS + "chopping_board", state -> facing(state).axis() == Direction.Axis.Z
                ? new double[][]{{1, 0, 2, 15, 2, 14}} : new double[][]{{2, 0, 1, 14, 2, 15}}, true));
        shapes.add(new StateBlockShape(NS + "kitchenware_racks", state -> switch (facing(state)) {
            case NORTH -> new double[][]{{1, 9, 14, 15, 14, 16}};
            case SOUTH -> new double[][]{{1, 9, 0, 15, 14, 2}};
            case EAST -> new double[][]{{0, 9, 1, 2, 14, 15}};
            case WEST -> new double[][]{{14, 9, 1, 16, 14, 15}};
            default -> throw new IllegalArgumentException("Expected horizontal rack facing");
        }, true));
        shapes.add(new StateBlockShape(NS + "enamel_basin", state -> state.get(state.<Integer>getProperty("oil_level")) == 0
                ? new double[][]{{3, 0, 3, 13, 5, 13}, {2.5, 5, 2.5, 13.5, 6, 13.5}, {7, 6, 7, 9, 7, 9}}
                : new double[][]{{3, 0, 3, 13, 5, 13}}, true));
        shapes.add(new StateBlockShape(NS + "shawarma_spit", state -> state.get(state.<DoubleBlockHalf>getProperty("half")) == DoubleBlockHalf.LOWER
                ? new double[][]{{0, 0, 0, 16, 7, 16}, {6, 7, 6, 10, 16, 10}}
                : new double[][]{{0, 14, 0, 16, 16, 16}, {6, 0, 6, 10, 14, 10}}, true));
        for (String name : List.of("chili_ristra", "strung_mushrooms")) {
            shapes.add(new StateBlockShape(NS + name, state -> state.get(state.<Boolean>getProperty("is_head"))
                    ? new double[][]{{4, 2, 4, 12, 16, 12}} : new double[][]{{3.5, 0, 3.5, 12.5, 16, 12.5}}, false));
        }
        shapes.add(StateBlockShape.outlineOnly(NS + "stockpot", state -> new double[][]{
                {2, 0, 2, 14, state.get(state.<Boolean>getProperty("has_lid")) ? 9 : 5, 14}, {1, 5, 1, 15, 7, 15}}));
        shapes.add(StateBlockShape.outlineOnly(NS + "fruit_basket", state -> {
            int x = facing(state).axis() == Direction.Axis.Z ? 1 : 2, z = 3 - x;
            return new double[][]{{x, 0, z, 16-x, 1, 16-z}, {x, 1, z, x+1, 8, 16-z}, {15-x, 1, z, 16-x, 8, 16-z},
                    {x+1, 1, z, 15-x, 8, z+1}, {x+1, 1, 15-z, 15-x, 8, 16-z}};
        }));
    }

    private static Direction facing(ImmutableBlockState state) {
        return state.get(state.<Direction>getProperty("facing"), Direction.NORTH);
    }
}
