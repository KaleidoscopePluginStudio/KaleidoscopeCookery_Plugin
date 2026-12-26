package net.kaleidoscope.cookery.block.entity;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import net.kaleidoscope.cookery.api.event.MillstoneGrindCompleteEvent;
import net.kaleidoscope.cookery.block.behavior.MillstoneBehavior;
import net.kaleidoscope.cookery.block.entity.render.Particles;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.recipe.ApplianceFoodRegistry;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.CookingPlan;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.util.EventUtils;
import net.kaleidoscope.cookery.util.FoliaUtil;
import net.kaleidoscope.cookery.util.Hands;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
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
import net.momirealms.craftengine.core.sound.SoundSource;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.context.InteractEntityContext;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

public class MillstoneController extends FurnitureController {

    public static final ConcurrentHashMap<UUID, MillstoneController> ACTIVE_ANIMAL_PULLERS = new ConcurrentHashMap<>();
    private record MillBlockKey(UUID world, int x, int y, int z) { }
    private static final ConcurrentHashMap<MillBlockKey, MillstoneController> BY_BLOCK = new ConcurrentHashMap<>();

    public static final int GRIND_SLOTS = 8;

    private static final int VISUAL_UPDATE_INTERVAL = 5;
    private static final int PUSH_VISUAL_INTERVAL = 2;
    private static final int GRIND_PARTICLE_INTERVAL = 5;
    private static final int GRIND_PARTICLE_PHASE = 2;
    private static final int GRIND_SOUND_INTERVAL = 25;
    private static final int GRIND_PARTICLE_COUNT = 5;
    private static final double EJECT_OFFSET = 0.6;
    private static final double EJECT_HEIGHT = 1.0;
    private static final double EJECT_SPEED = 0.25;
    private static final double EJECT_LIFT = 0.12;
    private static final int EJECT_PICKUP_DELAY = 10;

    private static final Key[] MILLSTONE_SOUNDS = {
            Key.of("kaleidoscopecookery:millstone_0"),
            Key.of("kaleidoscopecookery:millstone_1"),
            Key.of("kaleidoscopecookery:millstone_2"),
            Key.of("kaleidoscopecookery:millstone_3"),
            Key.of("kaleidoscopecookery:millstone_4"),
            Key.of("kaleidoscopecookery:millstone_5"),
    };

    private final MillstoneBehavior behavior;
    final MillstoneElement element;
    final MillstonePushPhysics pushPhysics;
    final MillstoneAnimalDriver animalDriver;

    final Item[] grindItems = new Item[GRIND_SLOTS];
    final MillstoneOutputBuffer outputs = new MillstoneOutputBuffer();
    final float[] grindDegrees = new float[GRIND_SLOTS];
    final int[] requiredRotations = new int[GRIND_SLOTS];
    final CookingPlan[] cookingPlans = new CookingPlan[GRIND_SLOTS];
    final boolean[] processingBlocked = new boolean[GRIND_SLOTS];

    boolean completingBatch;
    int filledSlots;
    boolean animating;
    int rawTick;
    float orbitAngle;
    float currentAngle;
    UUID lastPusher;
    boolean loaded;
    private boolean removed;
    private ScheduledTask tickRecovery;
    private long lastDrivenTick = Long.MIN_VALUE;

    private int pushVisualTick;
    private boolean pushVisualPending;

    public static MillstoneController at(World world, int x, int y, int z) {
        return world == null ? null : BY_BLOCK.get(new MillBlockKey(world.getUID(), x, y, z));
    }

    public MillstoneController(Furniture furniture, MillstoneBehavior behavior) {
        super(furniture);
        this.behavior = behavior;
        Arrays.fill(this.grindItems, Item.empty());
        this.element = new MillstoneElement(this, furniture.position());
        this.pushPhysics = new MillstonePushPhysics(furniture.position(), behavior);
        this.animalDriver = new MillstoneAnimalDriver(this);
    }

