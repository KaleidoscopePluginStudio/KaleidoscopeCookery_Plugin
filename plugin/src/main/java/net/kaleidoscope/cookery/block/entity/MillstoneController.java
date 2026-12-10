package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;

import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.EventUtils;
import net.kaleidoscope.cookery.util.FoliaUtil;
import net.kaleidoscope.cookery.util.Hands;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.util.Localization;
import net.kaleidoscope.cookery.util.MessageKeys;
import net.kaleidoscope.cookery.api.MillstoneAnimals;
import net.kaleidoscope.cookery.block.behavior.MillstoneBehavior;
import net.kaleidoscope.cookery.block.entity.render.Particles;

import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.furniture.Furniture;
import net.momirealms.craftengine.core.entity.furniture.behavior.FurnitureController;
import net.momirealms.craftengine.core.entity.furniture.element.FurnitureElement;
import net.momirealms.craftengine.core.entity.furniture.hitbox.FurnitureHitBox;
import net.momirealms.craftengine.core.entity.furniture.tick.FurnitureTicker;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.Config;
import net.momirealms.craftengine.core.sound.SoundSource;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.UUIDUtils;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.context.InteractEntityContext;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.ListTag;
import net.momirealms.craftengine.libraries.nbt.Tag;
import net.kaleidoscope.cookery.api.event.MillstoneGrindCompleteEvent;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.ApplianceFoodRegistry;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.recipe.CookingPlan;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.GameMode;
import org.bukkit.Particle;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.Inventory;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

public class MillstoneController extends FurnitureController {

    public static final ConcurrentHashMap<UUID, MillstoneController> ACTIVE_ANIMAL_PULLERS = new ConcurrentHashMap<>();

    // 拴绳生物搜索半径 原版拴绳超过 10 格就断 20 足够覆盖
    private static final double LEASH_SEARCH_RADIUS = 20;
    // 上面半径换算成区块 用于扫描前的 region 归属校验 切比雪夫距离
    private static final int LEASH_SEARCH_CHUNK_RADIUS = ((int) LEASH_SEARCH_RADIUS >> 4) + 1;

    // 当前拉磨生物的拉一圈秒数与绕磨半径，按各自档案
    private float currentSeconds = (float) MillstoneAnimals.PLAYER_SECONDS;
    private float currentRadius = (float) MillstoneAnimals.DEFAULT_ORBIT_RADIUS;

    // 磨盘空转时驴骡自动投料的检查间隔
    private static final int RESTORE_INTERVAL = 20;
    private static final int SOURCE_FEED_INTERVAL = 10;
    private static final int SOURCE_UNBOUND_WORK_TICKS = 200;
    private static final float SOURCE_ORBIT_RADIUS = 2.0f;

    // 生物匀速拉磨 视觉旋转每隔几 tick 更新一次
    private static final int VISUAL_UPDATE_INTERVAL = 5;
    // 玩家推磨速度不可预测 视觉间隔越长手感越滞后 这里换成两 tick 一发
    private static final int PUSH_VISUAL_INTERVAL = 2;

    // 每 tick 朝目标推进的比例与位移上限
    private static final double STEP_FACTOR = 0.8;
    private static final double MAX_STEP = 0.25;
    // 位移小于这个平方值就不更新朝向 免得原地抖动
    private static final double YAW_UPDATE_EPSILON = 1e-6;

    // 轨道点相对磨心的侧向偏移 orbitOffset 与其反解共用
    private static final float ORBIT_LATERAL_OFFSET = -0.5f;
    // 原版玩家碰撞箱半宽 换算成接触判定的角宽度
    private static final double PLAYER_HALF_WIDTH = 0.3;
    // 站上磨盘本身不算推磨
    private static final double PUSH_MIN_RADIUS = 0.8;
    // 接触环带在杆长之外再放宽的距离 站到杆梢外侧一点也还算摸着
    private static final float PUSH_RADIUS_MARGIN = 0.6f;
    // 磨杆挂在 y+0.9 只要玩家脚下与磨底盘同高就必然落在身体高度内
    private static final double PUSH_MAX_HEIGHT_DIFF = 1.0;
    // 磨杆扫开旁观者的施力间隔
    private static final int SHOVE_INTERVAL = 4;
    // 研磨粒子与音效的发包间隔 粒子错开 2 tick 免得与音效撞在同一 tick
    private static final int GRIND_PARTICLE_INTERVAL = 5;
    private static final int GRIND_PARTICLE_PHASE = 2;
    private static final int GRIND_SOUND_INTERVAL = 25;
    private static final int GRIND_PARTICLE_COUNT = 5;
    // 成品出料口相对磨心的水平偏移与高度 抛出速度按发射器的手感定
    private static final double EJECT_OFFSET = 0.6;
    private static final double EJECT_HEIGHT = 1.0;
    private static final double EJECT_SPEED = 0.25;
    private static final double EJECT_LIFT = 0.12;
    // 喷出的成品给玩家留出的拾取延迟
    private static final int EJECT_PICKUP_DELAY = 10;
    // 摘绳掉出的拴绳的搜索范围 与刚落地的判定阈值 收绳任务最迟下一 tick 执行
    private static final double LEAD_DROP_SEARCH_RADIUS = 1;
    private static final int LEAD_DROP_SEARCH_CHUNK_RADIUS = 1;
    private static final int FRESH_DROP_MAX_TICKS = 2;

    private int pushVisualTick;
    private boolean pushVisualPending;
    // 接触判定每 tick 每个追踪玩家读一次坐标 getLocation 每次都新建 复用同一个游标
    private final Location scratchLoc = new Location(null, 0, 0, 0);
    private BoundingBox contactFootprint;
    // 最近一次推磨的玩家 只用于产出事件的归属 不落盘
    private UUID lastPusher;

    private UUID pendingAnimalUUID = null;
    private UUID pullingAnimalId;
    private boolean savedAnimalWasAI = true;
    private boolean savedAnimalHadGravity = true;
    private boolean sourceOrbit;
    private int sourceWorkPeriod = SOURCE_UNBOUND_WORK_TICKS;
    private int sourceBatchPeriod = SOURCE_UNBOUND_WORK_TICKS;
    private boolean leadEscrowed;
    private AnimalMovement animalMovement;
    private boolean loaded = true;

    // Future 回调只写这份移动结果；所有磨盘/槽位变更仍由家具区域 tick 提交。
    private static final class AnimalMovement {
        final float targetAngle;
        final float degrees;
        volatile boolean complete;
        boolean successful;

        AnimalMovement(float targetAngle, float degrees) {
            this.targetAngle = targetAngle;
            this.degrees = degrees;
        }

        void finish(boolean successful) {
            this.successful = successful;
            this.complete = true;
        }
    }

    private final MillstoneBehavior behavior;
    private final MillstoneElement element;

    private boolean animating = false;
    private int rawTick = 0;
    private float orbitAngle = 0f;
    private float currentAngle = 0f;

    private LivingEntity pullingAnimal = null;
    private Object pullingAnimalRaw = null;
    private int lastCheckedBlockX = Integer.MIN_VALUE;
    private int lastCheckedBlockY = Integer.MIN_VALUE;
    private int lastCheckedBlockZ = Integer.MIN_VALUE;
    private int standCheckCooldown = 0;
    private boolean animalWasAI = true;
    private boolean animalHadGravity = true;

    private static final String DATA_KEY = "kaleidoscopecookery:millstone";
    private static final String K_ANIMATING = "animating";
    private static final String K_ORBIT_ANGLE = "orbit_angle";
    private static final String K_CURRENT_ANGLE = "current_angle";
    private static final String K_ANIM_SECONDS = "anim_seconds";
    private static final String K_RAW_TICK = "raw_tick";
    private static final String K_ANIMAL_UUID = "animal_uuid";
    private static final String K_ANIMAL_WAS_AI = "animal_was_ai";
    private static final String K_ANIMAL_HAD_GRAVITY = "animal_had_gravity";
    private static final String K_SOURCE_ORBIT = "source_orbit";
    private static final String K_SOURCE_WORK_PERIOD = "source_work_period";
    private static final String K_SOURCE_BATCH_PERIOD = "source_batch_period";
    private static final String K_LEAD_ESCROWED = "lead_escrowed";
    private static final String K_GRIND_ITEMS = "grind_items";
    private static final String K_OUTPUT_ITEMS = "output_items";
    private static final String K_GRIND_DATA_VERSION = "grind_data_version";
    private static final String K_SLOT = "slot";
    private static final String K_ITEM = "item";
    // 旧键 progress 存的是整圈数 语义已换成角度 换键让旧档从 0 重来 不做兼容
    private static final String K_PROGRESS = "progress_degrees";
    private static final String K_ROTATIONS = "rotations";
    private static final String K_PROCESSING_PLAN = "processing_plan";
    private static final String K_PROCESSING_BLOCKED = "processing_blocked";

    // 接触判定使用的初始基准角
    private final float orbitBaseDeg;

