package net.kaleidoscope.cookery.entity.cat;

import net.kaleidoscope.cookery.block.entity.FruitBasketController;
import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Cat;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

// 猫趴果篮
// 一个果篮同一时间只允许一只猫认领 驯服猫可挤走野猫 驯服猫占着时其它猫不来
public final class FruitBasketCatGoal implements Goal<Cat> {

    private static final Key FRUIT_BASKET = Key.of("kaleidoscopecookery:fruit_basket");

    // 每隔多少 tick 扫描一次
    private static final int SCAN_INTERVAL = 40;
    // 趴下后多少 tick 自检一次是否还在果篮上
    private static final int SAFETY_INTERVAL = 10;
    // 趴上去给的生命恢复时长 60 秒 每 60 秒刷一次
    private static final int REGEN_DURATION = 1200;
    private static final int REGEN_AMPLIFIER = 0;
    private static final long CLAIM_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(10);
    // 水平搜索半径
    private static final int H_RADIUS = 6;
    // 垂直搜索半径 猫与果篮通常同层附近
    private static final int V_RADIUS = 1;
    // 到达判定 水平距离平方
    private static final double ARRIVE_DIST_SQ = 1.8 * 1.8;
    private static final double SPEED = 1.1;
    // 果篮高度 0.5 格 趴在顶面
    private static final double BASKET_TOP = 0.5;

    // 认领表 果篮位置到认领者 Folia 下方块线程与猫线程可能并发 用并发表
    private static final Map<BasketPos, Claim> CLAIMS = new ConcurrentHashMap<>();

    private static final class Claim {
        private final UUID cat;
        private final boolean tamed;
        private volatile long lastSeenNanos = System.nanoTime();

        private Claim(UUID cat, boolean tamed) {
            this.cat = cat;
            this.tamed = tamed;
        }

        private UUID cat() {
            return cat;
        }

        private boolean tamed() {
            return tamed;
        }

        private void touch() {
            lastSeenNanos = System.nanoTime();
        }

        private boolean expired() {
            return System.nanoTime() - lastSeenNanos > CLAIM_TIMEOUT_NANOS;
        }
    }

    // 果篮方块位置作认领表键 用记录而非字符串拼接 避免每次扫描产生 toString 开销
    private record BasketPos(UUID world, int x, int y, int z) {}

    private static BasketPos posOf(UUID worldId, int x, int y, int z) {
        return new BasketPos(worldId, x, y, z);
    }

