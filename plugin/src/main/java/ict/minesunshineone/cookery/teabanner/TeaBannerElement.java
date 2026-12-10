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
        var entity = controller.blockEntity();
        var state = entity.blockState;
        var kind = TeaBannerBehavior.wall(state) ? "wall" : "floor";
        var center = new WorldPosition(null, entity.pos.x()+.5, entity.pos.y()+.5, entity.pos.z()+.5);
        var content = controller.content();
        // Models already contain the south-facing original pose and are normalized at quarter scale.
        int yaw = switch (TeaBannerBehavior.facing(state)) {
            case WEST -> -90; case NORTH -> 180; case EAST -> 90; default -> 0;
        };
        var rotation = new Quaternionf().rotateY((float)Math.toRadians(yaw));
        set(0, center, rotation, kind+"/base/"+content.colorName());
        set(1, center, rotation, kind+"/pattern/"+content.patternName());
    }
    private void set(int i, WorldPosition at, Quaternionf rotation, String model) {
        var item = InventoryUtils.createOrEmpty(Key.of("show:kaleidoscopecookery/tea_banner/"+model));
        if (item.isEmpty()) { display.clear(i); return; }
        var packets = ItemDisplayPackets.at(at).item(item).scale(4).itemTransform((byte) 0).leftRotation(rotation);
        display.setPackets(i, packets.spawn(display.id(i), display.uuid(i)), packets.meta(display.id(i)));
    }
    @Override public void activate() { refresh(); }
    @Override public void show(Player player) { display.showSlot(player,0); display.showSlot(player,1); }
    @Override public void update(Player player) { show(player); }
    @Override public void hide(Player player) { display.removeAll(player); }
}