    public static final int GRIND_SLOTS = 8;
    private final Item[] grindItems = new Item[GRIND_SLOTS];
    private final MillstoneOutputBuffer outputs = new MillstoneOutputBuffer();
    private boolean completingBatch;
    // 非空槽数 grindIsEmpty 每 tick 都要问 别每次扫一遍八个槽
    private int filledSlots;
    // grindDegrees 该槽已研磨的角度 requiredRotations 该料产出所需圈数
    // 按角度累计而不是数 orbitAngle 跨 360 的次数 后者会让新放入的料白蹭上一轮的剩余角度
    private final float[] grindDegrees = new float[GRIND_SLOTS];
    private final int[] requiredRotations = new int[GRIND_SLOTS];
    private final CookingPlan[] cookingPlans = new CookingPlan[GRIND_SLOTS];
    private final boolean[] processingBlocked = new boolean[GRIND_SLOTS];

    public MillstoneController(Furniture furniture, MillstoneBehavior behavior) {
        super(furniture);
        this.behavior = behavior;
        Arrays.fill(this.grindItems, Item.empty());
        this.element = new MillstoneElement(this, furniture.position());

        double furnitureRad = Math.toRadians(-furniture.position().yRot());
        double base = Math.atan2(-behavior.pushBarLength, ORBIT_LATERAL_OFFSET);
        this.orbitBaseDeg = (float) Math.toDegrees(furnitureRad + base) - behavior.pushAngleOffset;
    }

    public MillstoneBehavior behavior() {
        return behavior;
    }

    public boolean canGrind(Item item) {
        return ApplianceFoodRegistry.instance().isAllowed(ApplianceType.MILLSTONE, item.id());
    }

    public boolean tryAddGrind(Item item) {
        return tryAddBatch(item, 1);
    }

    private boolean tryAddBatch(Item item, int count) {
        if (count < 1 || count > GRIND_SLOTS || ItemUtils.isEmpty(item)
                || count > item.count() || !grindIsEmpty() || !outputs.isEmpty() || completingBatch) {
            return false;
        }
        return FoodRecipeRegistry.instance().readSnapshot(() -> {
            if (!canGrind(item)) return false;
            sourceBatchPeriod = sourceWorkPeriod;
            for (int i = 0; i < count; i++) {
                grindItems[i] = item.copyWithCount(1);
                grindDegrees[i] = 0f;
                // Roll independently for each input, with the same recipe snapshot and starting angle.
                cookingPlans[i] = FoodRecipeRegistry.instance().planAccurate(ApplianceType.MILLSTONE,
                        item.id(), Math.max(1, behavior.grindRotations));
                requiredRotations[i] = Math.max(1, cookingPlans[i].workRequired());
                processingBlocked[i] = false;
                filledSlots++;
                element.spawnGrindSlot(i, grindItems[i]);
            }
            furniture().setUnsaved();
            return true;
        });
    }

    private void clearGrindSlot(int i) {
        if (!grindItems[i].isEmpty()) {
            filledSlots--;
        }
        grindItems[i] = Item.empty();
        grindDegrees[i] = 0f;
        requiredRotations[i] = 0;
        cookingPlans[i] = null;
        processingBlocked[i] = false;
        element.removeGrindSlot(i);
    }

    public boolean takeGrind(Player player, InteractionHand hand) {
        if (completingBatch || !outputs.isEmpty()) return false;
        for (int i = 0; i < GRIND_SLOTS; i++) {
            // Running batches stay locked. Retain CE recovery for cancelled/unbuildable plans.
            if (grindItems[i].isEmpty() || !processingBlocked[i]) {
                continue;
            }
            InventoryUtils.giveOrHold(player, hand, grindItems[i].copy());
            clearGrindSlot(i);
            furniture().setUnsaved();
            return true;
        }
        return false;
    }

    public boolean grindIsEmpty() {
        return filledSlots == 0;
    }

    // 磨盘每转过一点角度就按同样的角度推进研磨 攒够该料所需圈数就产出
    // 真实耗时由转速(秒/圈)决定 转得慢产得慢
    private void advanceGrind(float degrees) {
        advanceGrind(degrees, false);
    }

    private void advanceGrind(float degrees, boolean sourceTimed) {
        if (!outputs.isEmpty() || completingBatch) return;
        List<Item> products = null;
        List<Integer> completedSlots = null;
        for (int i = 0; i < GRIND_SLOTS; i++) {
            if (grindItems[i].isEmpty() || processingBlocked[i]) {
                continue;
            }
            CookingPlan plan = cookingPlans[i];
            if (plan == null) {
                plan = FoodRecipeRegistry.instance().planAccurate(ApplianceType.MILLSTONE,
                        grindItems[i].id(), requiredRotations[i]).withWorkRequired(requiredRotations[i]);
                cookingPlans[i] = plan;
            }
            if (!plan.valid()) {
                blockProcessing(i);
                continue;
            }
            grindDegrees[i] = Math.min(requiredRotations[i] * 360f, grindDegrees[i] + degrees);
            // Avoid a one-tick delay from float accumulation of values such as 0.9 deg/tick.
            if (grindDegrees[i] + (sourceTimed ? 0.002f : 0) < requiredRotations[i] * 360f) {
                continue;
            }
            var built = plan.matched() ? plan.buildOutputs() : java.util.Optional.of(List.of(grindItems[i].copy()));
            if (built.isEmpty()) {
                blockProcessing(i);
                continue;
            }
            if (products == null) {
                products = new ArrayList<>();
                completedSlots = new ArrayList<>();
            }
            products.addAll(built.get());
            completedSlots.add(i);
        }

        if (rawTick % 20 == 0) furniture().setUnsaved();

        if (products == null) {
            return;
        }
        completingBatch = true;
        try {
            if (!bufferProducts(products)) {
                // 取消事件保留满进度原料；不每 tick 重建物品/重复发送事件。
                for (int slot : completedSlots) processingBlocked[slot] = true;
                furniture().setUnsaved();
                return;
            }
            for (int slot : completedSlots) clearGrindSlot(slot);
            furniture().setUnsaved();
            if (!outputs.isEmpty()) element.refreshAllGrind();
        } finally {
            completingBatch = false;
        }
    }

    private void blockProcessing(int slot) {
        if (processingBlocked[slot]) return;
        processingBlocked[slot] = true;
        java.util.logging.Logger.getLogger(MillstoneController.class.getName()).warning(
                "石磨配方快照无效或产物不可用，保留原料并暂停槽 " + slot + "：" + furniture().position());
        furniture().setUnsaved();
    }

    // 按槽取 不返回数组本身 否则调用方能直接改研磨槽且绕过脏标记
    public Item grindItem(int slot) {
        return grindItems[slot];
    }

    Item displayedGrindItem(int slot) {
        if (outputs.isEmpty()) return grindItems[slot];
        Item first = outputs.slot(0);
        return first != null && slot < first.count() ? first : Item.empty();
    }

    private double[] facingDir() {
        double rad = Math.toRadians(furniture().position().yRot());
        return new double[]{-Math.sin(rad), Math.cos(rad)};
    }

    // 出料口在磨心朝家具正面偏移一点的位置 像发射器一样朝外抛
    private org.bukkit.entity.Item ejectFromOutlet(ItemStack stack) {
        World world = getBukkitWorld();
        WorldPosition pos = furniture().position();
        double[] dir = facingDir();
        Location loc = new Location(world,
                pos.x + dir[0] * EJECT_OFFSET, pos.y + EJECT_HEIGHT, pos.z + dir[1] * EJECT_OFFSET);
        if (!Bukkit.isOwnedByCurrentRegion(world, loc.getBlockX() >> 4, loc.getBlockZ() >> 4)
                || !world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            // 出料口落在别的区域时退回磨心，保持原料交易在当前区域内完成。
            loc.setX(pos.x);
            loc.setZ(pos.z);
        }
        org.bukkit.entity.Item dropped = world.dropItem(loc, stack);
        dropped.setVelocity(new Vector(dir[0] * EJECT_SPEED, EJECT_LIFT, dir[1] * EJECT_SPEED));
        return dropped;
    }

    private void ejectLead() {
        ejectFromOutlet(new ItemStack(Material.LEAD));
    }

    // 磨完一批只进四格仓，真正落料由独立的世界时钟相位决定。
    private boolean bufferProducts(List<Item> products) {
        List<ItemStack> stacks = new ArrayList<>();
        for (Item product : products) {
            if (product.isEmpty()) {
                continue;
            }
            stacks.add(ItemStackUtils.getBukkitStack(product.minecraftItem()));
        }
        if (stacks.isEmpty()) {
            return true;
        }

        WorldPosition pos = furniture().position();
        Location location = new Location((World) pos.world().platformWorld(), pos.x, pos.y, pos.z);
        org.bukkit.entity.Player pusher = lastPusher == null ? null : Bukkit.getPlayer(lastPusher);
        MillstoneGrindCompleteEvent event = new MillstoneGrindCompleteEvent(pusher, location, stacks);
        if (EventUtils.fireAndCheckCancel(event)) {
            return false;
        }

        MillstoneOutputBuffer prepared = new MillstoneOutputBuffer();
        for (ItemStack stack : stacks) {
            if (stack != null && !stack.isEmpty()) prepared.insert(BukkitItemManager.instance().wrap(stack));
        }
        outputs.restore(prepared.snapshot());
        return true;
    }

