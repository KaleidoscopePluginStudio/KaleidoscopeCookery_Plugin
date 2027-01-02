package net.kaleidoscope.cookery.block.entity;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;
import net.kaleidoscope.cookery.api.MillstoneAnimals;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.util.Localization;
import net.kaleidoscope.cookery.util.MessageKeys;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * Animal pulling AI, orbit step movement, leash/spawn-egg binding, donkey/mule auto-feed,
 * and restore/release lifecycle extracted from {@link MillstoneController}.
 */
final class MillstoneAnimalDriver {
    static final int SOURCE_UNBOUND_WORK_TICKS = 200;

    private static final double LEASH_SEARCH_RADIUS = 20;
    private static final int LEASH_SEARCH_CHUNK_RADIUS = ((int) LEASH_SEARCH_RADIUS >> 4) + 1;
    private static final int RESTORE_INTERVAL = 20;
    private static final int SOURCE_FEED_INTERVAL = 10;
    private static final float SOURCE_ORBIT_RADIUS = 2.0f;
    private static final double STEP_FACTOR = 0.8;
    private static final double MAX_STEP = 0.25;
    private static final double YAW_UPDATE_EPSILON = 1e-6;
    private static final double LEAD_DROP_SEARCH_RADIUS = 2.0;
    private static final int LEAD_DROP_SEARCH_CHUNK_RADIUS = 1;
    private static final int FRESH_DROP_MAX_TICKS = 2;
    private static volatile Method cachedDropLeash;
    private static volatile Method cachedRemoveLeash;
    private static volatile boolean leashMethodsResolved;

    static final class AnimalMovement {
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

    private final MillstoneController controller;

    float currentSeconds = (float) MillstoneAnimals.PLAYER_SECONDS;
    float currentRadius = (float) MillstoneAnimals.DEFAULT_ORBIT_RADIUS;
    UUID pendingAnimalUUID;
    UUID pullingAnimalId;
    boolean savedAnimalWasAI = true;
    boolean savedAnimalHadGravity = true;
    boolean sourceOrbit;
    int sourceWorkPeriod = SOURCE_UNBOUND_WORK_TICKS;
    int sourceBatchPeriod = SOURCE_UNBOUND_WORK_TICKS;
    boolean leadEscrowed;
    AnimalMovement animalMovement;
    LivingEntity pullingAnimal;
    Object pullingAnimalRaw;
    int lastCheckedBlockX = Integer.MIN_VALUE;
    int lastCheckedBlockY = Integer.MIN_VALUE;
    int lastCheckedBlockZ = Integer.MIN_VALUE;
    int standCheckCooldown;
    boolean animalWasAI = true;
    boolean animalHadGravity = true;
    private BoundingBox contactFootprint;
    private BoundingBox feedBounds;

    MillstoneAnimalDriver(MillstoneController controller) {
        this.controller = controller;
    }

    void resetLoadedState() {
        this.pendingAnimalUUID = null;
        this.sourceOrbit = false;
        this.leadEscrowed = false;
        this.sourceWorkPeriod = SOURCE_UNBOUND_WORK_TICKS;
        this.sourceBatchPeriod = SOURCE_UNBOUND_WORK_TICKS;
    }

    boolean hasPullingAnimal() {
        return this.pullingAnimal != null && Bukkit.isOwnedByCurrentRegion(this.pullingAnimal) && this.pullingAnimal.isValid();
    }

    private boolean allowed(boolean automatic) {
        var animals = MillstoneAnimals.instance();
        return automatic ? animals.autoAttachEnabled() : animals.pullingEnabled();
    }