    private static BasketPos posOf(Location l) {
        return new BasketPos(l.getWorld().getUID(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    // 果篮被破坏时由控制器调用 释放认领 趴着的猫下一 tick 发现失去认领并起身
    public static void releaseClaim(UUID worldId, int x, int y, int z) {
        CLAIMS.remove(posOf(worldId, x, y, z));
    }

    public static void releaseClaimsByCat(UUID catId) {
        CLAIMS.entrySet().removeIf(entry -> entry.getValue().cat().equals(catId) || entry.getValue().expired());
    }

    private static NamespacedKey prevSilentKey(Plugin plugin) {
        return new NamespacedKey(plugin, "fruit_basket_prev_silent");
    }

    private static NamespacedKey prevCollidableKey(Plugin plugin) {
        return new NamespacedKey(plugin, "fruit_basket_prev_collidable");
    }

    // 卸载/崩溃后重载猫实体时，若残留我们的 PDC 标记则恢复其原始静音/碰撞状态
    static void restoreIfUnclaimed(Cat cat, Plugin plugin) {
        UUID catId = cat.getUniqueId();
        for (Claim claim : CLAIMS.values()) {
            if (!claim.expired() && claim.cat().equals(catId)) {
                return;
            }
        }
        restoreCatFlags(cat, prevSilentKey(plugin), prevCollidableKey(plugin));
    }

    private static void restoreCatFlags(Cat cat, NamespacedKey silentKey, NamespacedKey collidableKey) {
        PersistentDataContainer pdc = cat.getPersistentDataContainer();
        Byte prevSilent = pdc.get(silentKey, PersistentDataType.BYTE);
        Byte prevCollidable = pdc.get(collidableKey, PersistentDataType.BYTE);
        if (prevSilent != null) {
            cat.setSilent(prevSilent != 0);
            pdc.remove(silentKey);
        }
        if (prevCollidable != null) {
            cat.setCollidable(prevCollidable != 0);
            pdc.remove(collidableKey);
        }
        if (prevSilent != null || prevCollidable != null) {
            cat.setLyingDown(false);
        }
    }

    private final Cat cat;
    private final Plugin plugin;
    private final GoalKey<Cat> key;
    private final NamespacedKey prevSilentKey;
    private final NamespacedKey prevCollidableKey;
    private int cooldown;
    // 认领的果篮方块位置
    private Location target;
    // 缓存的果篮中心 start 后不变
    private Location targetCenter;
    private boolean lying;
    private boolean teleporting;
    private int safetyCooldown;
    private double lastHealth;
    private int regenCooldown;

    public FruitBasketCatGoal(Cat cat, Plugin plugin) {
        this.cat = cat;
        this.plugin = plugin;
        this.key = GoalKey.of(Cat.class, new NamespacedKey(plugin, "fruit_basket_lie"));
        this.prevSilentKey = prevSilentKey(plugin);
        this.prevCollidableKey = prevCollidableKey(plugin);
    }

    private static boolean isFruitBasket(Block block) {
        ImmutableBlockState s = CraftEngineBlocks.getCustomBlockState(block);
        return s != null && s.owner().value().id().equals(FRUIT_BASKET);
    }

    // 返回有效认领 认领者已消失则清掉返回 null
    private Claim resolveClaim(BasketPos k) {
        Claim c = CLAIMS.get(k);
        if (c == null) {
            return null;
        }
        if (c.expired()) {
            CLAIMS.remove(k, c);
            return null;
        }
        return c;
    }

    private static Location center(Location basket) {
        return new Location(basket.getWorld(), basket.getBlockX() + 0.5, basket.getBlockY(), basket.getBlockZ() + 0.5);
    }

    @Override
    public boolean shouldActivate() {
        if (cat.isDead() || !cat.isValid() || cat.isSitting()) {
            return false;
        }
        if (cooldown-- > 0) {
            return false;
        }
        cooldown = SCAN_INTERVAL;

        Location base = cat.getLocation();
        World w = base.getWorld();
        if (w == null) {
            return false;
        }
        int cx = base.getBlockX();
        int cy = base.getBlockY();
        int cz = base.getBlockZ();

        Location best = null;

        boolean tamed = cat.isTamed();
        UUID self = cat.getUniqueId();

        // 只查猫自己那一个区块桶 果篮在 ensurePositionsInitialized 时按 SEARCH_RADIUS 铺开登记过
        Location[] bestHolder = {null};
        double[] bestSqHolder = {Double.MAX_VALUE};
        FruitBasketController.forEachNear(w, cx, cz, pos -> {
            if (Math.abs(pos.x() - cx) > H_RADIUS || Math.abs(pos.y() - cy) > V_RADIUS
                    || Math.abs(pos.z() - cz) > H_RADIUS) {
                return;
            }
            Location bl = new Location(w, pos.x(), pos.y(), pos.z());
            Claim c = resolveClaim(posOf(bl));
            if (c != null && (c.cat().equals(self) || c.tamed() || !tamed)) {
                return;
            }
            double sq = bl.distanceSquared(base);
            if (sq < bestSqHolder[0]) {
                bestSqHolder[0] = sq;
                bestHolder[0] = bl;
            }
        });
        best = bestHolder[0];

        if (best == null) {
            return false;
        }
        this.target = best;
        return true;
    }

    @Override
    public void start() {
        if (target == null) {
            return;
        }
        BasketPos k = posOf(target);
        CLAIMS.put(k, new Claim(cat.getUniqueId(), cat.isTamed()));
        this.targetCenter = center(target);
        cat.getPathfinder().moveTo(targetCenter, SPEED);
        lying = false;
        teleporting = false;
    }

    @Override
    public void tick() {
        if (target == null) {
            return;
        }
        if (teleporting) {
            return;
        }
        if (lying) {
            // 受到任何伤害 比如 reload 重建瞬间的窒息或被攻击 直接起身脱困恢复 AI
            if (cat.getHealth() < lastHealth) {
                getUpSafely();
                return;
            }
            lastHealth = cat.getHealth();
            if (--regenCooldown <= 0) {
                applyRegen();
                regenCooldown = REGEN_DURATION;
            }
            // 果篮被破坏或 reload 重建期间不是果篮了就起身
            if (--safetyCooldown <= 0) {
                safetyCooldown = SAFETY_INTERVAL;
                World targetWorld = target.getWorld();
                if (targetWorld == null
                        || !Bukkit.isOwnedByCurrentRegion(target)
                        || !targetWorld.isChunkLoaded(target.getBlockX() >> 4, target.getBlockZ() >> 4)
                        || !isFruitBasket(target.getBlock())) {
                    getUpSafely();
                }
            }
            return;
        }
        cat.lookAt(targetCenter);
        Location catLoc = cat.getLocation();
        double dx = catLoc.getX() - targetCenter.getX();
        double dz = catLoc.getZ() - targetCenter.getZ();
        if (dx * dx + dz * dz <= ARRIVE_DIST_SQ) {
            cat.getPathfinder().stopPathfinding();
            Location expectedTarget = this.target;
            Location on = new Location(expectedTarget.getWorld(),
                    expectedTarget.getBlockX() + 0.5, expectedTarget.getBlockY() + BASKET_TOP, expectedTarget.getBlockZ() + 0.5,
                    catLoc.getYaw(), 0f);
            teleporting = true;
            // 趴下姿态与状态提交必须等传送落地再设 否则 Folia 下跨 Region 传送未完成时就会进入 lying 引发跨 Region 方块读
            SafeScheduler.teleportThen(this.plugin, cat, on, () -> {
                teleporting = false;
                if (this.target != expectedTarget || cat.isDead() || !cat.isValid()) {
                    return;
                }
                cat.setSitting(false);
                cat.setLyingDown(true);
                PersistentDataContainer pdc = cat.getPersistentDataContainer();
                if (!pdc.has(prevSilentKey, PersistentDataType.BYTE)) {
                    pdc.set(prevSilentKey, PersistentDataType.BYTE, (byte) (cat.isSilent() ? 1 : 0));
                }
                if (!pdc.has(prevCollidableKey, PersistentDataType.BYTE)) {
                    pdc.set(prevCollidableKey, PersistentDataType.BYTE, (byte) (cat.isCollidable() ? 1 : 0));
                }
                // 趴在果篮上静音 屏蔽睡觉呼噜声
                cat.setSilent(true);
                // 不可被推挤 避免漂离果篮后一直占着认领
                cat.setCollidable(false);
                lying = true;
                applyRegen();
                lastHealth = cat.getHealth();
                safetyCooldown = SAFETY_INTERVAL;
                regenCooldown = REGEN_DURATION;
            }, () -> {
                teleporting = false;
                if (this.target == expectedTarget) {
                    releaseOwnClaim();
                    this.target = null;
                    this.targetCenter = null;
                    this.lying = false;
                }
            });
        } else {
            cat.getPathfinder().moveTo(targetCenter, SPEED);
        }
    }

    // 起身并抬到果篮上方的空气里 脱离重建中的方块模型 再释放认领
    private void getUpSafely() {
        cat.setLyingDown(false);
        cat.setSitting(false);
        restoreCatFlags(cat, prevSilentKey, prevCollidableKey);
        cat.getPathfinder().stopPathfinding();
        if (target != null && target.getWorld() != null) {
            World world = target.getWorld();
            int tx = target.getBlockX();
            int ty = target.getBlockY() + 1;
            int tz = target.getBlockZ();
            if (ty < world.getMaxHeight()
                    && Bukkit.isOwnedByCurrentRegion(world, tx >> 4, tz >> 4)
                    && world.isChunkLoaded(tx >> 4, tz >> 4)
                    && world.getBlockAt(tx, ty, tz).isPassable()) {
                Location safe = cat.getLocation();
                safe.setY(ty);
                SafeScheduler.teleportThen(this.plugin, cat, safe, null);
            }
        }
        cat.removePotionEffect(PotionEffectType.REGENERATION);
        releaseOwnClaim();
        target = null;
        targetCenter = null;
        lying = false;
        teleporting = false;
    }

    // 趴上果篮给一分钟生命恢复 不显示粒子
    private void applyRegen() {
        cat.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, REGEN_DURATION, REGEN_AMPLIFIER, true, false, false));
    }

    private void releaseOwnClaim() {
        if (target == null) {
            return;
        }
        BasketPos k = posOf(target);
        Claim c = CLAIMS.get(k);
        if (c != null && c.cat().equals(cat.getUniqueId())) {
            CLAIMS.remove(k, c);
        }
    }

    @Override
    public boolean shouldStayActive() {
        if (target == null || cat.isDead() || !cat.isValid()) {
            return false;
        }
        Claim c = CLAIMS.get(posOf(target));
        if (c == null || !c.cat().equals(cat.getUniqueId())) {
            return false;
        }
        c.touch();
        return true;
    }

    @Override
    public void stop() {
        releaseOwnClaim();
        try {
            cat.removePotionEffect(PotionEffectType.REGENERATION);
            cat.setLyingDown(false);
            restoreCatFlags(cat, prevSilentKey, prevCollidableKey);
            cat.getPathfinder().stopPathfinding();
        } catch (Exception ignored) {
        }
        target = null;
        targetCenter = null;
        lying = false;
        teleporting = false;
    }

    @Override
    public GoalKey<Cat> getKey() {
        return key;
    }

    @Override
    public EnumSet<GoalType> getTypes() {
        return EnumSet.of(GoalType.MOVE, GoalType.JUMP, GoalType.LOOK);
    }

    // 关服只做纯内存清理 静态表不清会连着旧 ClassLoader 一起泄漏
    public static void clearAll() {
        CLAIMS.clear();
    }
}
