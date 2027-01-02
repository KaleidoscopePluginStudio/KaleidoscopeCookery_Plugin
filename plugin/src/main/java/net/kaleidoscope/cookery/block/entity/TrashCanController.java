package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.lib.compat.PacketTransport;
import net.kaleidoscope.cookery.block.behavior.TrashCanBehavior;
import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.block.entity.render.Particles;
import net.kaleidoscope.cookery.block.entity.render.TrackedPlayers;
import net.kaleidoscope.lib.effect.TrackedLivingEffect;
import net.kaleidoscope.lib.scheduler.SafeScheduler;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.entity.furniture.Furniture;
import net.momirealms.craftengine.core.entity.furniture.behavior.FurnitureController;
import net.momirealms.craftengine.core.entity.furniture.element.FurnitureElement;
import net.momirealms.craftengine.core.entity.furniture.hitbox.FurnitureHitBox;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.Config;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.context.InteractEntityContext;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.ListTag;
import net.momirealms.craftengine.libraries.nbt.Tag;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

public class TrashCanController extends FurnitureController {
    private static final int SLOTS = 3;
    private static final String SOUND = "kaleidoscopecookery:trashcan";
    private static final String DATA_KEY = "kaleidoscopecookery:trashcan";
    private static final String K_DATA_VERSION = "data_version";
    private static final String K_ITEMS = "items";
    private static final String K_SLOT = "slot";
    private static final String K_ITEM = "item";

    private static final NamespacedKey RESTORE_GAMEMODE_KEY =
            new NamespacedKey(KaleidoscopeCookeryPlugin.instance(), "trashcan_restore_gamemode");

    private static final Map<BlockKey, Set<TrashCanController>> BY_BLOCK = new ConcurrentHashMap<>();
    private static volatile TrackedLivingEffect seatTracker;

    public static void startSeatTracking(org.bukkit.plugin.java.JavaPlugin plugin) {
        stopSeatTracking();
        TrackedLivingEffect tracker = new TrackedLivingEffect(plugin, "trash_can_seat/v1");
        tracker.start();
        seatTracker = tracker;
    }

    public static void stopSeatTracking() {
        TrackedLivingEffect tracker = seatTracker;
        seatTracker = null;
        if (tracker != null) {
            tracker.close();
        }
    }

    public static void departed(org.bukkit.entity.Player player) {
        TrackedLivingEffect tracker = seatTracker;
        if (tracker != null && player != null) {
            tracker.departed(player);
        }
    }

    public static TrashCanController at(World world, int x, int y, int z) {
        if (world == null) {
            return null;
        }
        Set<TrashCanController> set = BY_BLOCK.get(new BlockKey(world.getUID(), x, y, z));
        if (set == null || set.isEmpty()) {
            return null;
        }
        for (TrashCanController c : set) {
            return c;
        }
        return null;
    }

    public static boolean hasAny() {
        return !BY_BLOCK.isEmpty();
    }

    private record BlockKey(UUID world, int x, int y, int z) {}
    private static final Map<UUID, TrashCanController> BY_OCCUPANT = new ConcurrentHashMap<>();

    private static final double CAMERA_EYE_Y = 0.9;
    private static final float VIEW_PITCH = 0f;

    // 重发间隔 客户端预测性挪走假头盔后最多这么久遮罩就回来
    private static final int HELMET_RESEND_INTERVAL = 10;

    private static final float[][] BODY_ENTER = {
            {0f, 0f},
            {2f, 5f},
            {4f, -5f},
            {6f, 5f},
            {8f, 0f},
    };

    private static final float[][] LID_ENTER = {
            {0f,  0f,   0f},
            {2f,  10f,  5f},
            {5f,  -5f,  0f},
            {7f,  2.5f, 0f},
            {10f, 0f,   0f},
    };

    private static final float LID_IDLE_ROT = -10f;
    private static final float LID_IDLE_Y = 0.5f;
    private static final float EYE_PEEK_Y = 4f;
    private static final int IDLE_PERIOD = 61;

    private static final float[][] EYE_BOB = {
            {0f, 0f, 0f},
            {2f, 0f, -2f},
            {6f, 0f, 0f},
    };

    private static final float[][] EYE_SWAY = {
            {0f,  0f,  0f},
            {8f,  -1f, 0f},
            {28f, 1f,  0f},
            {40f, 0f,  0f},
    };