    boolean tick() {
        // Release on the furniture's region, not on the thread that reloaded config.yml.
        if (this.pullingAnimal != null && !allowed(this.sourceOrbit)) {
            stopSpinning(null);
            return false;
        }
        if (this.controller.animating && this.pullingAnimal == null && this.pendingAnimalUUID != null) {
            if (this.controller.rawTick++ % RESTORE_INTERVAL == 0) {
                restoreAnimal();
            }
            return true;
        }
        if (this.animalMovement != null && !consumeAnimalMovement()) {
            return true;
        }
        if (!this.controller.animating && allowed(true)) {
            acquireSourceContact();
        }
        if (this.controller.animating && this.pullingAnimal != null) {
            if (KaleidoscopeCookeryPlugin.instance().features().enabled("millstone-auto-feed")) {
                tryFeedAnimalBatch();
            }
            if (this.sourceOrbit || (this.controller.outputs.isEmpty() && this.controller.hasProcessableGrind())) {
                tickAnimalDriven();
            }
            return true;
        }
        return false;
    }

    void onLoad() {
        if (this.controller.animating && this.pendingAnimalUUID != null) {
            WorldPosition fp = this.controller.position();
            Location furnitureLoc = new Location(
                    (World) fp.world().platformWorld(), fp.x, fp.y, fp.z);
            SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(), furnitureLoc, this::restoreAnimal, 1L);
        }
    }

    void onUnload() {
        this.animalMovement = null;
        this.pullingAnimalRaw = null;
        if (this.pullingAnimal != null) {
            MillstoneController.ACTIVE_ANIMAL_PULLERS.remove(this.pullingAnimalId, this.controller);
            this.pendingAnimalUUID = this.pullingAnimalId;
            this.savedAnimalWasAI = this.animalWasAI;
            this.savedAnimalHadGravity = this.animalHadGravity;
            if (!CraftEngine.instance().isStopping()) {
                restoreReleasedAnimal(this.pullingAnimal, this.animalWasAI, this.animalHadGravity);
            }
            this.pullingAnimal = null;
            this.pullingAnimalId = null;
        }
    }

    void releaseAnimalRefs() {
        if (this.pullingAnimal != null) {
            MillstoneController.ACTIVE_ANIMAL_PULLERS.remove(this.pullingAnimalId, this.controller);
            this.pullingAnimal = null;
        }
        this.pullingAnimalRaw = null;
        this.lastCheckedBlockX = Integer.MIN_VALUE;
        this.standCheckCooldown = 0;
        this.pullingAnimalId = null;
        this.pendingAnimalUUID = null;
        this.animalMovement = null;
        if (this.controller.loaded) {
            returnEscrowedLead(null);
            this.controller.markUnsaved();
        }
        this.sourceOrbit = false;
        this.controller.animating = false;
        this.controller.rawTick = 0;
    }

    void stopSpinning(Player leadRecipient) {
        if (this.pullingAnimal != null) {
            this.controller.settleAnimalRotation();
            MillstoneController.ACTIVE_ANIMAL_PULLERS.remove(this.pullingAnimalId, this.controller);
            restoreReleasedAnimal(this.pullingAnimal, this.animalWasAI, this.animalHadGravity);
            this.pullingAnimal = null;
        }
        this.pullingAnimalRaw = null;
        this.lastCheckedBlockX = Integer.MIN_VALUE;
        this.standCheckCooldown = 0;
        returnEscrowedLead(leadRecipient);
        this.sourceOrbit = false;
        this.pullingAnimalId = null;
        this.pendingAnimalUUID = null;
        this.animalMovement = null;
        this.controller.animating = false;
        this.controller.rawTick = 0;
        this.controller.markUnsaved();
    }

    void onPullerDamaged(UUID damagedAnimal) {
        if (this.controller.loaded && this.controller.animating && damagedAnimal.equals(this.pullingAnimalId)) {
            this.controller.stopSpinning();
        }
    }

    boolean spinWithAnimal(LivingEntity animal, org.bukkit.entity.Player owner, boolean doInitialTeleport) {
        if (!this.controller.ownsFurniture() || !Bukkit.isOwnedByCurrentRegion(animal) || !MillstoneAnimals.isAdult(animal)) {
            return false;
        }
        return bindAnimal(animal, owner != null, doInitialTeleport, false, MillstoneAnimals.instance().resolve(animal));
    }