    private MillBlockKey myBlockKey() {
        WorldPosition p = furniture().position();
        World w = (World) p.world().platformWorld();
        return new MillBlockKey(w.getUID(), (int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
    }

    public MillstoneBehavior behavior() {
        return this.behavior;
    }

    public boolean canGrind(Item item) {
        return ApplianceFoodRegistry.instance().isAllowed(ApplianceType.MILLSTONE, item.id());
    }

    public boolean tryAddGrind(Item item) {
        return tryAddBatch(item, 1);
    }

    boolean tryAddBatch(Item item, int count) {
        if (count < 1 || count > GRIND_SLOTS || ItemUtils.isEmpty(item)
                || count > item.count() || !grindIsEmpty() || !this.outputs.isEmpty() || this.completingBatch) {
            return false;
        }
        return FoodRecipeRegistry.instance().readSnapshot(() -> {
            if (!canGrind(item)) {
                return false;
            }
            // Validate every roll before publishing a slot or debiting a hopper/animal batch.
            CookingPlan[] plans = new CookingPlan[count];
            for (int i = 0; i < count; i++) {
                plans[i] = FoodRecipeRegistry.instance().planAccurate(ApplianceType.MILLSTONE,
                        item.id(), Math.max(1, this.behavior.grindRotations));
                if (!plans[i].valid()) return false;
            }
            this.animalDriver.sourceBatchPeriod = this.animalDriver.sourceWorkPeriod;
            for (int i = 0; i < count; i++) {
                this.grindItems[i] = item.copyWithCount(1);
                this.grindDegrees[i] = 0f;
                this.cookingPlans[i] = plans[i];
                this.requiredRotations[i] = Math.max(1, this.cookingPlans[i].workRequired());
                this.processingBlocked[i] = false;
                this.filledSlots++;
                this.element.spawnGrindSlot(i, this.grindItems[i]);
            }
            markUnsaved();
            return true;
        });
    }

    private void clearGrindSlot(int i) {
        if (!this.grindItems[i].isEmpty()) {
            this.filledSlots--;
        }
        this.grindItems[i] = Item.empty();
        this.grindDegrees[i] = 0f;
        this.requiredRotations[i] = 0;
        this.cookingPlans[i] = null;
        this.processingBlocked[i] = false;
        this.element.removeGrindSlot(i);
    }

    public boolean takeGrind(Player player, InteractionHand hand) {
        if (this.completingBatch || !this.outputs.isEmpty()) {
            return false;
        }
        for (int i = 0; i < GRIND_SLOTS; i++) {
            if (this.grindItems[i].isEmpty() || !this.processingBlocked[i]) {
                continue;
            }
            Item taken = this.grindItems[i].copy();
            clearGrindSlot(i);
            markUnsaved();
            InventoryUtils.giveOrHold(player, hand, taken);
            return true;
        }
        return false;
    }

    public boolean grindIsEmpty() {
        return this.filledSlots == 0;
    }

    boolean hasProcessableGrind() {
        for (int i = 0; i < GRIND_SLOTS; i++) {
            if (!this.grindItems[i].isEmpty() && !this.processingBlocked[i]) {
                return true;
            }
        }
        return false;
    }

    private void advanceGrind(float degrees) {
        advanceGrind(degrees, false);
    }

    void advanceGrind(float degrees, boolean sourceTimed) {
        if (!this.outputs.isEmpty() || this.completingBatch) {
            return;
        }
        List<Item> products = null;
        List<Integer> completedSlots = null;
        for (int i = 0; i < GRIND_SLOTS; i++) {
            if (this.grindItems[i].isEmpty() || this.processingBlocked[i]) {
                continue;
            }
            CookingPlan plan = this.cookingPlans[i];
            if (plan == null) {
                plan = FoodRecipeRegistry.instance().planAccurate(ApplianceType.MILLSTONE,
                        this.grindItems[i].id(), this.requiredRotations[i]).withWorkRequired(this.requiredRotations[i]);
                this.cookingPlans[i] = plan;
            }
            if (!plan.valid()) {
                blockProcessing(i);
                continue;
            }
            this.grindDegrees[i] = Math.min(this.requiredRotations[i] * 360f, this.grindDegrees[i] + degrees);
            if (this.grindDegrees[i] + (sourceTimed ? 0.002f : 0) < this.requiredRotations[i] * 360f) {
                continue;
            }
            Optional<List<Item>> built = plan.matched()
                    ? plan.buildOutputs()
                    : Optional.of(List.of(this.grindItems[i].copy()));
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

        if (this.rawTick % 20 == 0) {
            markUnsaved();
        }
        if (products == null) {
            return;
        }
        this.completingBatch = true;
        try {
            if (!bufferProducts(products)) {
                for (int slot : completedSlots) {
                    this.processingBlocked[slot] = true;
                }
                markUnsaved();
                return;
            }
            for (int slot : completedSlots) {
                clearGrindSlot(slot);
            }
            markUnsaved();
            if (!this.outputs.isEmpty()) {
                this.element.refreshAllGrind();
            }
        } finally {
            this.completingBatch = false;
        }
    }

    private void blockProcessing(int slot) {
        if (this.processingBlocked[slot]) {
            return;
        }
        this.processingBlocked[slot] = true;
        java.util.logging.Logger.getLogger(MillstoneController.class.getName()).warning(
                "石磨配方快照无效或产物不可用，保留原料并暂停槽 " + slot + "：" + furniture().position());
        markUnsaved();
    }

    public Item grindItem(int slot) {
        return this.grindItems[slot];
    }

    public float grindDegrees(int slot) {
        return this.grindDegrees[slot];
    }

    public int requiredRotations(int slot) {
        return this.requiredRotations[slot];
    }

    public boolean hasPullingAnimal() {
        return this.animalDriver.hasPullingAnimal();
    }

    Item displayedGrindItem(int slot) {
        if (this.outputs.isEmpty()) {
            return this.grindItems[slot];
        }
        Item first = this.outputs.slot(0);
        return first != null && slot < first.count() ? first : Item.empty();
    }

    private double[] facingDir() {
        double rad = Math.toRadians(furniture().position().yRot());
        return new double[]{-Math.sin(rad), Math.cos(rad)};
    }

    private org.bukkit.entity.Item ejectFromOutlet(ItemStack stack) {
        World world = getBukkitWorld();
        WorldPosition pos = furniture().position();
        double[] dir = facingDir();
        Location loc = new Location(world,
                pos.x + dir[0] * EJECT_OFFSET, pos.y + EJECT_HEIGHT, pos.z + dir[1] * EJECT_OFFSET);
        if (!Bukkit.isOwnedByCurrentRegion(world, loc.getBlockX() >> 4, loc.getBlockZ() >> 4)
                || !world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            loc.setX(pos.x);
            loc.setZ(pos.z);
        }
        org.bukkit.entity.Item dropped = world.dropItem(loc, stack);
        dropped.setVelocity(new Vector(dir[0] * EJECT_SPEED, EJECT_LIFT, dir[1] * EJECT_SPEED));
        return dropped;
    }

    void ejectLead() {
        ejectFromOutlet(new ItemStack(Material.LEAD));
    }

    private boolean bufferProducts(List<Item> products) {
        List<ItemStack> stacks = new ArrayList<>();
        for (Item product : products) {
            if (!product.isEmpty()) {
                stacks.add(ItemStackUtils.getBukkitStack(product.minecraftItem()));
            }
        }
        if (stacks.isEmpty()) {
            return true;
        }
        WorldPosition pos = furniture().position();
        Location location = new Location((World) pos.world().platformWorld(), pos.x, pos.y, pos.z);
        org.bukkit.entity.Player pusher = this.lastPusher == null ? null : Bukkit.getPlayer(this.lastPusher);
        MillstoneGrindCompleteEvent event = new MillstoneGrindCompleteEvent(pusher, location, stacks);
        if (EventUtils.fireAndCheckCancel(event)) {
            return false;
        }
        MillstoneOutputBuffer prepared = new MillstoneOutputBuffer();
        for (ItemStack stack : stacks) {
            if (stack != null && !stack.isEmpty()) {
                prepared.insert(BukkitItemManager.instance().wrap(stack));
            }
        }
        this.outputs.restore(prepared.snapshot());
        return true;
    }

    private void releaseProductsOnPhase() {
        if (this.outputs.isEmpty() || this.completingBatch) {
            return;
        }
        World world = getBukkitWorld();
        if (!MillstoneOutputBuffer.isReleasePhase(world.getGameTime())) {
            return;
        }
        WorldPosition pos = furniture().position();
        double[] dir = facingDir();
        int dx = Math.abs(dir[0]) > Math.abs(dir[1]) ? (int) Math.signum(dir[0]) : 0;
        int dz = dx == 0 ? (int) Math.signum(dir[1]) : 0;
        Location at = new Location(world, Math.floor(pos.x) + 0.5 + dx, Math.floor(pos.y),
                Math.floor(pos.z) + 0.5 + dz);
        int cx = at.getBlockX() >> 4;
        int cz = at.getBlockZ() >> 4;
        if (!Bukkit.isOwnedByCurrentRegion(world, cx, cz) || !world.isChunkLoaded(cx, cz)) {
            return;
        }
        this.completingBatch = true;
        try {
            this.outputs.drain(stack -> world.dropItem(at, ItemStackUtils.getBukkitStack(stack.minecraftItem()), item -> {
                item.setVelocity(new Vector());
                item.setPickupDelay(EJECT_PICKUP_DELAY);
            }));
        } finally {
            this.completingBatch = false;
            markUnsaved();
            this.element.refreshAllGrind();
        }
    }

    private void grindParticles() {
        Item current = null;
        for (int i = 0; i < GRIND_SLOTS; i++) {
            if (!this.grindItems[i].isEmpty()) {
                current = this.grindItems[i];
                break;
            }
        }
        if (current == null) {
            return;
        }
        World world = getBukkitWorld();
        float baseYaw = MillstoneAnimation.baseYawRad(furniture().position().yRot());
        Vector3f p = MillstoneAnimation.stoneTranslation(baseYaw, this.currentAngle);
        double px = furniture().position().x + p.x;
        double py = furniture().position().y + 1.0;
        double pz = furniture().position().z + p.z;
        try {
            ItemStack stack = ItemStackUtils.getBukkitStack(current.minecraftItem());
            Particles.emit(world, Particle.ITEM, px, py, pz, GRIND_PARTICLE_COUNT, 0.1, 0.1, 0.1, 0.05, stack);
        } catch (RuntimeException ignored) {
            // Decorative particle only on hot tick path.
        }
    }

    void playMillstoneSound(float volume, float pitch) {
        Key sound = MILLSTONE_SOUNDS[ThreadLocalRandom.current().nextInt(MILLSTONE_SOUNDS.length)];
        furniture().position().world().playSound(furniture().position(), sound, volume, pitch, SoundSource.BLOCK);
    }

    private void playGrindSound() {
        playMillstoneSound(0.5f, 0.9f + ThreadLocalRandom.current().nextFloat() * 0.2f);
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public FurnitureTicker createFurnitureTicker() {
        return new FurnitureTickBridge(this, () -> {
            if (!this.loaded) return;
            cancelTickRecovery();
            driveOnce();
        });
    }

    // CE registers by metadata entity ID before onLoad. If a previous ticker still holds
    // that ID, this controller can receive interactions but never receive a tick.
    // A healthy CE tick cancels the probe before its first run. No global polling.
    private void watchTicks() {
        if (!this.loaded || !ownsFurniture()) return;
        long now = tickClock();
        if (this.lastDrivenTick == now || this.lastDrivenTick == now - 1) return;
        armTickRecovery();
    }

    private void armTickRecovery() {
        if (this.tickRecovery != null && !this.tickRecovery.isCancelled()) return;
        if (!(furniture().metaDataEntity().platformEntity() instanceof org.bukkit.entity.Entity entity)) return;
        this.tickRecovery = SafeScheduler.runEntityAtFixedRate(KaleidoscopeCookeryPlugin.instance(), entity,
                task -> {
                    if (task != this.tickRecovery || !this.loaded || !entity.isValid()
                            || CraftEngineFurniture.getLoadedFurnitureByMetaEntity(entity) != furniture()) {
                        task.cancel();
                        if (task == this.tickRecovery) this.tickRecovery = null;
                        return;
                    }
                    if (ownsFurniture() && entity.getWorld() == getBukkitWorld()) driveOnce();
                }, null, 3L, 1L);
    }

    private void cancelTickRecovery() {
        ScheduledTask task = this.tickRecovery;
        this.tickRecovery = null;
        if (task != null) task.cancel();
    }

    private long tickClock() {
        return FoliaUtil.isFolia() ? getBukkitWorld().getGameTime() : Bukkit.getCurrentTick();
    }

    // Both sources execute on the owner thread. Claim the tick before any event can re-enter.
    private void driveOnce() {
        long now = tickClock();
        if (this.lastDrivenTick == now) return;
        this.lastDrivenTick = now;
        tick();
    }

    @Override
    public void onPlayerTrack(Player player) {
        watchTicks();
    }

    World getBukkitWorld() {
        return (World) furniture().position().world().platformWorld();
    }

    boolean ownsFurniture() {
        WorldPosition pos = furniture().position();
        return Bukkit.isOwnedByCurrentRegion(getBukkitWorld(),
                ((int) Math.floor(pos.x)) >> 4, ((int) Math.floor(pos.z)) >> 4);
    }

    void runAtFurniture(Runnable task) {
        WorldPosition pos = furniture().position();
        FoliaUtil.run(task, new Location(getBukkitWorld(), pos.x, pos.y, pos.z));
    }

    void markUnsaved() {
        furniture().setUnsaved();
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

    public void releaseAnimalRefs() {
        if (!ownsFurniture()) {
            runAtFurniture(this::releaseAnimalRefs);
            return;
        }
        this.animalDriver.releaseAnimalRefs();
    }

    public void stopSpinning(Player leadRecipient) {
        if (!ownsFurniture()) {
            runAtFurniture(() -> stopSpinning(leadRecipient));
            return;
        }
        this.animalDriver.stopSpinning(leadRecipient);
    }

    public void tick() {
        if (!this.loaded) {
            return;
        }
        releaseProductsOnPhase();
        if (this.animalDriver.tick()) {
            return;
        }
        if (!this.outputs.isEmpty() || !hasProcessableGrind()) {
            return;
        }
        tickPlayerDriven();
    }

    void commitAnimalStep(float nextAngle, float degrees) {
        this.orbitAngle = nextAngle;
        if (degrees <= 0f) {
            return;
        }
        this.currentAngle += degrees;
        if (this.rawTick % VISUAL_UPDATE_INTERVAL == 0) {
            this.element.updateRotation(this.currentAngle, VISUAL_UPDATE_INTERVAL);
        }
        if (this.rawTick % MillstonePushPhysics.SHOVE_INTERVAL == 0) {
            this.pushPhysics.shoveBystanders(furniture().position(), furniture().trackedBy(), this.orbitAngle);
        }
        grindEffects();
        this.rawTick++;
        advanceGrind(this.animalDriver.sourceOrbit ? 360f / this.animalDriver.sourceBatchPeriod : degrees,
                this.animalDriver.sourceOrbit);
        wrapOrbitAngle();
        if (!this.animalDriver.sourceOrbit && grindIsEmpty()) {
            settleAnimalRotation();
        }
    }

    void settleAnimalRotation() {
        if (Float.compare(this.currentAngle, this.orbitAngle) != 0) {
            this.currentAngle = this.orbitAngle;
            markUnsaved();
        }
        this.element.updateFinalRotation(this.currentAngle);
    }

    private void tickPlayerDriven() {
        float advance = this.pushPhysics.pushAdvance(
                furniture().position(),
                furniture().trackedBy(),
                this.orbitAngle,
                this.rawTick,
                id -> this.lastPusher = id);
        if (advance <= 0f) {
            if (this.pushVisualPending) {
                this.pushVisualPending = false;
                this.pushVisualTick = 0;
                this.element.updateFinalRotation(this.currentAngle);
            }
            return;
        }
        this.currentAngle += advance;
        this.orbitAngle += advance;
        this.pushVisualPending = true;
        if (++this.pushVisualTick >= PUSH_VISUAL_INTERVAL) {
            this.pushVisualTick = 0;
            this.element.updateRotation(this.currentAngle, PUSH_VISUAL_INTERVAL);
        }
        grindEffects();
        this.rawTick++;
        advanceGrind(advance);
        wrapOrbitAngle();
        if (grindIsEmpty() && this.pushVisualPending) {
            this.pushVisualPending = false;
            this.pushVisualTick = 0;
            this.element.updateFinalRotation(this.currentAngle);
        }
    }

    private void grindEffects() {
        if (this.rawTick % GRIND_PARTICLE_INTERVAL == GRIND_PARTICLE_PHASE && Particles.applianceEnabled()) {
            grindParticles();
        }
        if (this.rawTick % GRIND_SOUND_INTERVAL == 0) {
            playGrindSound();
        }
    }

    private void wrapOrbitAngle() {
        if (this.currentAngle >= 360f) {
            this.currentAngle %= 360f;
        }
        if (this.orbitAngle >= 360f) {
            this.orbitAngle -= 360f;
            markUnsaved();
        }
    }

    public boolean spinWithAnimal(LivingEntity animal, org.bukkit.entity.Player owner, boolean doInitialTeleport) {
        return this.animalDriver.spinWithAnimal(animal, owner, doInitialTeleport);
    }

    public void onPullerDamaged(UUID damagedAnimal) {
        if (!ownsFurniture()) {
            runAtFurniture(() -> onPullerDamaged(damagedAnimal));
            return;
        }
        this.animalDriver.onPullerDamaged(damagedAnimal);
    }

    public boolean isAnimating() {
        return this.animating;
    }

    public float currentAngle() {
        return this.currentAngle;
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
        if (context.getHand() != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        Player player = context.getPlayer();
        if (!InteractGuard.canInteract(player, furniture().position())) {
            return InteractionResult.PASS;
        }
        watchTicks();
        org.bukkit.entity.Player bukkitPlayer = (org.bukkit.entity.Player) player.platformPlayer();

        InteractionHand toolHand = Hands.toolHand(player, MillstoneController::isMillstoneTool);
        Item toolItem = player.getItemInHand(toolHand);
        boolean vanillaTool = !ItemUtils.isEmpty(toolItem) && toolItem.id().equals(toolItem.vanillaId());
        ItemStack toolStack = vanillaTool ? ItemStackUtils.getBukkitStack(toolItem) : null;
        Material toolMat = toolStack == null ? Material.AIR : toolStack.getType();

        if (player.isSneaking()) {
            return handleSneak(player, toolMat == Material.SHEARS);
        }
        if (toolMat == Material.LEAD) {
            InteractionResult r = this.animalDriver.handleLeash(player, bukkitPlayer);
            if (r != InteractionResult.PASS) {
                return r;
            }
        }
        if (toolMat.name().endsWith("_SPAWN_EGG")) {
            InteractionResult r = this.animalDriver.handleSpawnEgg(player, toolMat, toolItem);
            if (r != InteractionResult.PASS) {
                return r;
            }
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

    private static boolean isMillstoneTool(Item item) {
        if (ItemUtils.isEmpty(item) || !item.id().equals(item.vanillaId())) {
            return false;
        }
        Material m = ItemStackUtils.getBukkitStack(item).getType();
        return m == Material.SHEARS || m == Material.LEAD || m.name().endsWith("_SPAWN_EGG");
    }

    private InteractionResult handleSneak(Player player, boolean hasShears) {
        if (!hasShears || !isAnimating() || this.animalDriver.pullingAnimal == null) {
            return InteractionResult.PASS;
        }
        stopSpinning(player);
        player.swingHand(InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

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
        if (this.removed) {
            return;
        }
        this.removed = true;
        this.loaded = false;
        cancelTickRecovery();
        BY_BLOCK.remove(myBlockKey(), this);
        stopSpinning();
        List<Item> toDrop = new ArrayList<>();
        for (int i = 0; i < GRIND_SLOTS; i++) {
            if (!this.grindItems[i].isEmpty()) {
                toDrop.add(this.grindItems[i]);
                clearGrindSlot(i);
            }
        }
        World world = getBukkitWorld();
        Location dropLoc = new Location(world,
                furniture().position().x, furniture().position().y, furniture().position().z);
        for (Item item : toDrop) {
            world.dropItemNaturally(dropLoc, ItemStackUtils.getBukkitStack(item.minecraftItem()));
        }
        this.outputs.drain(stack -> world.dropItemNaturally(dropLoc, ItemStackUtils.getBukkitStack(stack.minecraftItem())));
    }

    @Override
    public void onLoad() {
        BY_BLOCK.put(myBlockKey(), this);
        this.loaded = true;
        this.refreshRendering();
        this.element.refreshAllGrind();
        if (!this.animating) {
            this.element.updateRotation(this.currentAngle, 0);
        }
        this.animalDriver.onLoad();
        armTickRecovery();
    }

    @Override
    public void onUnload() {
        BY_BLOCK.remove(myBlockKey(), this);
        this.loaded = false;
        cancelTickRecovery();
        this.animalDriver.onUnload();
        markUnsaved();
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        MillstoneInventoryCodec.save(this, tag);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        MillstoneInventoryCodec.load(this, tag);
    }

    public WorldPosition position() {
        return furniture().position();
    }

    public static void clearAll() {
        BY_BLOCK.values().forEach(MillstoneController::cancelTickRecovery);
        ACTIVE_ANIMAL_PULLERS.clear();
        BY_BLOCK.clear();
    }
}
