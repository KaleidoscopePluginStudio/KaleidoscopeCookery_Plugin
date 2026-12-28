package ict.minesunshineone.cookery.teabanner;

import net.kaleidoscope.cookery.block.entity.render.ItemDisplayPackets;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplaySet;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.WorldPosition;
import org.joml.Quaternionf;

/** Use original texture sheets; models are baked from the source floor and wall geometry. */
final class TeaBannerElement implements BlockEntityElement {
    private final TeaBannerController controller;
    private final ItemDisplaySet display = new ItemDisplaySet(2);

    TeaBannerElement(TeaBannerController controller) { this.controller = controller; }

    void refresh() {
        boolean wall = TeaBannerBehavior.wall(controller.blockEntity().blockState);
        var kind = wall ? "wall" : "floor";
        var content = controller.content();
        // ItemDisplay adds a half turn to the south-facing model, including the wall bracket.
        int yaw = switch (controller.facing()) {
            case WEST -> -90; case NORTH -> 180; case EAST -> 90; default -> 0;
        };
        var rotation = new Quaternionf().rotateY((float)Math.toRadians(yaw + 180));
        set(0, wall, rotation, kind + "/base/" + content.colorName());
        set(1, wall, rotation, kind + "/pattern/" + content.patternName());
    }
    private void set(int i, boolean wall, Quaternionf rotation, String model) {
        var item = InventoryUtils.createOrEmpty(Key.of("show:kaleidoscopecookery/tea_banner/"+model));
        if (item.isEmpty()) { display.clear(i); return; }
        // Culling starts at the display's feet. Anchor both layers at the lowest
        // edge of the quarter-scale models, then restore their shared block center.
        var pos = controller.blockEntity().pos;
        float lift = wall ? 39f / 16 : .5f;
        var origin = new WorldPosition(null, pos.x() + .5, pos.y() + .5 - lift, pos.z() + .5);
        var packets = ItemDisplayPackets.at(origin)
                .cullingBounds(wall ? 4 : 2, wall ? 3 : 65f / 16)
                .translation(0, lift, 0).item(item).scale(4).itemTransform((byte) 0).leftRotation(rotation);
        display.setPackets(i, packets.spawn(display.id(i), display.uuid(i)), packets.meta(display.id(i)));
    }
    @Override public void activate() { refresh(); }
    @Override public void show(Player player) { display.show(player); }
    @Override public void update(Player player) { display.update(player); }
    @Override public void hide(Player player) { display.hide(player); }
}