    InteractionResult handleLeash(Player player, org.bukkit.entity.Player bukkitPlayer) {
        if (this.controller.isAnimating()) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (!allowed(false)) return InteractionResult.PASS;
        LivingEntity target = findLeashedAnimal(bukkitPlayer);
        if (target == null || !MillstoneAnimals.isAdult(target)) {
            return InteractionResult.PASS;
        }
        if (!spinWithAnimal(target, null, true)) {
            return InteractionResult.PASS;
        }
        if (unleashWithoutDrop(target, bukkitPlayer)) {
            this.leadEscrowed = true;
            this.controller.markUnsaved();
        }
        player.sendActionBar(Localization.component(MessageKeys.MILLSTONE_STOP_ANIMAL_HINT));
        player.swingHand(InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    InteractionResult handleSpawnEgg(Player player, Material mat, Item eggItem) {
        if (ItemUtils.isEmpty(eggItem) || !eggItem.id().equals(eggItem.vanillaId())) {
            return InteractionResult.PASS;
        }
        if (this.controller.isAnimating()) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (!allowed(false) || !KaleidoscopeCookeryPlugin.instance().features().enabled("millstone-spawn-eggs")) {
            return InteractionResult.PASS;
        }
        EntityType type = spawnEggType(mat);
        if (type == null) {
            return InteractionResult.PASS;
        }
        MillstoneAnimals.Profile profile = MillstoneAnimals.instance().profileForType(type);
        if (profile == null || !profile.allowed()) {
            return InteractionResult.PASS;
        }
        World world = this.controller.getBukkitWorld();
        Location spawnLoc = new Location(world, 0, 0, 0);
        MillstonePushPhysics.moveToOrbit(this.controller.position(), spawnLoc, (float) profile.orbitRadius(), this.controller.currentAngle);
        if (!Bukkit.isOwnedByCurrentRegion(world, spawnLoc.getBlockX() >> 4, spawnLoc.getBlockZ() >> 4)
                || !world.isChunkLoaded(spawnLoc.getBlockX() >> 4, spawnLoc.getBlockZ() >> 4)) {
            return InteractionResult.PASS;
        }
        if (!(world.spawnEntity(spawnLoc, type) instanceof LivingEntity animal)) {
            return InteractionResult.PASS;
        }
        if (!spinWithAnimal(animal, null, false)) {
            animal.remove();
            return InteractionResult.PASS;
        }
        player.sendActionBar(Localization.component(MessageKeys.MILLSTONE_STOP_ANIMAL_HINT));
        InventoryUtils.shrinkHeld(player, eggItem, 1);
        player.swingHand(InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private void tryFeedAnimalBatch() {
        if (this.pullingAnimal == null || !Bukkit.isOwnedByCurrentRegion(this.pullingAnimal)
                || this.pullingAnimal.getTicksLived() % SOURCE_FEED_INTERVAL != 0
                || !this.controller.grindIsEmpty() || !this.controller.outputs.isEmpty() || this.controller.completingBatch) {
            return;
        }
        if (tryFeedFromChest()) {
            return;
        }
        BoundingBox bounds = this.feedBounds;
        if (bounds == null) {
            WorldPosition p = this.controller.position();
            double x = Math.floor(p.x) + 0.5;
            double y = Math.floor(p.y);
            double z = Math.floor(p.z) + 0.5;
            bounds = new BoundingBox(x - .8125, y + 1, z - .8125, x + .8125, y + 1.5, z + .8125);
            this.feedBounds = bounds;
        }
        if (!ownsLoadedBounds(bounds)) {
            return;
        }
        for (Entity entity : this.controller.getBukkitWorld().getNearbyEntities(bounds)) {
            if (!(entity instanceof org.bukkit.entity.Item drop) || !Bukkit.isOwnedByCurrentRegion(drop) || !drop.isValid()) {
                continue;
            }
            ItemStack stack = drop.getItemStack();
            int taken = Math.min(MillstoneController.GRIND_SLOTS, stack.getAmount());
            if (!this.controller.tryAddBatch(BukkitItemManager.instance().wrap(stack), taken)) {
                continue;
            }
            if (taken == stack.getAmount()) {
                drop.remove();
            } else {
                drop.setItemStack(stack.asQuantity(stack.getAmount() - taken));
            }
            return;
        }
    }

    private boolean tryFeedFromChest() {
        if (!(this.pullingAnimal instanceof ChestedHorse horse) || !horse.isCarryingChest()) {
            return false;
        }
        Inventory inv = horse.getInventory();
        for (int s = 2; s < inv.getSize(); s++) {
            ItemStack stack = inv.getItem(s);
            if (stack == null || stack.getType().isAir()) {
                continue;
            }
            int taken = Math.min(MillstoneController.GRIND_SLOTS, stack.getAmount());
            if (this.controller.tryAddBatch(BukkitItemManager.instance().wrap(stack), taken)) {
                inv.setItem(s, stack.getAmount() == taken ? null : stack.asQuantity(stack.getAmount() - taken));
                return true;
            }
        }
        return false;
    }

    private boolean ownsLoadedBounds(BoundingBox b) {
        World world = this.controller.getBukkitWorld();
        // Native queries visit neighbouring sections for entities overlapping the box.
        double margin = SafeScheduler.isFolia() ? 2.0 : 0.0;
        int x0 = ((int) Math.floor(b.getMinX() - margin)) >> 4;
        int x1 = ((int) Math.floor(b.getMaxX() + margin)) >> 4;
        int z0 = ((int) Math.floor(b.getMinZ() - margin)) >> 4;
        int z1 = ((int) Math.floor(b.getMaxZ() + margin)) >> 4;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!Bukkit.isOwnedByCurrentRegion(world, x, z) || !world.isChunkLoaded(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    private void acquireSourceContact() {
        World world = this.controller.getBukkitWorld();
        int interval = (this.controller.hasProcessableGrind() || !this.controller.outputs.isEmpty()) ? 5 : 20;
        if (world.getGameTime() % interval != 4 || this.controller.furniture().trackedBy().isEmpty()) {
            return;
        }
        WorldPosition p = this.controller.position();
        BoundingBox footprint = this.contactFootprint;
        if (footprint == null) {
            double x = Math.floor(p.x);
            double y = Math.floor(p.y);
            double z = Math.floor(p.z);
            footprint = new BoundingBox(x - 1, y, z - 1, x + 2, y + 1, z + 2);
            this.contactFootprint = footprint;
        }
        if (!ownsLoadedBounds(footprint)) {
            return;
        }
        for (Entity entity : world.getNearbyEntities(footprint)) {
            if (!(entity instanceof LivingEntity animal) || !Bukkit.isOwnedByCurrentRegion(animal)) {
                continue;
            }
            MillstoneAnimals.Profile profile = MillstoneAnimals.instance().sourceContactProfile(animal);
            if (profile == null) {
                continue;
            }
            if (animal.isLeashed() && animal.getLeashHolder() instanceof org.bukkit.entity.Player owner
                    && (!Bukkit.isOwnedByCurrentRegion(owner) || !InteractGuard.canInteract(owner, new Location(world, p.x, p.y, p.z)))) {
                continue;
            }
            if (bindAnimal(animal, false, true, true, profile)) {
                return;
            }
        }
    }

    private boolean consumeAnimalMovement() {
        if (!this.animalMovement.complete) {
            return false;
        }
        AnimalMovement completed = this.animalMovement;
        this.animalMovement = null;
        if (!completed.successful) {
            this.controller.stopSpinning();
            return false;
        }
        this.controller.commitAnimalStep(completed.targetAngle, completed.degrees);
        return true;
    }

    private void tickAnimalDriven() {
        if (this.pullingAnimal == null || !Bukkit.isOwnedByCurrentRegion(this.pullingAnimal)) {
            return;
        }
        float anglePerTick = MillstoneAnimals.anglePerTick(this.currentSeconds);
        moveAnimalDirect(anglePerTick);
    }

    private void moveAnimalDirect(float degrees) {
        LivingEntity animal = this.pullingAnimal;
        if (animal == null || !Bukkit.isOwnedByCurrentRegion(animal)) {
            return;
        }
        if (!animal.isValid() || animal.isDead()) {
            this.controller.stopSpinning();
            return;
        }
        World world = this.controller.getBukkitWorld();
        if (animal.getWorld() != world) {
            this.controller.stopSpinning();
            return;
        }
        Object raw = this.pullingAnimalRaw;
        if (raw == null || SafeScheduler.isFolia()) {
            raw = CraftEntityProxy.INSTANCE.getEntity(animal);
            this.pullingAnimalRaw = raw;
        }
        double curX = EntityProxy.INSTANCE.getX(raw);
        double curY = EntityProxy.INSTANCE.getY(raw);
        double curZ = EntityProxy.INSTANCE.getZ(raw);
        WorldPosition pos = this.controller.position();
        double cx = curX - pos.x;
        double cy = curY - pos.y;
        double cz = curZ - pos.z;
        if (this.sourceOrbit
                ? (cx * cx + cy * cy + cz * cz >= 25.0 || animal.getFallDistance() > 0.5f)
                : Math.abs(cy) > 1.0) {
            this.controller.stopSpinning();
            return;
        }

        float nextAngle = this.controller.orbitAngle + degrees;
        double armYaw = MillstonePushPhysics.animalYaw(pos, nextAngle);
        double targetX = pos.x + this.currentRadius * Math.sin(armYaw);
        double targetZ = pos.z + this.currentRadius * Math.cos(armYaw);

        int targetBx = (int) Math.floor(targetX);
        int targetBz = (int) Math.floor(targetZ);
        int targetChunkX = targetBx >> 4;
        int targetChunkZ = targetBz >> 4;
        if (!Bukkit.isOwnedByCurrentRegion(world, targetChunkX, targetChunkZ)
                || !world.isChunkLoaded(targetChunkX, targetChunkZ)) {
            return;
        }

        int checkBx = this.sourceOrbit ? (int) Math.floor(curX) : targetBx;
        int checkBy = this.sourceOrbit ? (int) Math.floor(EntityProxy.INSTANCE.getEyeY(raw)) : (int) Math.floor(curY);
        int checkBz = this.sourceOrbit ? (int) Math.floor(curZ) : targetBz;
        if (checkBx != this.lastCheckedBlockX
                || checkBy != this.lastCheckedBlockY
                || checkBz != this.lastCheckedBlockZ
                || --this.standCheckCooldown <= 0) {
            this.lastCheckedBlockX = checkBx;
            this.lastCheckedBlockY = checkBy;
            this.lastCheckedBlockZ = checkBz;
            this.standCheckCooldown = 10;
            if (this.sourceOrbit
                    ? (checkBy >= world.getMinHeight() && checkBy < world.getMaxHeight()
                            && world.getBlockAt(checkBx, checkBy, checkBz).getType().isOccluding())
                    : !canStandAt(targetX, curY, targetZ)) {
                this.controller.stopSpinning();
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
        double nextY = this.sourceOrbit ? pos.y : curY;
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
        this.controller.commitAnimalStep(nextAngle, degrees);
    }

    private boolean canStandAt(double x, double y, double z) {
        World world = this.controller.getBukkitWorld();
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        if (by <= world.getMinHeight() || by + 1 >= world.getMaxHeight()
                || !Bukkit.isOwnedByCurrentRegion(world, bx >> 4, bz >> 4)
                || !world.isChunkLoaded(bx >> 4, bz >> 4)) {
            return false;
        }
        if (!world.getBlockAt(bx, by, bz).isPassable() || !world.getBlockAt(bx, by + 1, bz).isPassable()) {
            return false;
        }
        Block ground = world.getBlockAt(bx, by - 1, bz);
        return !ground.isPassable() && ground.getType().isSolid();
    }

    private boolean bindAnimal(LivingEntity animal, boolean escrowLead, boolean doInitialTeleport, boolean source,
                               MillstoneAnimals.Profile profile) {
        World world = this.controller.getBukkitWorld();
        if (!allowed(source) || this.controller.animating || !this.controller.ownsFurniture() || !Bukkit.isOwnedByCurrentRegion(animal)
                || animal.getWorld() != world || !animal.isValid() || animal.isDead()
                || (profile != null && !profile.allowed())) {
            return false;
        }
        float radius = source ? SOURCE_ORBIT_RADIUS
                : (float) (profile != null ? profile.orbitRadius() : MillstoneAnimals.DEFAULT_ORBIT_RADIUS);
        Location initialLocation = null;
        if (doInitialTeleport) {
            initialLocation = animal.getLocation();
            MillstonePushPhysics.moveToOrbit(this.controller.position(), initialLocation, radius, this.controller.currentAngle);
            int cx = initialLocation.getBlockX() >> 4;
            int cz = initialLocation.getBlockZ() >> 4;
            if (!Bukkit.isOwnedByCurrentRegion(world, cx, cz) || !world.isChunkLoaded(cx, cz)) {
                return false;
            }
        }
        UUID id = animal.getUniqueId();
        if (MillstoneController.ACTIVE_ANIMAL_PULLERS.putIfAbsent(id, this.controller) != null) {
            return false;
        }
        this.currentSeconds = (float) (profile != null ? profile.secondsPerRevolution() : MillstoneAnimals.PLAYER_SECONDS);
        this.currentRadius = radius;
        this.sourceOrbit = source;
        if (source) {
            this.sourceWorkPeriod = Math.max(1, Math.round(this.currentSeconds * 20));
        }
        this.controller.animating = true;
        this.controller.rawTick = 0;
        this.controller.lastPusher = null;
        this.pullingAnimal = animal;
        this.pullingAnimalRaw = CraftEntityProxy.INSTANCE.getEntity(animal);
        this.lastCheckedBlockX = Integer.MIN_VALUE;
        this.standCheckCooldown = 0;
        this.pullingAnimalId = id;
        this.leadEscrowed = escrowLead;
        this.controller.orbitAngle = this.controller.currentAngle;

        this.animalWasAI = animal.hasAI();
        this.animalHadGravity = animal.hasGravity();
        animal.setAI(false);
        animal.setGravity(false);
        // An async teleport may hand off the entity before this method returns.
        UUID ownerId = animal instanceof org.bukkit.entity.Tameable tameable ? tameable.getOwnerUniqueId() : null;

        if (doInitialTeleport) {
            AnimalMovement initial = new AnimalMovement(this.controller.orbitAngle, 0);
            if (SafeScheduler.isFolia()) {
                this.animalMovement = initial;
                animal.teleportAsync(initialLocation).whenComplete((success, error) ->
                        initial.finish(error == null && Boolean.TRUE.equals(success)));
            } else if (!animal.teleport(initialLocation)) {
                this.leadEscrowed = false;
                this.controller.stopSpinning();
                return false;
            }
        }

        this.controller.playMillstoneSound(1.0f, 0.8f);
        this.controller.markUnsaved();
        if (ownerId != null) {
            org.bukkit.entity.Player animalOwner = Bukkit.getPlayer(ownerId);
            KaleidoscopeAdvancements.recordEvent(animalOwner, "drive_the_millstone");
        }
        return true;
    }

    private void restoreAnimal() {
        if (!this.controller.loaded || this.pendingAnimalUUID == null) {
            return;
        }
        Entity entity = Bukkit.getEntity(this.pendingAnimalUUID);
        if (!(entity instanceof LivingEntity living)) {
            abortRestore();
            return;
        }
        if (!allowed(this.sourceOrbit)) {
            // A saved puller may still have AI and gravity suppressed after a server shutdown.
            restoreReleasedAnimal(living, this.savedAnimalWasAI, this.savedAnimalHadGravity);
            abortRestore();
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(living)) {
            return;
        }
        this.pendingAnimalUUID = null;
        attachRestoredAnimal(living);
    }

    private void attachRestoredAnimal(LivingEntity living) {
        this.animalWasAI = this.savedAnimalWasAI;
        this.animalHadGravity = this.savedAnimalHadGravity;
        MillstoneAnimals registry = MillstoneAnimals.instance();
        MillstoneAnimals.Profile profile = this.sourceOrbit ? registry.sourceContactProfile(living) : registry.resolve(living);
        WorldPosition p = this.controller.position();
        Location location = living.getLocation();
        double dx = location.getX() - p.x;
        double dy = location.getY() - p.y;
        double dz = location.getZ() - p.z;
        World world = this.controller.getBukkitWorld();
        if (!living.isValid() || living.isDead() || living.getWorld() != world
                || (this.sourceOrbit && (profile == null || dx * dx + dy * dy + dz * dz >= 25.0))
                || MillstoneController.ACTIVE_ANIMAL_PULLERS.putIfAbsent(living.getUniqueId(), this.controller) != null) {
            abortRestore();
            return;
        }
        this.pullingAnimal = living;
        this.pullingAnimalId = living.getUniqueId();
        if (profile != null) {
            this.currentSeconds = (float) profile.secondsPerRevolution();
            this.currentRadius = this.sourceOrbit ? SOURCE_ORBIT_RADIUS : (float) profile.orbitRadius();
            if (this.sourceOrbit) {
                this.sourceWorkPeriod = Math.max(1, Math.round(this.currentSeconds * 20));
            }
        }
        living.setAI(false);
        living.setGravity(false);

        this.controller.currentAngle = this.controller.orbitAngle % 360f;
        this.controller.element.updateRotation(this.controller.currentAngle, 0);

        Location loc = living.getLocation();
        MillstonePushPhysics.moveToOrbit(p, loc, this.currentRadius, this.controller.orbitAngle);
        if (!Bukkit.isOwnedByCurrentRegion(world, loc.getBlockX() >> 4, loc.getBlockZ() >> 4)
                || !world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            this.controller.stopSpinning();
            return;
        }
        if (SafeScheduler.isFolia()) {
            AnimalMovement initial = new AnimalMovement(this.controller.orbitAngle, 0);
            this.animalMovement = initial;
            living.teleportAsync(loc).whenComplete((success, error) ->
                    initial.finish(error == null && Boolean.TRUE.equals(success)));
        } else if (!living.teleport(loc)) {
            this.controller.stopSpinning();
        }
    }

    private void abortRestore() {
        this.pendingAnimalUUID = null;
        this.animalMovement = null;
        this.controller.animating = false;
        this.sourceOrbit = false;
        returnEscrowedLead(null);
        this.controller.markUnsaved();
        this.controller.element.updateFinalRotation(this.controller.currentAngle);
    }

    private void returnEscrowedLead(Player recipient) {
        if (!this.leadEscrowed) {
            return;
        }
        this.leadEscrowed = false;
        if (recipient == null) {
            this.controller.ejectLead();
        } else if (recipient.platformPlayer() instanceof org.bukkit.entity.Player player) {
            SafeScheduler.runEntityOrNow(KaleidoscopeCookeryPlugin.instance(), player,
                    () -> InventoryUtils.give(recipient, InventoryUtils.createOrEmpty(ItemKeys.LEAD)));
        } else {
            InventoryUtils.give(recipient, InventoryUtils.createOrEmpty(ItemKeys.LEAD));
        }
    }

    private LivingEntity findLeashedAnimal(org.bukkit.entity.Player bukkitPlayer) {
        WorldPosition pos = this.controller.position();
        Location furnitureLoc = new Location(this.controller.getBukkitWorld(), pos.x, pos.y, pos.z);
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

    private static boolean isPullCandidate(LivingEntity living) {
        return MillstoneAnimals.instance().canPull(living)
                && !MillstoneController.ACTIVE_ANIMAL_PULLERS.containsKey(living.getUniqueId());
    }

    private static boolean unleashWithoutDrop(LivingEntity target, org.bukkit.entity.Player expectedHolder) {
        if (!target.isValid() || !Bukkit.isOwnedByCurrentRegion(target)
                || !target.isLeashed() || !expectedHolder.equals(target.getLeashHolder())) {
            return false;
        }
        Location unleashLoc = target.getLocation();
        if (trySilentNmsUnleash(target) && !target.isLeashed()) {
            return true;
        }
        if (!target.isLeashed()) {
            return false;
        }
        Set<UUID> existingLeads = snapshotNearbyLeads(unleashLoc);
        target.setLeashHolder(null);
        return removeFreshLeadDrop(unleashLoc, existingLeads);
    }

    private static boolean trySilentNmsUnleash(LivingEntity target) {
        Object nms = CraftEntityProxy.INSTANCE.getEntity(target);
        if (nms == null) {
            return false;
        }
        if (!leashMethodsResolved) {
            resolveLeashMethods(nms.getClass());
        }
        Method dropLeash = cachedDropLeash;
        if (dropLeash != null && dropLeash.getDeclaringClass().isInstance(nms)) {
            try {
                dropLeash.invoke(nms, true, false);
                return true;
            } catch (ReflectiveOperationException ignored) {
            }
        }
        Method removeLeash = cachedRemoveLeash;
        if (removeLeash != null && removeLeash.getDeclaringClass().isInstance(nms)) {
            try {
                removeLeash.invoke(nms);
                return true;
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return false;
    }

    private static void resolveLeashMethods(Class<?> entityClass) {
        Method twoArg = null;
        Method zeroArg = null;
        try {
            twoArg = entityClass.getMethod("dropLeash", boolean.class, boolean.class);
        } catch (NoSuchMethodException ignored) {
        }
        try {
            zeroArg = entityClass.getMethod("removeLeash");
        } catch (NoSuchMethodException ignored) {
        }
        cachedDropLeash = twoArg;
        cachedRemoveLeash = zeroArg;
        leashMethodsResolved = true;
    }

    private static Set<UUID> snapshotNearbyLeads(Location loc) {
        Set<UUID> existing = new HashSet<>();
        if (!Bukkit.isOwnedByCurrentRegion(loc, LEAD_DROP_SEARCH_CHUNK_RADIUS)) {
            return existing;
        }
        for (Entity e : loc.getWorld().getNearbyEntities(
                loc, LEAD_DROP_SEARCH_RADIUS, LEAD_DROP_SEARCH_RADIUS, LEAD_DROP_SEARCH_RADIUS)) {
            if (e instanceof org.bukkit.entity.Item dropped && dropped.getItemStack().getType() == Material.LEAD) {
                existing.add(dropped.getUniqueId());
            }
        }
        return existing;
    }

    private static boolean removeFreshLeadDrop(Location dropLoc, Set<UUID> existingLeads) {
        if (!Bukkit.isOwnedByCurrentRegion(dropLoc, LEAD_DROP_SEARCH_CHUNK_RADIUS)) {
            return false;
        }
        for (Entity e : dropLoc.getWorld().getNearbyEntities(
                dropLoc, LEAD_DROP_SEARCH_RADIUS, LEAD_DROP_SEARCH_RADIUS, LEAD_DROP_SEARCH_RADIUS)) {
            if (!(e instanceof org.bukkit.entity.Item dropped) || !Bukkit.isOwnedByCurrentRegion(dropped)
                    || dropped.getTicksLived() > FRESH_DROP_MAX_TICKS
                    || existingLeads.contains(dropped.getUniqueId())) {
                continue;
            }
            ItemStack stack = dropped.getItemStack();
            if (stack.getType() == Material.LEAD && stack.getAmount() == 1) {
                dropped.remove();
                return true;
            }
        }
        return false;
    }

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

    private static void restoreReleasedAnimal(LivingEntity animal, boolean previousAI, boolean previousGravity) {
        SafeScheduler.runEntityOrNow(KaleidoscopeCookeryPlugin.instance(), animal, () -> {
            if (!animal.isValid() || MillstoneController.ACTIVE_ANIMAL_PULLERS.containsKey(animal.getUniqueId())) {
                return;
            }
            animal.setAI(previousAI);
            animal.setGravity(previousGravity);
            animal.setVelocity(new Vector(0, 0, 0));
        });
    }
}