    private static final float[][] OPEN_FRAMES = {
            {0f,  0f,     0f},
            {2f,  -12.5f, 2f},
            {4f,  -12.5f, 0f},
            {7f,  7.5f,   0f},
            {8f,  -7.5f,  0f},
            {10f, 2.5f,   0f},
            {11f, -2.5f,  0f},
            {12f, 0f,     0f},
    };

    private static final float[][] WITHDRAW_FRAMES = {
            {0f,  0f,    0f},
            {2f,  -7.5f, 1f},
            {5f,  5f,    0f},
            {8f,  -2.5f, 0f},
            {10f, 0f,    0f},
    };

    private final TrashCanElement element;
    private final Item[] storage = new Item[SLOTS];
    private final int animChunkRadius;
    private final int srcChunkX;
    private final int srcChunkZ;
    private boolean animating;
    private boolean removed;
    // Identity fences delayed callbacks, even if the same player immediately re-enters.
    private record Seat(org.bukkit.entity.Player player, GameMode mode, Entity camera, Location exit) { }
    private volatile Seat seat;
    private final TrashCanBehavior behavior;
    // 占用期的假头盔恒定 进桶时算一次 别每 10 tick 重建一个物品
    private ItemStack helmetCache;

    public TrashCanController(Furniture furniture, TrashCanBehavior behavior) {
        super(furniture);
        Arrays.fill(this.storage, Item.empty());
        WorldPosition pos = furniture.position();
        this.behavior = behavior;
        this.animChunkRadius = behavior.animChunkRadius;
        this.srcChunkX = ((int) Math.floor(pos.x)) >> 4;
        this.srcChunkZ = ((int) Math.floor(pos.z)) >> 4;
        this.element = new TrashCanElement(this, pos);
    }

    public Item[] storage() {
        return storage;
    }

    public boolean isAnimating() {
        return animating;
    }

    public boolean isOccupied() {
        return seat != null;
    }

    public boolean isCamera(Entity entity) {
        Seat current = seat;
        return current != null && current.camera == entity;
    }

    public float facingDegrees() {
        return furniture().position().yRot();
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
        if (seat != null || animating) {
            return InteractionResult.PASS;
        }

        Item itemInHand = player.getItemInHand(InteractionHand.MAIN_HAND);
        // The source shares one main-hand route: ordinary empty passes, secondary empty withdraws,
        // and non-empty deposits. There is no bulk-clear action on either empty gesture.
        TrashCanUse action = TrashCanUse.select(itemInHand.isEmpty(), player.isSecondaryUseActive());
        if (action == TrashCanUse.PASS) {
            return InteractionResult.PASS;
        }
        if (action == TrashCanUse.WITHDRAW) {
            withdrawItem(player, InteractionHand.MAIN_HAND);
        } else {
            putItem(itemInHand, player);
        }
        player.swingHand(InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    // 满了挤掉最旧的 新物品放末位
    public void putItem(Item held, Player player) {
        int before = held.count();
        Item remaining = held.copy();
        for (int i = 0; i < SLOTS && !remaining.isEmpty(); i++) {
            if (!storage[i].isEmpty() && InventoryUtils.isSimilar(storage[i], remaining)) {
                int room = storage[i].maxStackSize() - storage[i].count();
                if (room > 0) {
                    int move = Math.min(room, remaining.count());
                    storage[i] = storage[i].copyWithCount(storage[i].count() + move);
                    remaining = remaining.copyWithCount(remaining.count() - move);
                }
            }
        }
        for (int i = 0; i < SLOTS && !remaining.isEmpty(); i++) {
            if (storage[i].isEmpty()) {
                int move = Math.min(remaining.maxStackSize(), remaining.count());
                storage[i] = remaining.copyWithCount(move);
                remaining = remaining.copyWithCount(remaining.count() - move);
            }
        }
        int stored;
        if (remaining.count() == before) {
            storage[0] = storage[1];
            storage[1] = storage[2];
            int move = Math.min(held.maxStackSize(), held.count());
            storage[2] = held.copyWithCount(move);
            stored = move;
        } else {
            stored = before - remaining.count();
        }

        InventoryUtils.shrinkHeld(player, held, stored);
        element.refreshItemsAndBroadcast();
        playEffects(1.0f);
        playAnimation(OPEN_FRAMES);
        furniture().setUnsaved();
    }

    public boolean withdrawItem(Player player, InteractionHand hand) {
        for (int i = SLOTS - 1; i >= 0; i--) {
            if (!storage[i].isEmpty()) {
                Item taken = storage[i].copy();
                storage[i] = Item.empty();
                element.refreshItemsAndBroadcast();
                playEffects(0.8f);
                playAnimation(WITHDRAW_FRAMES);
                furniture().setUnsaved();
                InventoryUtils.giveOrHold(player, hand, taken);
                return true;
            }
        }
        return false;
    }

    private void playAnimation(float[][] frames) {
        animating = true;
        List<Player> recipients = rangePlayers();
        Location loc = topCenter();
        World expectedWorld = loc.getWorld();
        for (int i = 1; i < frames.length; i++) {
            int delay = (int) frames[i - 1][0];
            int duration = Math.max(1, (int) (frames[i][0] - frames[i - 1][0]));
            float rot = frames[i][1];
            float posY = frames[i][2];
            Runnable send = () -> {
                if (this.removed || !furniture().isValid()) {
                    return;
                }
                Object meta = element.openFrameMeta(rot, posY, duration);
                sendToReadyRecipients(recipients, expectedWorld, meta);
            };
            if (delay <= 0) {
                send.run();
            } else {
                SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(), loc, send, delay);
            }
        }
        int totalTicks = (int) frames[frames.length - 1][0];
        SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(), loc, () -> animating = false, totalTicks);
    }