    private void releaseProductsOnPhase() {
        if (outputs.isEmpty() || completingBatch) return;
        World world = getBukkitWorld();
        if (!MillstoneOutputBuffer.isReleasePhase(world.getGameTime())) return;
        WorldPosition pos = furniture().position();
        double[] dir = facingDir();
        int dx = Math.abs(dir[0]) > Math.abs(dir[1]) ? (int) Math.signum(dir[0]) : 0;
        int dz = dx == 0 ? (int) Math.signum(dir[1]) : 0;
        Location at = new Location(world, Math.floor(pos.x) + 0.5 + dx, Math.floor(pos.y),
                Math.floor(pos.z) + 0.5 + dz);
        int cx = at.getBlockX() >> 4;
        int cz = at.getBlockZ() >> 4;
        // Do not load another chunk or touch another Folia region just to release this batch.
        if (!Bukkit.isOwnedByCurrentRegion(world, cx, cz) || !world.isChunkLoaded(cx, cz)) return;
        completingBatch = true;
        try {
            outputs.drain(stack -> world.dropItem(at, ItemStackUtils.getBukkitStack(stack.minecraftItem()), item -> {
                item.setVelocity(new Vector());
                item.setPickupDelay(EJECT_PICKUP_DELAY);
            }));
        } finally {
            completingBatch = false;
            furniture().setUnsaved();
            element.refreshAllGrind();
        }
    }

    // 研磨粒子
    private void grindParticles() {
        Item current = null;
        for (int i = 0; i < GRIND_SLOTS; i++) {
            if (!grindItems[i].isEmpty()) {
                current = grindItems[i];
                break;
            }
        }
        if (current == null) {
            return;
        }
        World world = getBukkitWorld();
        float rad = (float) Math.toRadians(currentAngle);
        float baseYaw = (float) Math.toRadians(-furniture().position().yRot() - 90);
        Vector3f p = new Vector3f(0, 1, -0.5f).rotateY(rad).rotateY(baseYaw + (float) Math.PI);
        double px = furniture().position().x + p.x;
        double py = furniture().position().y + p.y;
        double pz = furniture().position().z + p.z;
        // 粒子纯装饰 物品转换失败不该打断磨盘运转 这里是每 tick 路径 不记日志免刷屏
        try {
            ItemStack stack = ItemStackUtils.getBukkitStack(current.minecraftItem());
            Particles.emit(world, Particle.ITEM, px, py, pz, GRIND_PARTICLE_COUNT, 0.1, 0.1, 0.1, 0.05, stack);
        } catch (Exception ignored) {
        }
    }

    private static final Key[] MILLSTONE_SOUNDS = {
            Key.of("kaleidoscopecookery:millstone_0"),
            Key.of("kaleidoscopecookery:millstone_1"),
            Key.of("kaleidoscopecookery:millstone_2"),
            Key.of("kaleidoscopecookery:millstone_3"),
            Key.of("kaleidoscopecookery:millstone_4"),
            Key.of("kaleidoscopecookery:millstone_5"),
    };

    private void playMillstoneSound(float volume, float pitch) {
        Key sound = MILLSTONE_SOUNDS[ThreadLocalRandom.current().nextInt(MILLSTONE_SOUNDS.length)];
        furniture().position().world().playSound(furniture().position(), sound, volume, pitch, SoundSource.BLOCK);
    }

    private void playGrindSound() {
        playMillstoneSound(0.5f, 0.9f + ThreadLocalRandom.current().nextFloat() * 0.2f);
    }

    // Original order: puller's inventory first, then loose stacks immediately above the center.
    private void tryFeedAnimalBatch() {
        if (pullingAnimal == null || !Bukkit.isOwnedByCurrentRegion(pullingAnimal)
                || pullingAnimal.getTicksLived() % SOURCE_FEED_INTERVAL != 0
                || !grindIsEmpty() || !outputs.isEmpty() || completingBatch) return;
        if (tryFeedFromChest()) return;
        WorldPosition p = furniture().position();
        double x = Math.floor(p.x) + 0.5, y = Math.floor(p.y), z = Math.floor(p.z) + 0.5;
        BoundingBox bounds = new BoundingBox(x - .8125, y + 1, z - .8125, x + .8125, y + 1.5, z + .8125);
        if (!ownsLoadedBounds(bounds)) return;
        for (Entity entity : getBukkitWorld().getNearbyEntities(bounds)) {
            if (!(entity instanceof org.bukkit.entity.Item drop) || !Bukkit.isOwnedByCurrentRegion(drop) || !drop.isValid()) continue;
            ItemStack stack = drop.getItemStack();
            int taken = Math.min(GRIND_SLOTS, stack.getAmount());
            if (!tryAddBatch(BukkitItemManager.instance().wrap(stack), taken)) continue;
            if (taken == stack.getAmount()) drop.remove();
            else drop.setItemStack(stack.asQuantity(stack.getAmount() - taken));
            return;
        }
    }

    private boolean tryFeedFromChest() {
        if (!(pullingAnimal instanceof ChestedHorse horse) || !horse.isCarryingChest()) return false;
        Inventory inv = horse.getInventory();
        for (int s = 0; s < inv.getSize(); s++) {
            ItemStack stack = inv.getItem(s);
            if (stack == null || stack.getType().isAir()) continue;
            int taken = Math.min(GRIND_SLOTS, stack.getAmount());
            if (tryAddBatch(BukkitItemManager.instance().wrap(stack), taken)) {
                inv.setItem(s, stack.getAmount() == taken ? null : stack.asQuantity(stack.getAmount() - taken));
                return true;
            }
        }
        return false;
    }

