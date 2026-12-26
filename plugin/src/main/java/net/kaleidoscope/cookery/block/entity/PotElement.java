package net.kaleidoscope.cookery.block.entity;
import net.kaleidoscope.cookery.util.FoliaUtil;

import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.scheduler.SchedulerTask;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.chunk.CEChunk;
import net.momirealms.craftengine.proxy.minecraft.network.protocol.game.ClientboundBundlePacketProxy;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaternionf;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplayPackets;
import net.kaleidoscope.cookery.block.entity.render.ItemDisplaySet;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

public final class PotElement implements BlockEntityElement {
    private static final int SLOTS = PotController.MAX_INGREDIENTS;

    private final PotController controller;
    private final WorldPosition basePos;
    private final ItemDisplaySet display = new ItemDisplaySet(SLOTS);
    private final float[] randomAngles = new float[SLOTS];
    private final List<SchedulerTask> animationTasks = new ArrayList<>();

    public PotElement(@NotNull PotController controller, @NotNull WorldPosition position) {
        this.controller = controller;
        this.basePos = position;
        refreshPackets();
    }

    @Override
    public void activate() {
        refreshPackets();
    }

    @Override
    public void deactivate() {
        cancelAnimationTasks();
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

    public void showIndex(Player player, int index) {
        display.update(player);
    }

    public void hideIndex(Player player, int index) {
        display.update(player);
    }

    public void hideAll(Player player) {
        display.hide(player);
    }

    // 烧焦时降低亮度
    public void updateBrightness(Player player, int brightness) {
        if (controller.stage() != PotStage.BURNT) return;
        List<Object> packets = new ArrayList<>();
        for (int i = 0; i < SLOTS; i++) {
            if (display.spawn(i) != null) {
                packets.add(ItemDisplayPackets.builder().brightness(brightness).meta(display.id(i)));
            }
        }
        if (!packets.isEmpty()) player.sendPacket(ClientboundBundlePacketProxy.INSTANCE.newInstance(packets), false);
    }

    private boolean shouldShowResult() {
        return (controller.stage() == PotStage.DONE || controller.stage() == PotStage.BURNT)
                && controller.resultCarrier() == null
                && !controller.result().isEmpty();
    }

    public void refreshSlotPacket(int index) {
        if (shouldShowResult()) {
            if (index != 0) {
                display.clear(index);
                return;
            }
            buildSlotPacket(0, controller.result());
            return;
        }
        List<Item> items = controller.ingredients();
        if (index >= items.size()) {
            display.clear(index);
            return;
        }
        buildSlotPacket(index, items.get(index));
    }

    private void buildSlotPacket(int index, Item item) {
        Random random = new Random(controller.seed() + index);
        float stackHeight = index * 0.025f;
        float angle = (float) Math.toRadians(index * 45 + random.nextFloat() * 90);
        this.randomAngles[index] = angle;

        ItemDisplayPackets packets = ItemDisplayPackets.at(basePos)
                .item(ict.minesunshineone.cookery.recipe.IngredientModels.POT.display(item))
                .scale(0.5f)
                .translation(0, stackHeight, 0)
                .rotation(angle)
                .interpolation(0, 0)
                .itemTransform((byte) 8);

        if (controller.stage() == PotStage.BURNT) {
            packets.brightness(burntBrightness(controller.currentTick(), controller.burntToCharcoalTime()));
        }
        display.setPackets(index, packets.spawn(display.id(index), display.uuid(index)), packets.meta(display.id(index)));
    }

    public void refreshPackets() {
        for (int i = 0; i < SLOTS; i++) refreshSlotPacket(i);
    }

    public static int burntBrightness(int currentTick, int totalBurnTime) {
        int brightness = Math.max(0, 15 - Math.min(15, (totalBurnTime - currentTick) / 26));
        return (brightness << 4) | (brightness << 20);
    }

    public void playStirFryAnimation() {
        CEChunk chunk = controller.blockEntity().world.getChunkAtIfLoaded(controller.blockEntity().pos.x >> 4, controller.blockEntity().pos.z >> 4);
        int ingredientCount = controller.ingredients().size();
        if (chunk == null || ingredientCount == 0) {
            return;
        }
        cancelAnimationTasks();

        // 动画开始时快照一次接收者 整段 8 帧复用 远处玩家不渲染动画就不发
        List<Player> recipients = TrackedPlayers.snapshotInRange(controller.blockEntity(), controller.animChunkRadius());

        ThreadLocalRandom random = ThreadLocalRandom.current();
        float[] jumpH = new float[ingredientCount];
        for (int i = 0; i < ingredientCount; i++) jumpH[i] = (i * 0.025f) + (0.3f + random.nextFloat() * 0.6f);
        int stepDuration = 3;
        var world = controller.blockEntity().world.world();
        org.bukkit.World expectedWorld = (org.bukkit.World) world.platformWorld();
        int chunkX = controller.blockEntity().pos.x >> 4;
        int chunkZ = controller.blockEntity().pos.z >> 4;

        for (int step = 1; step <= 8; step++) {
            final int currentStep = step;
            long delay = step == 1 ? 0 : stepDuration * (step - 1L);
            Runnable phaseRunnable = () -> {
                if (!controller.blockEntity().isValid()) {
                    return;
                }
                List<Object> packetList = new ArrayList<>();
                for (int i = 0; i < ingredientCount; i++) {
                    float stackHeight = i * 0.025f;
                    float h = getParabolaHeightForStep(currentStep, stackHeight, jumpH[i], jumpH[i] - stackHeight);
                    float xRot = currentStep == 8 ? -90 : -90 - (90 * currentStep);
                    Object metaPacket = ItemDisplayPackets.builder()
                            .translation(0, h, 0)
                            .leftRotation(new Quaternionf().rotateY(this.randomAngles[i]).rotateX((float) Math.toRadians(xRot)))
                            .interpolation(stepDuration, 0)
                            .meta(display.id(i));
                    packetList.add(metaPacket);
                }
                Object bundle = ClientboundBundlePacketProxy.INSTANCE.newInstance(packetList);
                for (Player p : recipients) {
                    if (isViewerReady(p, expectedWorld)) {
                        p.sendPacket(bundle, false);
                    }
                }
            };
            if (delay == 0) phaseRunnable.run();
            else animationTasks.add(FoliaUtil.runLater(phaseRunnable, delay, world, chunkX, chunkZ));
        }
        animationTasks.add(FoliaUtil.runLater(animationTasks::clear, stepDuration * 8L, world, chunkX, chunkZ));
    }

    private static boolean isViewerReady(Player p, org.bukkit.World expectedWorld) {
        if (!(p.platformPlayer() instanceof org.bukkit.entity.Player bp)) {
            return false;
        }
        return bp.isOnline() && bp.isValid() && bp.getWorld() == expectedWorld;
    }

    private float getParabolaHeightForStep(int step, float baseH, float topH, float range) {
        return switch (step) {
            case 1, 7 -> baseH + range * 0.4375f;
            case 2, 6 -> baseH + range * 0.7500f;
            case 3, 5 -> baseH + range * 0.9375f;
            case 4 -> topH;
            default -> baseH;
        };
    }

    private void cancelAnimationTasks() {
        animationTasks.forEach(task -> {
            if (task != null && !task.cancelled()) task.cancel();
        });
        animationTasks.clear();
    }
}