    private void sendToReadyRecipients(List<Player> recipients, World expectedWorld, Object packet) {
        if (this.removed || !furniture().isValid()) {
            return;
        }
        for (Player p : recipients) {
            if (p.platformPlayer() instanceof org.bukkit.entity.Player bp
                    && bp.isOnline() && bp.isValid() && bp.getWorld() == expectedWorld) {
                PacketTransport.send(p, packet);
            }
        }
    }

    private void playEffects(float pitch) {
        Location loc = topCenter();
        Particles.emit(loc.getWorld(), Particle.SMOKE, loc.getX(), loc.getY(), loc.getZ(), 3, 0.2, 0.05, 0.2, 0.01, null);
        loc.getWorld().playSound(loc, SOUND, SoundCategory.BLOCKS, 1.0f, pitch);
    }

    private Location topCenter() {
        WorldPosition p = furniture().position();
        return new Location((World) p.world().platformWorld(), p.x, p.y + 1.1, p.z);
    }

    // 进入桶内 旁观相机锁视角 戴南瓜遮罩 隐藏掉落物
    public void enter(org.bukkit.entity.Player player) {
        if (seat != null || animating || this.removed || !Bukkit.isOwnedByCurrentRegion(player)
                || !Bukkit.isOwnedByCurrentRegion(topCenter()) || !isRegisteredAtBlock()
                || player.getPersistentDataContainer().has(RESTORE_GAMEMODE_KEY) || !canHide(player)) {
            return;
        }
        // 掉入也要校验 别让没有交互权限的玩家靠跳进去占用别人领地里的桶
        if (!InteractGuard.canInteract(BukkitAdaptor.adapt(player), furniture().position())) {
            return;
        }
        WorldPosition p = furniture().position();
        World world = (World) p.world().platformWorld();
        int bx = (int) Math.floor(p.x);
        int by = (int) Math.floor(p.y);
        int bz = (int) Math.floor(p.z);
        Location camLoc = new Location(world,
                bx + 0.5, by + CAMERA_EYE_Y, bz + 0.5, facingDegrees(), VIEW_PITCH);

        ItemDisplay display = world.spawn(camLoc, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setGravity(false);
        });
        if (!Bukkit.isOwnedByCurrentRegion(display) || !display.isValid() || !Bukkit.isOwnedByCurrentRegion(player)
                || !player.isOnline() || player.getWorld() != world || seat != null || !isRegisteredAtBlock()
                || !KaleidoscopeCookeryPlugin.instance().features().enabled("furniture-seating")
                || BY_OCCUPANT.putIfAbsent(player.getUniqueId(), this) != null) {
            SafeScheduler.runEntity(KaleidoscopeCookeryPlugin.instance(), display, display::remove);
            return;
        }
        Seat gen = new Seat(player, player.getGameMode(), display, new Location(world, bx + 0.5, by + 1.0, bz + 0.5));
        this.seat = gen;
        markRestoreState(player, gen.mode);
        TrackedLivingEffect tracker = seatTracker;
        if (tracker != null) tracker.update(player, true);

