package ict.minesunshineone.cookery.bambootray;

import net.kaleidoscope.cookery.block.entity.render.ItemDisplayPackets;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplaySet;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.world.WorldPosition;
import org.joml.Quaternionf;

import java.util.Random;

/** Stable source slot positions, number of copies, scale and legacy random rotation. */
final class BambooTrayElement implements BlockEntityElement {
    private final BambooTrayController controller;
    private final ItemDisplaySet display = new ItemDisplaySet(20);

    BambooTrayElement(BambooTrayController controller) { this.controller=controller; }
    void refresh() {
        net.momirealms.craftengine.core.world.BlockPos p = this.controller.blockEntity().pos;
        long seed = ((p.x() & 0x3ffffffL) << 38) | ((p.z() & 0x3ffffffL) << 12) | (p.y() & 0xfffL);
        this.display.batch(batch -> {
            for (int slot = 0; slot < 4; slot++) {
                net.momirealms.craftengine.core.item.Item item = this.controller.item(slot);
                int copies = BambooTrayRules.visibleCopies(item.count());
                Random rng = new Random(seed + slot * 31L);
                for (int copy = 0; copy < 5; copy++) {
                    int index = slot * 5 + copy;
                    if (copy >= copies) {
                        if (batch.spawn(index) != null) {
                            batch.clear(index);
                        }
                        continue;
                    }
                    double x = p.x() + ((slot & 1) == 0 ? .25 : .75) + (rng.nextDouble() - .5) * .1;
                    double z = p.z() + ((slot & 2) == 0 ? .25 : .75) + (rng.nextDouble() - .5) * .1;
                    WorldPosition at = new WorldPosition(null, x, p.y() + .14 + copy * .01 + slot * .005, z);
                    Quaternionf rotation = new Quaternionf().rotateX((float) (Math.PI / 2)).rotateZ(rng.nextFloat() * (float) (2 * Math.PI));
                    ItemDisplayPackets packet = ItemDisplayPackets.at(at).item(item).scale(.5f).itemTransform((byte) 8).leftRotation(rotation);
                    batch.setPackets(index, packet.spawn(this.display.id(index), this.display.uuid(index)), packet.meta(this.display.id(index)));
                }
            }
        });
    }
    @Override public void activate() {refresh();}
    @Override public void show(Player player) {display.show(player);}
    @Override public void update(Player player) {display.update(player);}
    @Override public void hide(Player player) {display.hide(player);}
}