    private boolean ownsLoadedBounds(BoundingBox b) {
        World world = getBukkitWorld();
        int x0 = ((int) Math.floor(b.getMinX())) >> 4, x1 = ((int) Math.floor(b.getMaxX())) >> 4;
        int z0 = ((int) Math.floor(b.getMinZ())) >> 4, z1 = ((int) Math.floor(b.getMaxZ())) >> 4;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            if (!Bukkit.isOwnedByCurrentRegion(world, x, z) || !world.isChunkLoaded(x, z)) return false;
        }
        return true;
    }

    private void acquireSourceContact() {
        if (furniture().getTrackedBy().isEmpty()) {
            return;
        }
        World world = getBukkitWorld();
        int interval = (hasProcessableGrind() || !outputs.isEmpty()) ? 5 : 20;
        if (world.getGameTime() % interval != 4) {
            return;
        }
        WorldPosition p = furniture().position();
        BoundingBox footprint = this.contactFootprint;
        if (footprint == null) {
            double x = Math.floor(p.x);
            double y = Math.floor(p.y);
            double z = Math.floor(p.z);
            footprint = new BoundingBox(x - 1, y, z - 1, x + 2, y + 1, z + 2);
            this.contactFootprint = footprint;
        }
        if (!ownsLoadedBounds(footprint)) return;
        for (Entity entity : world.getNearbyEntities(footprint)) {
            if (!(entity instanceof LivingEntity animal) || !Bukkit.isOwnedByCurrentRegion(animal)) continue;
            MillstoneAnimals.Profile profile = MillstoneAnimals.instance().sourceContactProfile(animal);
            if (profile == null) continue;
            if (animal.isLeashed() && animal.getLeashHolder() instanceof org.bukkit.entity.Player owner
                    && !InteractGuard.canInteract(owner, new Location(world, p.x, p.y, p.z))) continue;
            if (bindAnimal(animal, false, true, true, profile)) return;
        }
    }

    @Override
    public <T extends FurnitureController> FurnitureTicker<T> createFurnitureTicker() {
        return createTickerHelper((f, controller) -> this.tick());
    }

    private World getBukkitWorld() {
        return (World) furniture().position().world().platformWorld();
    }

    private boolean ownsFurniture() {
        WorldPosition pos = furniture().position();
        return Bukkit.isOwnedByCurrentRegion(getBukkitWorld(),
                ((int) Math.floor(pos.x)) >> 4, ((int) Math.floor(pos.z)) >> 4);
    }

    private void runAtFurniture(Runnable task) {
        WorldPosition pos = furniture().position();
        FoliaUtil.run(task, new Location(getBukkitWorld(), pos.x, pos.y, pos.z));
    }

    private void restoreReleasedAnimal(LivingEntity animal, boolean previousAI, boolean previousGravity) {
        FoliaUtil.runEntity(animal, () -> {
            if (!animal.isValid() || ACTIVE_ANIMAL_PULLERS.containsKey(animal.getUniqueId())) return;
            animal.setAI(previousAI);
            animal.setGravity(previousGravity);
            animal.setVelocity(new Vector(0, 0, 0));
        });
    }

    // 身位两格空 脚下一格实心 三次查询合成一趟 免得两个方法各算一遍 floor 各取一次 world
    private boolean canStandAt(double x, double y, double z) {
        World world = getBukkitWorld();
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        if (by <= world.getMinHeight() || by + 1 >= world.getMaxHeight()
                || !Bukkit.isOwnedByCurrentRegion(world, bx >> 4, bz >> 4)
                || !world.isChunkLoaded(bx >> 4, bz >> 4)) return false;
        if (!world.getBlockAt(bx, by, bz).isPassable() || !world.getBlockAt(bx, by + 1, bz).isPassable()) {
            return false;
        }
        Block ground = world.getBlockAt(bx, by - 1, bz);
        return !ground.isPassable() && ground.getType().isSolid();
    }

    public static boolean isFullCubeTop(Block block) {
        if (block.getBlockData() instanceof Stairs) {
            return false;
        }
        BoundingBox box = block.getBoundingBox();
        double eps = 1e-6;
        return (box.getMinX() - block.getX()) <= eps
                && (box.getMaxX() - block.getX()) >= 1 - eps
                && (box.getMinZ() - block.getZ()) <= eps
                && (box.getMaxZ() - block.getZ()) >= 1 - eps
                && (box.getMaxY() - block.getY()) >= 1 - eps;
    }

    public void stopSpinning() {
        stopSpinning(null);
    }

    // retired 回调先回家具区域；不再访问已永久移除的动物。
    public void releaseAnimalRefs() {
        if (!ownsFurniture()) {
            runAtFurniture(this::releaseAnimalRefs);
            return;
        }
        if (pullingAnimal != null) {
            ACTIVE_ANIMAL_PULLERS.remove(pullingAnimalId, this);
            pullingAnimal = null;
        }
        pullingAnimalRaw = null;
        lastCheckedBlockX = Integer.MIN_VALUE;
        standCheckCooldown = 0;
        pullingAnimalId = null;
        pendingAnimalUUID = null;
        animalMovement = null;
        if (loaded) {
            returnEscrowedLead(null);
            furniture().setUnsaved();
        }
        sourceOrbit = false;
        this.animating = false;
        this.rawTick = 0;
    }

    public void stopSpinning(Player leadRecipient) {
        if (!ownsFurniture()) {
            runAtFurniture(() -> stopSpinning(leadRecipient));
            return;
        }
        if (pullingAnimal != null) {
            settleAnimalRotation();
            ACTIVE_ANIMAL_PULLERS.remove(pullingAnimalId, this);
            restoreReleasedAnimal(pullingAnimal, animalWasAI, animalHadGravity);
            pullingAnimal = null;
        }
        pullingAnimalRaw = null;
        lastCheckedBlockX = Integer.MIN_VALUE;
        standCheckCooldown = 0;
        returnEscrowedLead(leadRecipient);
        sourceOrbit = false;
        pullingAnimalId = null;
        pendingAnimalUUID = null;
        animalMovement = null;
        this.animating = false;
        this.rawTick = 0;
        furniture().setUnsaved();
    }

    private void returnEscrowedLead(Player recipient) {
        if (!leadEscrowed) return;
        leadEscrowed = false;
        if (recipient == null) ejectLead();
        else if (recipient.platformPlayer() instanceof org.bukkit.entity.Player player) {
            FoliaUtil.runEntity(player, () -> InventoryUtils.give(recipient, InventoryUtils.createOrEmpty(ItemKeys.LEAD)));
        } else InventoryUtils.give(recipient, InventoryUtils.createOrEmpty(ItemKeys.LEAD));
    }

    public void tick() {
        if (!loaded) return;
        // Source ejects before progressing, so a batch finished on phase 9 waits for the next phase.
        releaseProductsOnPhase();
        if (animating && pullingAnimal == null && pendingAnimalUUID != null) {
            if (rawTick++ % RESTORE_INTERVAL == 0) restoreAnimal();
            return;
        }
        // Folia movement commits on the furniture region before any new input can be admitted.
        if (animalMovement != null && !consumeAnimalMovement()) return;
        if (!animating) acquireSourceContact();
        if (animating && pullingAnimal != null) {
            tryFeedAnimalBatch();
            if (sourceOrbit || outputs.isEmpty() && hasProcessableGrind()) tickAnimalDriven();
            return;
        }
        if (!outputs.isEmpty() || !hasProcessableGrind()) return;
        tickPlayerDriven();
    }

    private boolean hasProcessableGrind() {
        for (int i = 0; i < GRIND_SLOTS; i++) {
            if (!grindItems[i].isEmpty() && !processingBlocked[i]) return true;
        }
        return false;
    }

    // 生物匀速拉磨
    private boolean consumeAnimalMovement() {
        if (!animalMovement.complete) return false;
        AnimalMovement completed = animalMovement;
        animalMovement = null;
        if (!completed.successful) {
            stopSpinning();
            return false;
        }
        commitAnimalMovement(completed);
        return true;
    }

    private void tickAnimalDriven() {
        if (pullingAnimal == null || !Bukkit.isOwnedByCurrentRegion(pullingAnimal)) return;
        float anglePerTick = MillstoneAnimals.anglePerTick(currentSeconds);
        moveAnimalDirect(anglePerTick);
    }

    private void commitAnimalStep(float nextAngle, float degrees) {
        orbitAngle = nextAngle;
        if (degrees <= 0f) return;
        currentAngle += degrees;
        if (rawTick % VISUAL_UPDATE_INTERVAL == 0) element.updateRotation(currentAngle, VISUAL_UPDATE_INTERVAL);
        if (rawTick % SHOVE_INTERVAL == 0) {
            shoveBystanders();
        }
        grindEffects();
        rawTick++;
        advanceGrind(sourceOrbit ? 360f / sourceBatchPeriod : degrees, sourceOrbit);
        wrapOrbitAngle();
        if (!sourceOrbit && grindIsEmpty()) {
            settleAnimalRotation();
        }
    }

    private void commitAnimalMovement(AnimalMovement movement) {
        commitAnimalStep(movement.targetAngle, movement.degrees);
    }

    private void settleAnimalRotation() {
        if (Float.compare(currentAngle, orbitAngle) != 0) {
            currentAngle = orbitAngle;
            furniture().setUnsaved();
        }
        element.updateFinalRotation(currentAngle);
    }

    // 玩家推磨 磨杆跟手 玩家绕磨心走多少度磨就转多少度 松手即停
    private void tickPlayerDriven() {
        float advance = pushAdvance();
        if (advance <= 0f) {
            // 停手时把最后不足一个间隔的角度补发出去 免得磨杆停在旧位置
            if (pushVisualPending) {
                pushVisualPending = false;
                pushVisualTick = 0;
                element.updateFinalRotation(currentAngle);
            }
            return;
        }

        currentAngle += advance;
        orbitAngle += advance;
        pushVisualPending = true;
        if (++pushVisualTick >= PUSH_VISUAL_INTERVAL) {
            pushVisualTick = 0;
            element.updateRotation(currentAngle, PUSH_VISUAL_INTERVAL);
        }

        grindEffects();
        rawTick++;
        advanceGrind(advance);
        wrapOrbitAngle();
        if (grindIsEmpty() && pushVisualPending) {
            pushVisualPending = false;
            pushVisualTick = 0;
            element.updateFinalRotation(currentAngle);
        }
    }

    private void grindEffects() {
        if (rawTick % GRIND_PARTICLE_INTERVAL == GRIND_PARTICLE_PHASE) {
            grindParticles();
        }
        if (rawTick % GRIND_SOUND_INTERVAL == 0) {
            playGrindSound();
        }
    }

    // 角度归一 减掉的是整 360 倍数 建出来的四元数完全相同 客户端不会看到跳变
    // 不归一的话视觉角会一直累加 转上几小时后 float 精度掉到度级 磨盘开始抖
    private void wrapOrbitAngle() {
        if (currentAngle >= 360f) {
            currentAngle %= 360f;
        }
        if (orbitAngle >= 360f) {
            orbitAngle -= 360f;
            furniture().setUnsaved();
        }
    }

    // 轨道点相对磨心的偏移 拉磨者的移动目标 生成点 存档恢复点都走这里
    private Vector3f orbitOffset(float radius, float angleDeg) {
        float furnitureRad = (float) Math.toRadians(-furniture().position().yRot());
        Vector3f offset = new Vector3f(-radius, 0f, ORBIT_LATERAL_OFFSET);
        return offset.rotateY(furnitureRad + (float) Math.toRadians(angleDeg));
    }

    private Vector3f animalOffset(float radius, float angleDeg, boolean source) {
        if (!source) return orbitOffset(radius, angleDeg);
        return new Vector3f(0, 0, radius).rotateY((float) Math.toRadians(angleDeg));
    }

    // 把 loc 挪到轨道点 保留原有朝向
    private void moveToOrbit(Location loc, float radius, float angleDeg) {
        moveToOrbit(loc, radius, angleDeg, false);
    }

    private void moveToOrbit(Location loc, float radius, float angleDeg, boolean source) {
        WorldPosition pos = furniture().position();
        Vector3f offset = animalOffset(radius, angleDeg, source);
        loc.setX(pos.x + offset.x);
        loc.setY(pos.y);
        loc.setZ(pos.z + offset.z);
    }

    // orbitOffset 的反解 JOML rotateY 对 atan2(x,z) 就是加法 逐项相减即可拿回轨道角
    private float orbitAngleOf(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(dx, dz)) - orbitBaseDeg;
    }

    // 玩家半身宽在该距离上张开的角度
    private static float bodyHalfAngle(double distance) {
        return (float) Math.toDegrees(Math.asin(Math.min(1.0, PLAYER_HALF_WIDTH / distance)));
    }

    private static float wrapDegrees(float deg) {
        float d = deg % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    // 玩家相对磨杆的角差 正值为玩家在磨杆前方 负值为磨杆已经扫过他 不在接触区返回 NaN
    // 接触弧刻意不对称 玩家很容易跑到磨杆前面去 前方那侧放得宽得多才拽得住
    private float contactDelta(double dx, double dz, double dy) {
        double distSq = dx * dx + dz * dz;
        float maxRadius = behavior.pushBarLength + PUSH_RADIUS_MARGIN;
        if (distSq < PUSH_MIN_RADIUS * PUSH_MIN_RADIUS || distSq > maxRadius * maxRadius) {
            return Float.NaN;
        }
        if (Math.abs(dy) > PUSH_MAX_HEIGHT_DIFF) {
            return Float.NaN;
        }
        float bodyHalf = bodyHalfAngle(Math.sqrt(distSq));
        float delta = wrapDegrees(orbitAngleOf(dx, dz) - orbitAngle);
        if (delta > bodyHalf + behavior.pushLeadTolerance
                || delta < -bodyHalf - behavior.pushContactTolerance) {
            return Float.NaN;
        }
        return delta;
    }

    // 只取追踪该家具的玩家 getNearbyEntities 在 folia 上跨 region 会直接抛异常
    // 玩家可能归别的 region 所有 跨线程读写位置速度不安全 这里直接跳过
    private static org.bukkit.entity.Player pushCandidate(Player p) {
        if (!(p.platformPlayer() instanceof org.bukkit.entity.Player bukkit)) {
            return null;
        }
        if (!Bukkit.isOwnedByCurrentRegion(bukkit) || bukkit.getGameMode() == GameMode.SPECTATOR) {
            return null;
        }
        return bukkit;
    }

    // 玩家推磨 取推得最多的那个人的角位移 没人推返回 0
    // 顺带在同一趟里施加磨杆斥力 接触判定已经算完 分两个循环纯属浪费
    private float pushAdvance() {
        WorldPosition pos = furniture().position();
        float maxStep = MillstoneAnimals.anglePerTick(behavior.pushMaxSeconds);
        boolean resistTick = rawTick % SHOVE_INTERVAL == 0;
        float best = 0f;
        for (Player p : furniture().getTrackedBy()) {
            org.bukkit.entity.Player bukkit = pushCandidate(p);
            if (bukkit == null) {
                continue;
            }
            Location loc = bukkit.getLocation(scratchLoc);
            double dx = loc.getX() - pos.x;
            double dz = loc.getZ() - pos.z;
            float delta = contactDelta(dx, dz, loc.getY() - pos.y);
            if (Float.isNaN(delta) || delta <= 0f) {
                continue;
            }
            if (resistTick) {
                resistOverrun(bukkit, dx, dz, delta);
            }
            float step = Math.min(delta, maxStep);
            if (step > best) {
                best = step;
                this.lastPusher = bukkit.getUniqueId();
            }
        }
        return best;
    }

    // 磨杆是实心的 玩家越到它前面就沿切线往回顶 顶回去磨杆才追得上 转速自然被卡在上限
    // 斥力随越界角度渐强 贴着杆推的人几乎感觉不到 只有想跑赢磨杆的才会被拽住
    private void resistOverrun(org.bukkit.entity.Player player, double dx, double dz, float delta) {
        double ratio = Math.min(1.0, delta / behavior.pushLeadTolerance);
        if (ratio <= 0) {
            return;
        }
        shoveAlongTangent(player, dx, dz, -behavior.pushResistStrength * ratio, 0);
    }

    // 沿切线施力 切向量在方位角 atan2(x,z) 处是 (cos,-sin) 负强度即逆着磨盘转向往回顶
    // 竖直分量只叠加，避免覆盖玩家的跳跃和下落速度
    private static void shoveAlongTangent(org.bukkit.entity.Player player,
                                          double dx, double dz, double strength, double lift) {
        double theta = Math.atan2(dx, dz);
        double y = Math.max(player.getVelocity().getY(), 0) + lift;
        player.setVelocity(new Vector(Math.cos(theta) * strength, y, -Math.sin(theta) * strength));
    }

    // 生物在拉时 转过来的磨杆把挡道的玩家沿切线扫开
    private void shoveBystanders() {
        WorldPosition pos = furniture().position();
        for (Player p : furniture().getTrackedBy()) {
            org.bukkit.entity.Player bukkit = pushCandidate(p);
            if (bukkit == null) {
                continue;
            }
            Location loc = bukkit.getLocation(scratchLoc);
            double dx = loc.getX() - pos.x;
            double dz = loc.getZ() - pos.z;
            float delta = contactDelta(dx, dz, loc.getY() - pos.y);
            if (Float.isNaN(delta) || delta < 0f) {
                continue;
            }
            // 扫人是真撞上才算 不吃推磨那侧为了跟手放宽的前方容差
            if (delta > bodyHalfAngle(Math.sqrt(dx * dx + dz * dz)) + behavior.pushContactTolerance) {
                continue;
            }
            shoveAlongTangent(bukkit, dx, dz, behavior.pushShoveStrength, 0.1);
        }
    }

    // Same-region step uses zero-allocation EntityProxy.setPos + setRotation instead of 20Hz teleportAsync.
    private void moveAnimalDirect(float degrees) {
        LivingEntity animal = pullingAnimal;
        if (animal == null || !Bukkit.isOwnedByCurrentRegion(animal)) {
            return;
        }
        if (!animal.isValid() || animal.isDead()) {
            stopSpinning();
            return;
        }
        World world = getBukkitWorld();
        if (animal.getWorld() != world) {
            stopSpinning();
            return;
        }
        Object raw = this.pullingAnimalRaw;
        if (raw == null) {
            raw = CraftEntityProxy.INSTANCE.getEntity(animal);
            this.pullingAnimalRaw = raw;
        }
        double curX = EntityProxy.INSTANCE.getX(raw);
        double curY = EntityProxy.INSTANCE.getY(raw);
        double curZ = EntityProxy.INSTANCE.getZ(raw);
        WorldPosition pos = furniture().position();
        double cx = curX - pos.x;
        double cy = curY - pos.y;
        double cz = curZ - pos.z;
        if (sourceOrbit
                ? (cx * cx + cy * cy + cz * cz >= 25.0 || animal.getFallDistance() > 0.5f)
                : Math.abs(cy) > 1.0) {
            stopSpinning();
            return;
        }

        float nextAngle = orbitAngle + degrees;
        double targetX;
        double targetZ;
        if (sourceOrbit) {
            double rad = Math.toRadians(nextAngle);
            targetX = pos.x + currentRadius * Math.sin(rad);
            targetZ = pos.z + currentRadius * Math.cos(rad);
        } else {
            double totalRad = Math.toRadians(-pos.yRot() + nextAngle);
            double cos = Math.cos(totalRad);
            double sin = Math.sin(totalRad);
            targetX = pos.x + (-currentRadius * cos + ORBIT_LATERAL_OFFSET * sin);
            targetZ = pos.z + (currentRadius * sin + ORBIT_LATERAL_OFFSET * cos);
        }

        int targetBx = (int) Math.floor(targetX);
        int targetBz = (int) Math.floor(targetZ);
        int targetChunkX = targetBx >> 4;
        int targetChunkZ = targetBz >> 4;
        if (!Bukkit.isOwnedByCurrentRegion(world, targetChunkX, targetChunkZ)
                || !world.isChunkLoaded(targetChunkX, targetChunkZ)) {
            return;
        }

        int checkBx = sourceOrbit ? (int) Math.floor(curX) : targetBx;
        int checkBy = sourceOrbit ? (int) Math.floor(EntityProxy.INSTANCE.getEyeY(raw)) : (int) Math.floor(curY);
        int checkBz = sourceOrbit ? (int) Math.floor(curZ) : targetBz;
        if (checkBx != this.lastCheckedBlockX
                || checkBy != this.lastCheckedBlockY
                || checkBz != this.lastCheckedBlockZ
                || --this.standCheckCooldown <= 0) {
            this.lastCheckedBlockX = checkBx;
            this.lastCheckedBlockY = checkBy;
            this.lastCheckedBlockZ = checkBz;
            this.standCheckCooldown = 10;
            if (sourceOrbit
                    ? (checkBy >= world.getMinHeight() && checkBy < world.getMaxHeight()
                            && world.getBlockAt(checkBx, checkBy, checkBz).getType().isOccluding())
                    : !canStandAt(targetX, curY, targetZ)) {
                stopSpinning();
                return;
            }
        }

        double dx = targetX - curX;
        double dz = targetZ - curZ;
        float yaw = dx * dx + dz * dz > YAW_UPDATE_EPSILON
                ? (float) Math.toDegrees(Math.atan2(-dx, dz))
                : EntityProxy.INSTANCE.getYRot(raw);

        double vx = dx * STEP_FACTOR;
        double vz = dz * STEP_FACTOR;
        double speedSq = vx * vx + vz * vz;
        if (speedSq > MAX_STEP * MAX_STEP) {
            double scale = MAX_STEP / Math.sqrt(speedSq);
            vx *= scale;
            vz *= scale;
        }
        double nextX = curX + vx;
        double nextY = sourceOrbit ? pos.y : curY;
        double nextZ = curZ + vz;
        int nextChunkX = ((int) Math.floor(nextX)) >> 4;
        int nextChunkZ = ((int) Math.floor(nextZ)) >> 4;
        if ((nextChunkX != targetChunkX || nextChunkZ != targetChunkZ)
                && (!Bukkit.isOwnedByCurrentRegion(world, nextChunkX, nextChunkZ)
                        || !world.isChunkLoaded(nextChunkX, nextChunkZ))) {
            return;
        }
        EntityProxy.INSTANCE.setPos(raw, nextX, nextY, nextZ);
        animal.setRotation(yaw, EntityProxy.INSTANCE.getXRot(raw));
        commitAnimalStep(nextAngle, degrees);
    }

    // owner 为触发绑定的玩家 停止时退还拴绳 怪物蛋触发时传 null
    // 返回是否真的开始拉磨 调用方据此回滚已生成的实体与已扣的物品
    public boolean spinWithAnimal(LivingEntity animal, org.bukkit.entity.Player owner, boolean doInitialTeleport) {
        if (!ownsFurniture() || !Bukkit.isOwnedByCurrentRegion(animal) || !MillstoneAnimals.isAdult(animal)) return false;
        return bindAnimal(animal, owner != null, doInitialTeleport, false, MillstoneAnimals.instance().resolve(animal));
    }

    private boolean bindAnimal(LivingEntity animal, boolean escrowLead, boolean doInitialTeleport, boolean source,
                               MillstoneAnimals.Profile profile) {
        if (animating || !ownsFurniture() || !Bukkit.isOwnedByCurrentRegion(animal) || animal.getWorld() != getBukkitWorld()
                || !animal.isValid() || animal.isDead() || profile != null && !profile.allowed()) return false;
        float radius = source ? SOURCE_ORBIT_RADIUS : (float) (profile != null ? profile.orbitRadius() : MillstoneAnimals.DEFAULT_ORBIT_RADIUS);
        Location initialLocation = null;
        if (doInitialTeleport) {
            initialLocation = animal.getLocation();
            moveToOrbit(initialLocation, radius, currentAngle, source);
            int cx = initialLocation.getBlockX() >> 4;
            int cz = initialLocation.getBlockZ() >> 4;
            if (!Bukkit.isOwnedByCurrentRegion(getBukkitWorld(), cx, cz) || !getBukkitWorld().isChunkLoaded(cx, cz)) return false;
        }
        UUID id = animal.getUniqueId();
        if (ACTIVE_ANIMAL_PULLERS.putIfAbsent(id, this) != null) return false;
        this.currentSeconds = (float) (profile != null ? profile.secondsPerRevolution() : MillstoneAnimals.PLAYER_SECONDS);
        this.currentRadius = radius;
        this.sourceOrbit = source;
        if (source) this.sourceWorkPeriod = Math.max(1, Math.round(currentSeconds * 20));
        this.animating = true;
        this.rawTick = 0;
        // 交给生物拉之后产出不再算在推磨玩家头上 不清会让产出事件归属到很久以前推过的人
        this.lastPusher = null;
        this.pullingAnimal = animal;
        this.pullingAnimalRaw = CraftEntityProxy.INSTANCE.getEntity(animal);
        this.lastCheckedBlockX = Integer.MIN_VALUE;
        this.standCheckCooldown = 0;
        this.pullingAnimalId = id;
        this.leadEscrowed = escrowLead;
        this.orbitAngle = this.currentAngle;

        this.animalWasAI = animal.hasAI();
        this.animalHadGravity = animal.hasGravity();
        animal.setAI(false);
        animal.setGravity(false);

        if (doInitialTeleport) {
            AnimalMovement initial = new AnimalMovement(orbitAngle, 0);
            if (FoliaUtil.isFolia()) {
                animalMovement = initial;
                animal.teleportAsync(initialLocation).whenComplete((success, error) ->
                        initial.finish(error == null && Boolean.TRUE.equals(success)));
            } else if (!animal.teleport(initialLocation)) {
                leadEscrowed = false;
                stopSpinning();
                return false;
            }
        }

        playMillstoneSound(1.0f, 0.8f);
        furniture().setUnsaved();
        // 模组奖励被绑定动物的主人，而不是骑乘者或牵绳者。
        if (animal instanceof org.bukkit.entity.Tameable tameable && tameable.getOwner() != null) {
            org.bukkit.entity.Player animalOwner = org.bukkit.Bukkit.getPlayer(tameable.getOwner().getUniqueId());
            KaleidoscopeAdvancements.recordEvent(animalOwner, "drive_the_millstone");
        }
        return true;
    }

    // Source LivingIncomingDamageEvent releases the exact current animal, never a later replacement.
    public void onPullerDamaged(UUID damagedAnimal) {
        if (!ownsFurniture()) {
            runAtFurniture(() -> onPullerDamaged(damagedAnimal));
            return;
        }
        if (loaded && animating && damagedAnimal.equals(pullingAnimalId)) {
            stopSpinning();
        }
    }

    public boolean isAnimating() {
        return animating;
    }

    public float currentAngle() {
        return currentAngle;
    }

    public void refreshRendering() {
        this.element.refreshPackets();
    }

    @Override
    public void gatherElements(Consumer<FurnitureElement> consumer) {
        consumer.accept(this.element);
    }

    @Override
    public InteractionResult useOnFurniture(FurnitureHitBox hitBox, InteractEntityContext context) {
        Player player = context.getPlayer();
        if (!InteractGuard.canInteract(player, furniture().position())) {
            return InteractionResult.PASS;
        }

        org.bukkit.entity.Player bukkitPlayer = (org.bukkit.entity.Player) player.platformPlayer();

        InteractionHand toolHand = Hands.toolHand(player, MillstoneController::isMillstoneTool);
        Item toolItem = player.getItemInHand(toolHand);
        ItemStack toolStack = toolItem.isEmpty() ? null : ItemStackUtils.getBukkitStack(toolItem);
        Material toolMat = toolStack == null ? Material.AIR : toolStack.getType();

        if (player.isSneaking()) {
            return handleSneak(player, toolMat == Material.SHEARS);
        }
        if (toolMat == Material.LEAD) {
            InteractionResult r = handleLeash(player, bukkitPlayer);
            if (r != InteractionResult.PASS) return r;
        }
        if (toolMat.name().endsWith("_SPAWN_EGG")) {
            InteractionResult r = handleSpawnEgg(player, toolMat, toolItem);
            if (r != InteractionResult.PASS) return r;
        }

        Item mainItem = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (!mainItem.isEmpty()) {
            if (canGrind(mainItem)) {
                return handleAddGrind(player, mainItem);
            }
            return InteractionResult.PASS;
        }

        if (takeGrind(player, InteractionHand.MAIN_HAND)) {
            player.swingHand(InteractionHand.MAIN_HAND);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        return InteractionResult.PASS;
    }

    // 石磨的工具物品 剪刀停生物 拴绳牵生物 刷怪蛋生成
    private static boolean isMillstoneTool(Item item) {
        Material m = ItemStackUtils.getBukkitStack(item).getType();
        return m == Material.SHEARS || m == Material.LEAD || m.name().endsWith("_SPAWN_EGG");
    }

    // 潜行右键只剩剪刀停生物这一条 玩家推磨已改成走到磨杆上直接推 不再需要开关
    private InteractionResult handleSneak(Player player, boolean hasShears) {
        if (!hasShears || !isAnimating() || pullingAnimal == null) {
            return InteractionResult.PASS;
        }
        stopSpinning(player);
        player.swingHand(InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    // 找玩家正拴着的可拉磨生物 拴多只时取离磨最近的
    // getNearbyEntities 的 AABB 跨 region 会抛 所以先判归属 该判定在 paper 上恒为 true
    private LivingEntity findLeashedAnimal(org.bukkit.entity.Player bukkitPlayer) {
        Location furnitureLoc = new Location(getBukkitWorld(),
                furniture().position().x, furniture().position().y, furniture().position().z);
        if (!Bukkit.isOwnedByCurrentRegion(furnitureLoc, LEASH_SEARCH_CHUNK_RADIUS)) {
            return null;
        }

        LivingEntity nearest = null;
        double nearestDistSq = Double.MAX_VALUE;
        for (Entity nearby : furnitureLoc.getWorld().getNearbyEntities(
                furnitureLoc, LEASH_SEARCH_RADIUS, LEASH_SEARCH_RADIUS, LEASH_SEARCH_RADIUS)) {
            if (!(nearby instanceof LivingEntity living)
                    || !Bukkit.isOwnedByCurrentRegion(living)
                    || !isPullCandidate(living)
                    || !living.isLeashed()
                    || !bukkitPlayer.equals(living.getLeashHolder())) {
                continue;
            }
            double distSq = living.getLocation().distanceSquared(furnitureLoc);
            if (distSq < nearestDistSq) {
                nearestDistSq = distSq;
                nearest = living;
            }
        }
        return nearest;
    }

    // 已在拉别的磨就跳过 防止一只生物被牵去同时拉多个
    private static boolean isPullCandidate(LivingEntity living) {
        return MillstoneAnimals.instance().canPull(living)
                && !ACTIVE_ANIMAL_PULLERS.containsKey(living.getUniqueId());
    }

    // 拴绳右键 把玩家拴着的牛/驴/骡接到石磨上拉磨
    private InteractionResult handleLeash(Player player, org.bukkit.entity.Player bukkitPlayer) {
        if (isAnimating()) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }

        LivingEntity target = findLeashedAnimal(bukkitPlayer);
        if (target == null) {
            return InteractionResult.PASS;
        }
        // 成年判定必须在摘绳之前 spinWithAnimal 对幼崽返回 false
        // 先摘绳再发现拉不动 玩家就白亏一根拴绳
        if (!MillstoneAnimals.isAdult(target)) {
            return InteractionResult.PASS;
        }

        Location dropLoc = target.getLocation();
        if (!spinWithAnimal(target, bukkitPlayer, true)) {
            return InteractionResult.PASS;
        }
        target.setLeashHolder(null);

        // 摘绳会掉出一根拴绳物品 拉磨成功才去收掉它
        FoliaUtil.run(() -> removeFreshLeadDrop(dropLoc), dropLoc);

        player.sendActionBar(Localization.component(MessageKeys.MILLSTONE_STOP_ANIMAL_HINT));
        player.swingHand(InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    // 摘绳掉出的那根拴绳 只认刚落地的单个 否则会把玩家自己扔在旁边的拴绳一并吃掉
    // 调度只保证 dropLoc 本格归本 region AABB 还会外扩一格 跨出去 getNearbyEntities 就抛
    private static void removeFreshLeadDrop(Location dropLoc) {
        if (!Bukkit.isOwnedByCurrentRegion(dropLoc, LEAD_DROP_SEARCH_CHUNK_RADIUS)) {
            return;
        }
        for (Entity e : dropLoc.getWorld().getNearbyEntities(
                dropLoc, LEAD_DROP_SEARCH_RADIUS, LEAD_DROP_SEARCH_RADIUS, LEAD_DROP_SEARCH_RADIUS)) {
            if (!(e instanceof org.bukkit.entity.Item dropped) || dropped.getTicksLived() > FRESH_DROP_MAX_TICKS) {
                continue;
            }
            ItemStack stack = dropped.getItemStack();
            if (stack.getType() == Material.LEAD && stack.getAmount() == 1) {
                dropped.remove();
                return;
            }
        }
    }

    // 刷怪蛋右键 在轨道点生成支持的生物并立即拉磨 非支持生物放行
    private InteractionResult handleSpawnEgg(Player player, Material mat, Item eggItem) {
        if (isAnimating()) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }

        EntityType type = spawnEggType(mat);
        if (type == null) {
            return InteractionResult.PASS;
        }
        MillstoneAnimals.Profile profile = MillstoneAnimals.instance().profileForType(type);
        if (profile == null || !profile.allowed()) {
            return InteractionResult.PASS;
        }

        World world = getBukkitWorld();
        Location spawnLoc = new Location(world, 0, 0, 0);
        moveToOrbit(spawnLoc, (float) profile.orbitRadius(), currentAngle);
        if (!Bukkit.isOwnedByCurrentRegion(world, spawnLoc.getBlockX() >> 4, spawnLoc.getBlockZ() >> 4)
                || !world.isChunkLoaded(spawnLoc.getBlockX() >> 4, spawnLoc.getBlockZ() >> 4)) return InteractionResult.PASS;

        if (!(world.spawnEntity(spawnLoc, type) instanceof LivingEntity animal)) {
            return InteractionResult.PASS;
        }
        // 没能开始拉磨就把刚生成的实体撤掉 别扣蛋也别留个生物在场上
        if (!spinWithAnimal(animal, null, false)) {
            animal.remove();
            return InteractionResult.PASS;
        }
        player.sendActionBar(Localization.component(MessageKeys.MILLSTONE_STOP_ANIMAL_HINT));
        InventoryUtils.shrinkHeld(player, eggItem, 1);
        player.swingHand(InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    // 刷怪蛋 Material 解析为生物类型 形如 X_SPAWN_EGG 取 X 解析失败返回 null
    private static EntityType spawnEggType(Material mat) {
        String name = mat.name();
        if (!name.endsWith("_SPAWN_EGG")) {
            return null;
        }
        try {
            return EntityType.valueOf(name.substring(0, name.length() - "_SPAWN_EGG".length()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // One activation takes at most eight of one item; another activation cannot join the batch.
    private InteractionResult handleAddGrind(Player player, Item itemInHand) {
        int placed = Math.min(GRIND_SLOTS, itemInHand.count());
        if (tryAddBatch(itemInHand, placed)) {
            InventoryUtils.shrinkHeld(player, itemInHand, placed);
            player.swingHand(InteractionHand.MAIN_HAND);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        return InteractionResult.PASS;
    }

    @Override
    public void preRemove(Player player) {
        stopSpinning();
        World world = getBukkitWorld();
        Location dropLoc = new Location(world,
                furniture().position().x, furniture().position().y, furniture().position().z);
        for (int i = 0; i < GRIND_SLOTS; i++) {
            if (!grindItems[i].isEmpty()) {
                world.dropItemNaturally(dropLoc, ItemStackUtils.getBukkitStack(grindItems[i].minecraftItem()));
                clearGrindSlot(i);
            }
        }
        outputs.drain(stack -> world.dropItemNaturally(dropLoc, ItemStackUtils.getBukkitStack(stack.minecraftItem())));
    }

    @Override
    public void onLoad() {
        loaded = true;
        this.refreshRendering();
        this.element.refreshAllGrind();
        if (!this.animating) {
            this.element.updateRotation(this.currentAngle, 0);
        }

        if (this.animating && this.pendingAnimalUUID != null) {
            WorldPosition fp = furniture().position();
            Location furnitureLoc = new Location(
                    (World) fp.world().platformWorld(), fp.x, fp.y, fp.z);
            FoliaUtil.runLater(this::restoreAnimal, 1L, furnitureLoc);
        }
    }

    private void restoreAnimal() {
        if (!loaded || pendingAnimalUUID == null) return;

        Entity entity = Bukkit.getEntity(pendingAnimalUUID);

        if (!(entity instanceof LivingEntity living)) {
            abortRestore();
            return;
        }
        // 动物尚未归家具区域时保持暂停，不在动物线程修改家具/磨槽。
        if (!Bukkit.isOwnedByCurrentRegion(living)) return;
        this.pendingAnimalUUID = null;
        attachRestoredAnimal(living);
    }

    private void attachRestoredAnimal(LivingEntity living) {
        this.animalWasAI = this.savedAnimalWasAI;
        this.animalHadGravity = this.savedAnimalHadGravity;
        MillstoneAnimals registry = MillstoneAnimals.instance();
        MillstoneAnimals.Profile profile = sourceOrbit ? registry.sourceContactProfile(living) : registry.resolve(living);
        WorldPosition p = furniture().position();
        Location location = living.getLocation();
        double dx = location.getX()-p.x, dy = location.getY()-p.y, dz = location.getZ()-p.z;
        if (!living.isValid() || living.isDead() || living.getWorld() != getBukkitWorld()
                || sourceOrbit && (profile == null || dx*dx+dy*dy+dz*dz >= 25.0)
                || ACTIVE_ANIMAL_PULLERS.putIfAbsent(living.getUniqueId(), this) != null) {
            abortRestore();
            return;
        }
        this.pullingAnimal = living;
        this.pullingAnimalId = living.getUniqueId();
        if (profile != null) {
            this.currentSeconds = (float) profile.secondsPerRevolution();
            this.currentRadius = sourceOrbit ? SOURCE_ORBIT_RADIUS : (float) profile.orbitRadius();
            if (sourceOrbit) this.sourceWorkPeriod = Math.max(1, Math.round(currentSeconds * 20));
        }
        living.setAI(false);
        living.setGravity(false);

        this.currentAngle = this.orbitAngle % 360f;
        this.element.updateRotation(this.currentAngle, 0);

        Location loc = living.getLocation();
        moveToOrbit(loc, currentRadius, orbitAngle, sourceOrbit);
        if (!Bukkit.isOwnedByCurrentRegion(getBukkitWorld(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4)
                || !getBukkitWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            stopSpinning();
            return;
        }
        if (FoliaUtil.isFolia()) {
            AnimalMovement initial = new AnimalMovement(orbitAngle, 0);
            animalMovement = initial;
            living.teleportAsync(loc).whenComplete((success, error) ->
                    initial.finish(error == null && Boolean.TRUE.equals(success)));
        } else if (!living.teleport(loc)) {
            stopSpinning();
        }
    }

    // 动物已不在或已永久移除 磨盘退回静止
    private void abortRestore() {
        pendingAnimalUUID = null;
        animalMovement = null;
        this.animating = false;
        sourceOrbit = false;
        returnEscrowedLead(null);
        furniture().setUnsaved();
        this.element.updateFinalRotation(this.currentAngle);
    }

    @Override
    public void onUnload() {
        loaded = false;
        animalMovement = null;
        if (pullingAnimal != null) {
            ACTIVE_ANIMAL_PULLERS.remove(pullingAnimalId, this);
            pendingAnimalUUID = pullingAnimalId;
            savedAnimalWasAI = animalWasAI;
            savedAnimalHadGravity = animalHadGravity;
            if (!CraftEngine.instance().isStopping()) restoreReleasedAnimal(pullingAnimal, animalWasAI, animalHadGravity);
            pullingAnimal = null;
            pullingAnimalId = null;
        }
        furniture().setUnsaved();
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        CompoundTag data = new CompoundTag();
        data.putBoolean(K_ANIMATING, this.animating);
        data.putFloat(K_ORBIT_ANGLE, this.orbitAngle);
        data.putFloat(K_CURRENT_ANGLE, this.currentAngle % 360f);
        data.putFloat(K_ANIM_SECONDS, this.currentSeconds);
        data.putInt(K_RAW_TICK, this.rawTick);
        data.putInt(K_SOURCE_WORK_PERIOD, sourceWorkPeriod);
        data.putInt(K_SOURCE_BATCH_PERIOD, sourceBatchPeriod);

        UUID animalId = pullingAnimalId != null ? pullingAnimalId : pendingAnimalUUID;
        if (animalId != null) {
            data.putIntArray(K_ANIMAL_UUID, UUIDUtils.uuidToIntArray(animalId));
            data.putBoolean(K_ANIMAL_WAS_AI, pullingAnimalId != null ? animalWasAI : savedAnimalWasAI);
            data.putBoolean(K_ANIMAL_HAD_GRAVITY, pullingAnimalId != null ? animalHadGravity : savedAnimalHadGravity);
            data.putBoolean(K_SOURCE_ORBIT, sourceOrbit);
            data.putBoolean(K_LEAD_ESCROWED, leadEscrowed);
        }

        ListTag grindTag = new ListTag();
        for (int i = 0; i < GRIND_SLOTS; i++) {
            Tag itemTag = BlockEntityNbt.itemTag(grindItems[i]);
            if (itemTag == null) {
                continue;
            }
            CompoundTag e = new CompoundTag();
            e.putInt(K_SLOT, i);
            e.put(K_ITEM, itemTag);
            e.putFloat(K_PROGRESS, grindDegrees[i]);
            e.putInt(K_ROTATIONS, requiredRotations[i]);
            if (cookingPlans[i] != null) e.put(K_PROCESSING_PLAN, cookingPlans[i].save());
            e.putBoolean(K_PROCESSING_BLOCKED, processingBlocked[i]);
            grindTag.add(e);
        }
        data.put(K_GRIND_ITEMS, grindTag);
        if (!outputs.isEmpty()) data.put(K_OUTPUT_ITEMS, BlockEntityNbt.saveSlots(outputs.snapshot()));
        data.putInt(K_GRIND_DATA_VERSION, VersionHelper.WORLD_VERSION);
        tag.put(DATA_KEY, data);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        pendingAnimalUUID = null;
        sourceOrbit = false;
        leadEscrowed = false;
        this.animating = false;
        sourceWorkPeriod = SOURCE_UNBOUND_WORK_TICKS;
        sourceBatchPeriod = SOURCE_UNBOUND_WORK_TICKS;
        for (int i = 0; i < GRIND_SLOTS; i++) {
            grindItems[i] = Item.empty();
            grindDegrees[i] = 0f;
            requiredRotations[i] = 0;
            cookingPlans[i] = null;
            processingBlocked[i] = false;
        }
        filledSlots = 0;
        outputs.clear();

        CompoundTag data = tag.getCompound(DATA_KEY);
        if (data == null) return;
        this.animating = data.getBoolean(K_ANIMATING, false);
        this.orbitAngle = data.getFloat(K_ORBIT_ANGLE, 0f);
        this.currentAngle = data.getFloat(K_CURRENT_ANGLE, 0f);
        this.currentSeconds = data.getFloat(K_ANIM_SECONDS, (float) MillstoneAnimals.PLAYER_SECONDS);
        this.rawTick = data.getInt(K_RAW_TICK, 0);
        this.sourceWorkPeriod = Math.max(1, data.getInt(K_SOURCE_WORK_PERIOD, SOURCE_UNBOUND_WORK_TICKS));
        this.sourceBatchPeriod = Math.max(1, data.getInt(K_SOURCE_BATCH_PERIOD, SOURCE_UNBOUND_WORK_TICKS));

        int[] animalUuid = data.getIntArray(K_ANIMAL_UUID);
        if (this.animating && animalUuid != null && animalUuid.length == 4) {
            this.pendingAnimalUUID = UUIDUtils.uuidFromIntArray(animalUuid);
            this.savedAnimalWasAI = data.getBoolean(K_ANIMAL_WAS_AI, true);
            this.savedAnimalHadGravity = data.getBoolean(K_ANIMAL_HAD_GRAVITY, true);
            this.sourceOrbit = data.getBoolean(K_SOURCE_ORBIT, false);
            this.leadEscrowed = data.getBoolean(K_LEAD_ESCROWED, false);
        } else this.animating = false;

        int gdv = data.getInt(K_GRIND_DATA_VERSION, Config.itemDataFixerUpperFallbackVersion());
        ListTag outputTag = data.getList(K_OUTPUT_ITEMS);
        if (outputTag != null) {
            Item[] slots = new Item[MillstoneOutputBuffer.SLOTS];
            BlockEntityNbt.loadSlots(outputTag, gdv, slots);
            outputs.restore(slots);
        }
        ListTag grindTag = data.getList(K_GRIND_ITEMS);
        if (grindTag != null) {
            for (Tag t : grindTag) {
                if (!(t instanceof CompoundTag e)) {
                    continue;
                }
                int slot = e.getInt(K_SLOT, -1);
                if (slot < 0 || slot >= GRIND_SLOTS) {
                    continue;
                }
                Object nms = ItemStackUtils.parseMinecraftItem(e.getCompound(K_ITEM), gdv);
                Item loaded = nms == null ? Item.empty() : ItemStackUtils.wrap(nms);
                if (ItemUtils.isEmpty(loaded)) {
                    continue;
                }
                // 同一 slot 在存档里出现两次时只计一次 多计会让 grindIsEmpty 永假 磨盘空转不停
                if (grindItems[slot].isEmpty()) {
                    filledSlots++;
                }
                grindItems[slot] = loaded;
                float progress = e.getFloat(K_PROGRESS, 0f);
                grindDegrees[slot] = Float.isFinite(progress) ? Math.max(0, progress) : 0;
                requiredRotations[slot] = Math.max(1, e.getInt(K_ROTATIONS, behavior.grindRotations));
                cookingPlans[slot] = e.containsKey(K_PROCESSING_PLAN) ? CookingPlan.load(e.getCompound(K_PROCESSING_PLAN))
                        : FoodRecipeRegistry.instance().planAccurate(ApplianceType.MILLSTONE, loaded.id(), requiredRotations[slot])
                                .withWorkRequired(requiredRotations[slot]);
                if (cookingPlans[slot].valid()) requiredRotations[slot] = Math.max(1, cookingPlans[slot].workRequired());
                processingBlocked[slot] = e.getBoolean(K_PROCESSING_BLOCKED, false);
            }
        }
    }

    public WorldPosition position() {
        return furniture().position();
    }

    // 关服只做纯内存清理 静态表不清会连着旧 ClassLoader 一起泄漏
    public static void clearAll() {
        ACTIVE_ANIMAL_PULLERS.clear();
    }
}
