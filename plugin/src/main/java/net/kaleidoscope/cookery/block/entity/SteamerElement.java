package net.kaleidoscope.cookery.block.entity;

import ict.minesunshineone.cookery.recipe.IngredientModels;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplayPackets;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplaySet;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.world.WorldPosition;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaternionf;

/** Dynamic food only. CE owns the single constant basket display independently of these slots. */
public final class SteamerElement implements BlockEntityElement {
    private static final int SLOTS = 8;

    private final SteamerController controller;
    private final WorldPosition basePos;
    private final ItemDisplaySet display = new ItemDisplaySet(SLOTS);

    public SteamerElement(@NotNull SteamerController controller, @NotNull WorldPosition position) {
        this.controller = controller;
        this.basePos = position;
    }

    public void prepareUpdate() {
        prepareUpdate(controller.isCovered());
    }

    void prepareUpdate(boolean covered) {
        Item[] items = controller.getItems();
        int visibleSlots = covered ? 0 : controller.capacity();
        display.batch(batch -> {
            for (int i = 0; i < SLOTS; i++) {
                if (i >= visibleSlots || items[i].isEmpty()) {
                    batch.clear(i);
                    continue;
                }
                Item rendered = IngredientModels.STEAMER.display(items[i]);
                // The resolver returns the input itself when no replacement could be built.
                boolean custom = rendered != items[i];
                float lift = custom ? 7f / 16 : 0;
                ItemDisplayPackets packets = ItemDisplayPackets.at(basePos)
                        .item(rendered)
                        .scale(0.5f)
                        .translation((i % 2) * 0.3f - 0.15f, foodHeight(i) + lift,
                                ((i / 2) % 2) * 0.3f - 0.15f + lift)
                        .leftRotation(foodRotation(custom))
                        .itemTransform((byte) 8); // FIXED, unlike the basket's NONE
                int id = display.id(i);
                batch.setPackets(i, packets.spawn(id, display.uuid(i)), packets.meta(id));
            }
        });
    }

    static float foodHeight(int slot) {
        return (slot / 4) * 0.5f + 0.25f + (slot % 4) * 0.01f;
    }

    static Quaternionf foodRotation(boolean custom) {
        Quaternionf rotation = new Quaternionf().rotateZ((float) Math.toRadians(-35));
        if (!custom) rotation.rotateX((float) Math.toRadians(-90));
        // Cancel the extra Y half-turn applied by the vanilla ItemDisplay renderer.
        return rotation.rotateY((float) Math.PI);
    }

    @Override
    public void update(@NotNull Player player) {
        display.update(player);
    }

    @Override
    public void show(@NotNull Player player) {
        display.show(player);
    }

    @Override
    public void hide(@NotNull Player player) {
        display.hide(player);
    }
}