        player.setGameMode(GameMode.SPECTATOR);
        if (seat != gen) return;
        if (!Bukkit.isOwnedByCurrentRegion(player) || player.getGameMode() != GameMode.SPECTATOR) {
            exit();
            return;
        }
        // 旁观下客户端点背包不发包给服务端 服务端不知道也就不发纠正包
        // 这种纯客户端的错位只能靠定时重发盖回去
        TrashCanPacketInterceptor.addHelmetRewriter(player, helmetStack());
        scheduleHelmetResend(gen, player);
        Entity cam = gen.camera;
        TrashCanPacketInterceptor.addTeleportBlocker(player);
        SafeScheduler.runEntityDelayed(KaleidoscopeCookeryPlugin.instance(), player, () -> {
            if (seat == gen && player.isOnline() && player.getGameMode() == GameMode.SPECTATOR
                    && Bukkit.isOwnedByCurrentRegion(cam) && cam.isValid() && player.getWorld() == cam.getWorld()) {
                player.setSpectatorTarget(cam);
            } else if (seat == gen) {
                exit();
            }
        }, null, 1L);

        element.setItemsHidden(true);
        clearNearbyHostility(player);
        playEnterAnimation();
        // 进入摆动结束后转入占用待机 盖子微抬 眼睛冒出 并开始微动循环
        int enterEnd = (int) LID_ENTER[LID_ENTER.length - 1][0] + 1;
        SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(), topCenter(), () -> beginOccupiedIdle(gen), enterEnd);
    }

    // 进桶头盔
    private ItemStack helmetStack() {
        if (this.helmetCache == null) {
            Item item = InventoryUtils.createOrEmpty(this.behavior.helmetItem);
            this.helmetCache = ItemUtils.isEmpty(item)
                    ? new ItemStack(Material.CARVED_PUMPKIN)
                    : ItemStackUtils.getBukkitStack(item);
        }
        return this.helmetCache;
    }

    // 躲桶是否开放 关掉后落到桶上只是普通落地
    public boolean canHide(org.bukkit.entity.Player player) {
        if (!this.behavior.allowHiding || !KaleidoscopeCookeryPlugin.instance().features().enabled("furniture-seating")) {
            return false;
        }
        String permission = this.behavior.hidePermission;
        return permission.isEmpty() || player.hasPermission(permission);
    }

    // 只发包不写真实装备栏 写真的会被 /hat 带走 且崩溃时跟着背包落盘
    // 南瓜遮罩由客户端读自己背包的头盔槽渲染 必须发容器槽位包 装备包另发一份让旁人可见
    private void scheduleHelmetResend(Seat gen, org.bukkit.entity.Player player) {
        TrashCanPacketInterceptor.sendFakeHelmet(player, helmetStack());
        SafeScheduler.runEntityDelayed(KaleidoscopeCookeryPlugin.instance(), player,
                () -> occupancyTick(gen, player), null, HELMET_RESEND_INTERVAL);
    }

    private void occupancyTick(Seat gen, org.bukkit.entity.Player player) {
        if (seat != gen || !player.isOnline()) {
            return;
        }
        // 相机可能被 /kill 或别的插件清掉 一旦没了玩家就永久留在无锁定的自由旁观 能穿墙透视
        // 占用期只有这一条循环在跑 自检就挂在它身上
        if (!isSpectatingCamera(gen, player)) {
            exit();
            return;
        }
        TrashCanPacketInterceptor.sendFakeHelmet(player, helmetStack());
        SafeScheduler.runEntityDelayed(KaleidoscopeCookeryPlugin.instance(), player,
                () -> occupancyTick(gen, player), null, HELMET_RESEND_INTERVAL);
    }

    private boolean isSpectatingCamera(Seat gen, org.bukkit.entity.Player player) {
        Entity cam = gen.camera;
        return Bukkit.isOwnedByCurrentRegion(cam) && cam.isValid()
                && player.getGameMode() == GameMode.SPECTATOR
                && player.getSpectatorTarget() == cam;
    }

    // 占用待机 盖子定格微抬 眼睛冒出 然后开始微动循环
    private void beginOccupiedIdle(Seat gen) {
        if (seat != gen || this.removed || !furniture().isValid()) {
            return;
        }
        sendToTracked(element.openFrameMeta(LID_IDLE_ROT, LID_IDLE_Y, 5));
        sendToTracked(element.eyeMeta(0f, EYE_PEEK_Y, 5));
        scheduleIdle(gen);
    }

    // 待机微动循环 每 IDLE_PERIOD 随机播眼睛下沉或左右摆 代次变化或占用结束自动停止
    private void scheduleIdle(Seat gen) {
        if (seat != gen || this.removed || !furniture().isValid()) {
            return;
        }
        if (ThreadLocalRandom.current().nextBoolean()) {
            playEyeTrack(EYE_BOB);
        } else {
            playEyeTrack(EYE_SWAY);
        }
        SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(), topCenter(), () -> scheduleIdle(gen), IDLE_PERIOD);
    }

    // 播放一条眼睛轨道 每个关键帧把下一帧目标发给追踪玩家 Y 叠加在冒出基准上
    private void playEyeTrack(float[][] frames) {
        List<Player> recipients = rangePlayers();
        Location loc = topCenter();
        World expectedWorld = loc.getWorld();
        for (int i = 1; i < frames.length; i++) {
            int delay = (int) frames[i - 1][0];
            int duration = Math.max(1, (int) (frames[i][0] - frames[i - 1][0]));
            float x = frames[i][1];
            float y = frames[i][2];
            Runnable send = () -> {
                if (this.removed || !furniture().isValid()) {
                    return;
                }
                Object meta = element.eyeMeta(x, EYE_PEEK_Y + y, duration);
                sendToReadyRecipients(recipients, expectedWorld, meta);
            };
            scheduleFrame(send, delay, loc);
        }
    }

    // 动画视距内的追踪玩家 远处玩家反正不渲染动画 不发动画包
    private List<Player> rangePlayers() {
        return TrackedPlayers.snapshotInRange(furniture().trackedBy(), srcChunkX, srcChunkZ, animChunkRadius);
    }

    // 一次性静态姿态走这里 必须发给全部追踪玩家 走 rangePlayers 会让视距外的桶永久卡在开盖姿态
    // 只有多帧动画的插值帧才用 rangePlayers 过滤
    private void sendToTracked(Object meta) {
        TrackedPlayers.forEach(furniture().trackedBy(), p -> PacketTransport.send(p, meta));
    }

    // 退出垃圾桶 解除相机 还原模式与头盔 传送回桶顶 恢复交互与掉落物显示
    public void exit() {
        exit(false, false);
    }

    // 玩家在桶内下线时必须立即同步还原模式，避免异步传送回调晚于玩家存盘
    public void exitOnQuit() {
        Seat current = seat;
        if (current == null || !detach(current)) {
            return;
        }
        try {
            var player = current.player;
            clearPlayer(player);
            if (!BY_OCCUPANT.containsKey(player.getUniqueId())
                    && player.getPersistentDataContainer().has(RESTORE_GAMEMODE_KEY)) {
                player.setGameMode(current.mode);
                if (player.getGameMode() == current.mode) {
                    clearRestoreState(player);
                }
            }
        } finally {
            clearSeat(current, false);
        }
    }

    // shutdown=true 为关服路径 只还原玩家关键状态与相机 不做传送和渲染回发 避免关闭阶段的多余/不稳定操作
    private void exit(boolean shutdown, boolean defer) {
        Seat current = seat;
        if (current == null) return;
        if (shutdown && SafeScheduler.isFolia() && Bukkit.isStopping()) {
            // Neither scheduler is guaranteed to tick. The display is transient; keep the PDC for login.
            detach(current);
            return;
        }
        var owner = shutdown ? Bukkit.getPluginManager().getPlugin("CraftEngine") : KaleidoscopeCookeryPlugin.instance();
        Runnable finish = () -> {
            if (!detach(current)) return;
            try {
                var player = current.player;
                if (!player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != player) return;
                clearPlayer(player);
                if (shutdown || player.getGameMode() != GameMode.SPECTATOR) {
                    restoreMode(current);
                } else {
                    Location out = current.exit.clone();
                    out.setYaw(player.getYaw());
                    out.setPitch(player.getPitch());
                    Runnable restore = () -> {
                        if (Bukkit.isOwnedByCurrentRegion(player)) restoreMode(current);
                        else SafeScheduler.runEntity(owner, player, () -> restoreMode(current));
                    };
                    SafeScheduler.teleportThen(owner, player, out, restore, restore);
                }
            } finally {
                clearSeat(current, shutdown);
            }
        };
        if (!defer && Bukkit.isOwnedByCurrentRegion(current.player)) finish.run();
        else {
            Runnable retired = () -> {
                if (detach(current)) SafeScheduler.runGlobal(owner, () -> clearSeat(current, shutdown));
            };
            if (!SafeScheduler.runEntity(owner, current.player, finish, retired)) retired.run();
        }
    }

    private synchronized boolean detach(Seat current) {
        if (seat != current) return false;
        BY_OCCUPANT.remove(current.player.getUniqueId(), this);
        seat = null;
        return true;
    }

    private static void clearPlayer(org.bukkit.entity.Player player) {
        TrackedLivingEffect tracker = seatTracker;
        if (tracker != null) tracker.update(player, false);
        TrashCanPacketInterceptor.removeTeleportBlocker(player);
        if (player.getGameMode() == GameMode.SPECTATOR) player.setSpectatorTarget(null);
        TrashCanPacketInterceptor.removeHelmetRewriter(player);
        TrashCanPacketInterceptor.clearFakeHelmet(player);
    }

    private static void restoreMode(Seat current) {
        var player = current.player;
        if (!player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != player || BY_OCCUPANT.containsKey(player.getUniqueId())
                || !player.getPersistentDataContainer().has(RESTORE_GAMEMODE_KEY)) return;
        player.setGameMode(current.mode);
        if (player.getGameMode() == current.mode) clearRestoreState(player);
    }

    private void clearSeat(Seat current, boolean shutdown) {
        var owner = shutdown ? Bukkit.getPluginManager().getPlugin("CraftEngine") : KaleidoscopeCookeryPlugin.instance();
        // Retirement and chunk unloading can run inside entity removal; defer world mutations.
        if (shutdown && !SafeScheduler.isFolia()) current.camera.remove();
        else SafeScheduler.runEntity(owner, current.camera, current.camera::remove);
        if (!shutdown && current.exit.isWorldLoaded()) SafeScheduler.runRegion(owner, current.exit, () -> {
            if (seat != null || !isRegisteredAtBlock()) return;
            sendToTracked(element.openFrameMeta(0f, 0f, 5));
            sendToTracked(element.eyeMeta(0f, 0f, 5));
            element.setItemsHidden(false);
        });
    }

    private static void markRestoreState(org.bukkit.entity.Player player, GameMode gameMode) {
        player.getPersistentDataContainer().set(RESTORE_GAMEMODE_KEY, PersistentDataType.STRING, gameMode.name());
    }

    private static void clearRestoreState(org.bukkit.entity.Player player) {
        player.getPersistentDataContainer().remove(RESTORE_GAMEMODE_KEY);
    }

    // 硬崩溃后重新登录时的兜底 据持久化数据把卡在旁观的玩家还原 正常退出已即时还原并清标记 不会进这里
    // 假头盔不落盘 重连时客户端自然拿到真实装备 无需处理
    public static void restoreIfCrashed(org.bukkit.entity.Player player) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        String gameModeName = pdc.get(RESTORE_GAMEMODE_KEY, PersistentDataType.STRING);
        if (gameModeName == null || BY_OCCUPANT.containsKey(player.getUniqueId())) {
            return;
        }
        if (player.getGameMode() == GameMode.SPECTATOR) player.setSpectatorTarget(null);
        try {
            GameMode mode = GameMode.valueOf(gameModeName);
            player.setGameMode(mode);
            if (player.getGameMode() != mode) return;
        } catch (IllegalArgumentException ignored) {
        }
        clearRestoreState(player);
    }

    // 在桶里死亡后点重生 松开桶的相机/拦截/占用 再据 PDC 还原游戏模式+头盔 让原版重生点与生存模式生效
    public static void handleRespawn(org.bukkit.entity.Player player) {
        TrashCanController c = BY_OCCUPANT.get(player.getUniqueId());
        boolean marked = player.getPersistentDataContainer().has(RESTORE_GAMEMODE_KEY, PersistentDataType.STRING);
        if (c != null) {
            c.detachForRespawn(player);
        }
        if (c == null && !marked) {
            return;
        }
        // 延后一 tick 待重生完成再还原游戏模式 否则可能被重生逻辑盖掉
        // 重生会换位置 必须走实体调度器 按坐标排会落到旧 region
        SafeScheduler.runEntityDelayed(KaleidoscopeCookeryPlugin.instance(), player,
                () -> restoreIfCrashed(player), null, 1L);
    }

    // 只松开占用/相机/拦截 不传送不改模式(交给上面延后的 restoreIfCrashed) 先移除登记再解旁观避免重入
    private void detachForRespawn(org.bukkit.entity.Player player) {
        Seat current = seat;
        if (current == null || current.player != player || !detach(current)) return;
        try {
            clearPlayer(player);
        } finally {
            clearSeat(current, false);
        }
    }

    public static void releaseAll() {
        for (TrashCanController c : new ArrayList<>(BY_OCCUPANT.values())) c.exit(true, false);
        BY_OCCUPANT.clear();
        BY_BLOCK.clear();
    }

    private static final double HOSTILITY_CLEAR_RADIUS = 32;

    private void clearNearbyHostility(org.bukkit.entity.Player player) {
        if (SafeScheduler.isFolia()) {
            return;
        }
        for (Entity e : player.getWorld().getNearbyEntities(
                player.getLocation(), HOSTILITY_CLEAR_RADIUS, HOSTILITY_CLEAR_RADIUS, HOSTILITY_CLEAR_RADIUS)) {
            if (e instanceof Mob mob && mob.getTarget() == player) {
                mob.setTarget(null);
            }
        }
    }

    // 进入动画
    private void playEnterAnimation() {
        animating = true;
        List<Player> recipients = rangePlayers();
        Location loc = topCenter();
        World expectedWorld = loc.getWorld();
        for (int i = 1; i < BODY_ENTER.length; i++) {
            int delay = (int) BODY_ENTER[i - 1][0];
            int duration = Math.max(1, (int) (BODY_ENTER[i][0] - BODY_ENTER[i - 1][0]));
            float rotY = BODY_ENTER[i][1];
            Runnable send = () -> {
                if (this.removed || !furniture().isValid()) {
                    return;
                }
                Object meta = element.bodyEnterFrameMeta(rotY, duration);
                sendToReadyRecipients(recipients, expectedWorld, meta);
            };
            scheduleFrame(send, delay, loc);
        }
        for (int i = 1; i < LID_ENTER.length; i++) {
            int delay = (int) LID_ENTER[i - 1][0];
            int duration = Math.max(1, (int) (LID_ENTER[i][0] - LID_ENTER[i - 1][0]));
            float rotZ = LID_ENTER[i][1];
            float posY = LID_ENTER[i][2];
            Runnable send = () -> {
                if (this.removed || !furniture().isValid()) {
                    return;
                }
                Object meta = element.lidEnterFrameMeta(rotZ, posY, duration);
                sendToReadyRecipients(recipients, expectedWorld, meta);
            };
            scheduleFrame(send, delay, loc);
        }
        int total = (int) LID_ENTER[LID_ENTER.length - 1][0];
        SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(), loc, () -> animating = false, total);
    }

    private void scheduleFrame(Runnable send, int delay, Location loc) {
        if (delay <= 0) {
            send.run();
        } else {
            Seat current = seat;
            SafeScheduler.runRegionDelayed(KaleidoscopeCookeryPlugin.instance(), loc, () -> {
                if (seat == current && current != null && !this.removed && furniture().isValid()) send.run();
            }, delay);
        }
    }

    // 落地进桶 落地事件在移动处理中触发 延后一 tick 再切模式与传送 避免在下落步骤里传送玩家
    // landing 单独传入 移动包路径下玩家实体还停在落地前的位置 不能拿 getLocation
    public static void tryEnterOnLand(org.bukkit.entity.Player player, Location landing) {
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(landing)) return;
        TrashCanController ctrl = findUnder(landing);
        if (ctrl == null || ctrl.isOccupied() || ctrl.isAnimating() || !ctrl.canHide(player)) {
            return;
        }
        SafeScheduler.runEntityDelayed(KaleidoscopeCookeryPlugin.instance(), player, () -> {
            if (player.isOnline() && !player.isDead() && Bukkit.isOwnedByCurrentRegion(landing)
                    && findUnder(player.getLocation()) == ctrl
                    && !ctrl.isOccupied() && !ctrl.isAnimating()) {
                ctrl.enter(player);
            }
        }, null, 1L);
    }

    // 按玩家脚下方块查询唯一垃圾桶 脚下方块或其下一格 检测到多个则返回 null 不进入
    public static TrashCanController findUnder(Location loc) {
        UUID world = loc.getWorld().getUID();
        int bx = loc.getBlockX();
        int by = loc.getBlockY();
        int bz = loc.getBlockZ();
        Set<TrashCanController> here = BY_BLOCK.get(new BlockKey(world, bx, by, bz));
        Set<TrashCanController> below = BY_BLOCK.get(new BlockKey(world, bx, by - 1, bz));
        TrashCanController found = null;
        if (here != null) {
            for (TrashCanController c : here) {
                if (found != null && found != c) {
                    return null;
                }
                found = c;
            }
        }
        if (below != null) {
            for (TrashCanController c : below) {
                if (found != null && found != c) {
                    return null;
                }
                found = c;
            }
        }
        return found;
    }

    public static TrashCanController byOccupant(UUID playerId) {
        return BY_OCCUPANT.get(playerId);
    }

    private BlockKey myBlockKey() {
        WorldPosition p = furniture().position();
        UUID world = ((World) p.world().platformWorld()).getUID();
        return new BlockKey(world, (int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
    }

    @Override
    public void gatherElements(Consumer<FurnitureElement> consumer) {
        consumer.accept(element);
    }

    private void registerAtBlock() {
        BY_BLOCK.compute(myBlockKey(), (k, set) -> {
            Set<TrashCanController> target = set != null ? set : ConcurrentHashMap.newKeySet();
            target.add(this);
            return target;
        });
    }

    private boolean isRegisteredAtBlock() {
        Set<TrashCanController> set = BY_BLOCK.get(myBlockKey());
        return set != null && set.contains(this);
    }

    private void unregisterFromBlock() {
        BY_BLOCK.computeIfPresent(myBlockKey(), (k, set) -> {
            set.remove(this);
            return set.isEmpty() ? null : set;
        });
    }

    @Override
    public void onLoad() {
        registerAtBlock();
        if (seat == null) element.setItemsHidden(false);
        element.rebuildPackets();
    }

    @Override
    public void onUnload() {
        unregisterFromBlock();
        if (seat != null && !CraftEngine.instance().isStopping()) {
            exit(false, true);
        }
    }

    @Override
    public void preRemove(Player player) {
        if (this.removed) {
            return;
        }
        this.removed = true;
        unregisterFromBlock();
        if (seat != null) {
            exit();
        }
        Item[] snapshot = Arrays.copyOf(storage, SLOTS);
        Arrays.fill(storage, Item.empty());
        World world = (World) furniture().position().world().platformWorld();
        WorldPosition p = furniture().position();
        Location dropLoc = new Location(world, p.x, p.y + 0.5, p.z);
        for (Item item : snapshot) {
            if (!item.isEmpty()) {
                world.dropItemNaturally(dropLoc, ItemStackUtils.getBukkitStack(item.minecraftItem()));
            }
        }
    }

    @Override
    public void saveCustomData(CompoundTag tag) {
        CompoundTag data = new CompoundTag();
        data.putInt(K_DATA_VERSION, VersionHelper.WORLD_VERSION);
        data.put(K_ITEMS, BlockEntityNbt.saveSlots(storage));
        tag.put(DATA_KEY, data);
    }

    @Override
    public void loadCustomData(CompoundTag tag) {
        Arrays.fill(storage, Item.empty());
        CompoundTag data = tag.getCompound(DATA_KEY);
        if (data == null) {
            element.refreshItems();
            return;
        }
        ListTag list = data.getList(K_ITEMS);
        if (list == null) {
            element.refreshItems();
            return;
        }
        int dataVersion = data.getInt(K_DATA_VERSION, Config.itemDataFixerUpperFallbackVersion());
        for (Tag t : list) {
            if (!(t instanceof CompoundTag e)) {
                continue;
            }
            int slot = e.getInt(K_SLOT, -1);
            if (slot < 0 || slot >= SLOTS) {
                continue;
            }
            // 存档损坏时 parseMinecraftItem 返回 null 保留该格的空物品
            Object nms = ItemStackUtils.parseMinecraftItem(e.getCompound(K_ITEM), dataVersion);
            if (nms != null) {
                storage[slot] = ItemStackUtils.wrap(nms);
            }
        }
        element.refreshItems();
    }
}
