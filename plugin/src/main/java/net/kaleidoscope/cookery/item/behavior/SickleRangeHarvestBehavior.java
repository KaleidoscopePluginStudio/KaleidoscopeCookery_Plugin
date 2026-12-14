package net.kaleidoscope.cookery.item.behavior;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.kaleidoscope.cookery.api.event.SickleHarvestEvent;
import net.kaleidoscope.cookery.block.behavior.GenericAgeCrop;
import net.kaleidoscope.cookery.block.behavior.HarvestableCrop;
import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.DropUtils;
import net.kaleidoscope.cookery.util.EventUtils;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.BukkitItem;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviorFactory;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import org.bukkit.Effect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.inventory.ItemStack;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;

// 镰刀范围收割
public final class SickleRangeHarvestBehavior extends ItemBehavior {
    public static final ItemBehaviorFactory<SickleRangeHarvestBehavior> FACTORY = new Factory();

    private static final int DEFAULT_HORIZONTAL_RADIUS = 2;
    private static final Key SWEEP = Key.of("kaleidoscope_cookery:sweep");
    private static final int MAX_HORIZONTAL_RADIUS = 8;
    private static final int DEFAULT_HEIGHT = 2;
    private static final int DEFAULT_COOLDOWN_TICKS = 10;
    private static final int MAX_CHAIN_BLOCKS = 256;
    private static final float SWEEP_VOLUME = 1.0f;
    private static final float SWEEP_PITCH = 1.0f;

    private final int horizontalRadius;
    private final int height;
    private final int cooldownTicks;
    private final boolean damageItem;
    private final int durabilityPerUse;
    private final Set<Key> crops;
    private final Set<Key> bushes;
    private final Set<Key> blacklist;
    private final boolean chainSameCrop;
    private final double bonusDropFraction;

    private SickleRangeHarvestBehavior(int horizontalRadius, int height, int cooldownTicks, boolean damageItem,
                                       int durabilityPerUse, Set<Key> crops, Set<Key> bushes, Set<Key> blacklist,
                                       boolean chainSameCrop, double bonusDropFraction) {
        this.horizontalRadius = horizontalRadius;
        this.height = height;
        this.cooldownTicks = cooldownTicks;
        this.damageItem = damageItem;
        this.durabilityPerUse = durabilityPerUse;
        this.crops = crops;
        this.bushes = bushes;
        this.blacklist = blacklist;
        this.chainSameCrop = chainSameCrop;
        this.bonusDropFraction = bonusDropFraction;
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        org.bukkit.entity.Player bukkitPlayer = (org.bukkit.entity.Player) player.platformPlayer();
        if (!org.bukkit.Bukkit.isOwnedByCurrentRegion(bukkitPlayer) || !bukkitPlayer.isValid() || bukkitPlayer.isDead()
                || bukkitPlayer.getGameMode() == org.bukkit.GameMode.SPECTATOR) return InteractionResult.FAIL;
        Item held = context.getItem();
        ItemStack heldStack = held instanceof BukkitItem bukkitItem ? bukkitItem.getBukkitItem() : null;
        if (heldStack != null && ItemCompat.hasCooldown(bukkitPlayer, heldStack)) {
            return InteractionResult.PASS;
        }

        World level = context.getLevel();
        org.bukkit.World world = (org.bukkit.World) level.platformWorld();
        BlockPos origin = context.getClickedPos();
        if (!org.bukkit.Bukkit.isOwnedByCurrentRegion(world, origin.x() >> 4, origin.z() >> 4)
                || !InteractGuard.canInteract(player, level, origin)) return InteractionResult.PASS;
        Sweep sweep = new Sweep(level, world, player, bukkitPlayer, heldStack, new LongOpenHashSet());
        if (!available(sweep)) return InteractionResult.FAIL;
        Key originCropKey = this.chainSameCrop ? matureCropIdentity(sweep, world.getBlockAt(origin.x(), origin.y(), origin.z())) : null;
        int enchantment = held == null ? 0 : held.getEnchantment(SWEEP).map(e -> e.level()).orElse(0);
        int radius = KitchenToolEnchantments.sweepRadius(this.horizontalRadius, MAX_HORIZONTAL_RADIUS, enchantment);
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                harvestColumn(sweep, origin.x() + x, origin.y(), origin.z() + z);
            }
        }
        if (this.chainSameCrop && originCropKey != null && available(sweep)) {
            chainHarvestSameCrop(sweep, origin, originCropKey, radius);
        }
        if (!available(sweep)) return InteractionResult.FAIL;

        // One paid swing and cooldown, even when no crop was ready (as in the original).
        sweep.world.playSound(bukkitPlayer.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP,
                SoundCategory.PLAYERS, SWEEP_VOLUME, SWEEP_PITCH);
        player.swingHand(context.getHand());
        int wear = KitchenToolEnchantments.sweepWear(this.durabilityPerUse, enchantment);
        if (this.damageItem && wear > 0 && held != null && !player.canInstabuild()) {
            held.hurtAndBreak(wear, player, null);
        }
        if (this.cooldownTicks > 0 && heldStack != null) {
            ItemCompat.setCooldown(bukkitPlayer, heldStack, this.cooldownTicks);
        }
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    // 一次挥砍的上下文 逐格传六个参数会让每个方法签名都糊成一片
    // stalks 记已收过的根部 多段作物一刀会同时命中同一株的两段
    private record Sweep(World level, org.bukkit.World world, Player player,
                         org.bukkit.entity.Player bukkitPlayer, ItemStack sickle, LongSet stalks) {
    }

    // 收割一根竖列 返回这列收到的数量
    private int harvestColumn(Sweep sweep, int x, int baseY, int z) {
        if (!available(sweep) || !sweep.world.isChunkLoaded(x >> 4, z >> 4)
                || !org.bukkit.Bukkit.isOwnedByCurrentRegion(sweep.world, x >> 4, z >> 4)) return 0;
        int harvested = 0;
        for (int y = baseY; y < baseY + this.height; y++) {
            if (y < sweep.world.getMinHeight() || y >= sweep.world.getMaxHeight() || !available(sweep)) continue;
            Block block = sweep.world.getBlockAt(x, y, z);
            // 空气格先筛掉 领地查询比读方块贵得多 一刀几十格全查会把它变成热点
            if (block.getType().isAir()) {
                continue;
            }
            // 逐格校验破坏权限 范围收割不能整片穿透领地保护
            if (!InteractGuard.canBreak(sweep.player, sweep.level, x, y, z) || !available(sweep, block)) {
                continue;
            }
            if (harvestOne(sweep, block)) {
                harvested++;
            }
        }
        return harvested;
    }
    private static boolean available(Sweep sweep) {
        return org.bukkit.Bukkit.isOwnedByCurrentRegion(sweep.bukkitPlayer) && sweep.bukkitPlayer.isValid() && !sweep.bukkitPlayer.isDead()
                && sweep.bukkitPlayer.getWorld() == sweep.world && sweep.bukkitPlayer.getGameMode() != org.bukkit.GameMode.SPECTATOR;
    }
    private static boolean available(Sweep sweep, Block block) {
        return available(sweep) && sweep.world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                && org.bukkit.Bukkit.isOwnedByCurrentRegion(sweep.world, block.getX() >> 4, block.getZ() >> 4);
    }

    private boolean harvestOne(Sweep sweep, Block block) {
        if (!available(sweep, block)) return false;
        // CE 自定义方块的 getType 返回的是视觉方块 绊线甘蔗之类 拿它查白名单既割不到自定义作物
        // 也会被视觉方块误判成原版作物 所以必须先把自定义方块分流出去
        ImmutableBlockState customState = CraftEngineBlocks.getCustomBlockState(block);
        if (customState != null && !customState.isEmpty()) {
            Boolean taken = fireHarvestEvent(sweep, block);
            if (taken != null) {
                return taken;
            }
            if (!available(sweep, block) || CraftEngineBlocks.getCustomBlockState(block) != customState) return false;
            return harvestCustomCrop(sweep, block, customState);
        }
        Key id = blockKey(block);
        if (blacklist.contains(id)) {
            return false;
        }
        // 先给监听器接管的机会 取消后是否仍算耐久由监听器自己定
        Boolean taken = fireHarvestEvent(sweep, block);
        if (taken != null) {
            return taken;
        }
        if (!available(sweep, block) || CraftEngineBlocks.getCustomBlockState(block) != null) return false;
        // 只认白名单里的作物 火焰 甘蔗 竹子 仙人掌 海带在 bukkit 里都是 Ageable
        // 用 instanceof 泛判会把火重置成 age 0 烧不完 也会让甘蔗白掉一个产物
        if (crops.contains(id)) {
            if (!(block.getBlockData() instanceof Ageable ageable)
                    || ageable.getAge() < ageable.getMaximumAge()) {
                return false;
            }
            return harvestVanillaCrop(sweep, block, ageable);
        }
        // 草丛灌木直接破坏 走 CE 的破坏以便自定义方块也能正确掉落
        if (bushes.contains(id)) {
            sweep.player.breakBlock(block.getX(), block.getY(), block.getZ());
            return true;
        }
        return false;
    }

    // 监听器接管了就返回它给的耐久决定 没接管返回 null 表示继续走默认收割
    // 没人监听时连事件对象都不建 一刀几十格全建纯属浪费
    private static Boolean fireHarvestEvent(Sweep sweep, Block block) {
        if (!EventUtils.hasListeners(SickleHarvestEvent.getHandlerList())) {
            return null;
        }
        SickleHarvestEvent event = new SickleHarvestEvent(sweep.bukkitPlayer(), sweep.sickle(), block);
        return EventUtils.fireAndCheckCancel(event) ? event.costDurability() : null;
    }

    private Key matureCropIdentity(Sweep sweep, Block block) {
        if (!available(sweep, block) || block.getType().isAir()) {
            return null;
        }
        ImmutableBlockState customState = CraftEngineBlocks.getCustomBlockState(block);
        if (customState != null && !customState.isEmpty()) {
            var registered = net.kaleidoscope.lib.block.CropRegistry.find(customState);
            if (registered != null && !registered.mature(customState)) return null;
            HarvestableCrop crop = customState.behavior().getFirst(HarvestableCrop.class);
            if (crop == null) {
                crop = GenericAgeCrop.of(customState);
            }
            return crop != null ? customState.owner().value().id() : null;
        }
        Key id = blockKey(block);
        if (blacklist.contains(id) || !crops.contains(id)) {
            return null;
        }
        if (block.getBlockData() instanceof Ageable ageable && ageable.getAge() >= ageable.getMaximumAge()) {
            return id;
        }
        return null;
    }

    private void chainHarvestSameCrop(Sweep sweep, BlockPos origin, Key targetCrop, int sweepRadius) {
        LongSet visited = new LongOpenHashSet();
        Deque<BlockPos> queue = new ArrayDeque<>();
        int seedRadius = Math.max(1, sweepRadius + 1);
        for (int dx = -seedRadius; dx <= seedRadius; dx++) {
            for (int dz = -seedRadius; dz <= seedRadius; dz++) {
                for (int dy = -1; dy <= this.height; dy++) {
                    int nx = origin.x() + dx;
                    int ny = origin.y() + dy;
                    int nz = origin.z() + dz;
                    if (ny < sweep.world.getMinHeight() || ny >= sweep.world.getMaxHeight()) {
                        continue;
                    }
                    long pk = packed(nx, ny, nz);
                    if (visited.add(pk)) {
                        queue.add(new BlockPos(nx, ny, nz));
                    }
                }
            }
        }
        int harvested = 0;
        while (!queue.isEmpty() && harvested < MAX_CHAIN_BLOCKS && available(sweep)) {
            BlockPos pos = queue.poll();
            int x = pos.x();
            int y = pos.y();
            int z = pos.z();
            if (y < sweep.world.getMinHeight() || y >= sweep.world.getMaxHeight()) {
                continue;
            }
            if (!sweep.world.isChunkLoaded(x >> 4, z >> 4)
                    || !org.bukkit.Bukkit.isOwnedByCurrentRegion(sweep.world, x >> 4, z >> 4)) {
                continue;
            }
            Block block = sweep.world.getBlockAt(x, y, z);
            if (block.getType().isAir()) {
                continue;
            }
            Key candidate = matureCropIdentity(sweep, block);
            if (!targetCrop.equals(candidate)) {
                continue;
            }
            if (!InteractGuard.canBreak(sweep.player, sweep.level, x, y, z) || !available(sweep, block)) {
                continue;
            }
            if (!harvestOne(sweep, block)) {
                continue;
            }
            harvested++;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        int nx = x + dx;
                        int ny = y + dy;
                        int nz = z + dz;
                        if (ny < sweep.world.getMinHeight() || ny >= sweep.world.getMaxHeight()) {
                            continue;
                        }
                        if (visited.size() < MAX_CHAIN_BLOCKS * 8 && visited.add(packed(nx, ny, nz))) {
                            queue.add(new BlockPos(nx, ny, nz));
                        }
                    }
                }
            }
        }
    }

    private boolean harvestVanillaCrop(Sweep sweep, Block block, Ageable ageable) {
        if (!sweep.player().canInstabuild()) {
            ItemStack tool = sweep.bukkitPlayer().getInventory().getItemInMainHand();
            Location dropAt = block.getLocation().add(0.5, 0.5, 0.5);
            for (ItemStack drop : block.getDrops(tool, sweep.bukkitPlayer())) {
                block.getWorld().dropItemNaturally(dropAt, drop);
                if (this.bonusDropFraction > 0.0 && drop != null && !drop.getType().isAir()) {
                    int bonus = (int) Math.floor(drop.getAmount() * this.bonusDropFraction);
                    if (bonus > 0) {
                        ItemStack extra = drop.clone();
                        extra.setAmount(bonus);
                        block.getWorld().dropItemNaturally(dropAt, extra);
                    }
                }
            }
        }
        Ageable reset = (Ageable) ageable.clone();
        reset.setAge(0);
        // 水稻这类泡在水里的作物要保住含水状态 否则重置后水会消失
        if (reset instanceof Waterlogged resetWater && block.getBlockData() instanceof Waterlogged current) {
            resetWater.setWaterlogged(current.isWaterlogged());
        }
        EventUtils.logBlockBreak(block, sweep.bukkitPlayer());
        block.setBlockData(reset, true);
        block.getWorld().playEffect(block.getLocation(), Effect.STEP_SOUND, block.getType());
        return true;
    }

    // CE 作物一律委托给方块行为
    private boolean harvestCustomCrop(Sweep sweep, Block block, ImmutableBlockState state) {
        HarvestableCrop crop = state.behavior().getFirst(HarvestableCrop.class);
        if (crop == null) {
            crop = GenericAgeCrop.of(state);
        }
        if (crop == null) {
            return false;
        }
        World world = BukkitAdaptor.adapt(block.getWorld());
        BlockPos pos = new BlockPos(block.getX(), block.getY(), block.getZ());
        // 一株只收一次 一刀的扫描范围会同时命中同一株的两段
        BlockPos root = crop.rootPos(world, pos, state);
        if (!sweep.stalks().add(packed(root.x(), root.y(), root.z()))) {
            return false;
        }
        if (!crop.harvestWithSickle(world, pos, state, sweep.player())) {
            return false;
        }
        if (this.bonusDropFraction > 0.0 && !sweep.player().canInstabuild()) {
            WorldPosition position = new WorldPosition(world, pos.x() + 0.5, pos.y() + 0.5, pos.z() + 0.5);
            Item held = sweep.player().getItemInHand(InteractionHand.MAIN_HAND);
            ContextHolder context = ContextHolder.builder()
                    .withParameter(DirectContextParameters.POSITION, position)
                    .withParameter(DirectContextParameters.CUSTOM_BLOCK_STATE, state)
                    .withOptionalParameter(DirectContextParameters.PLAYER, sweep.player())
                    .withOptionalParameter(DirectContextParameters.ITEM_IN_HAND, ItemUtils.isEmpty(held) ? null : held)
                    .build();
            for (Item drop : state.getDrops(context, world, sweep.player())) {
                if (ItemUtils.isEmpty(drop)) {
                    continue;
                }
                int bonus = (int) Math.floor(drop.count() * this.bonusDropFraction);
                if (bonus > 0) {
                    DropUtils.dropAll(world, position, List.of(drop.copyWithCount(bonus)));
                }
            }
        }
        block.getWorld().playEffect(block.getLocation(), Effect.STEP_SOUND, block.getType());
        return true;
    }

    private static long packed(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }

    private static final Key[] BLOCK_KEYS = new Key[Material.values().length];

    private static Key blockKey(Block block) {
        Material material = block.getType();
        Key cached = BLOCK_KEYS[material.ordinal()];
        if (cached == null) {
            cached = Key.of(material.getKey().toString());
            BLOCK_KEYS[material.ordinal()] = cached;
        }
        return cached;
    }

    private static final List<String> DEFAULT_CROPS = List.of(
            "minecraft:wheat",
            "minecraft:carrots",
            "minecraft:potatoes",
            "minecraft:beetroots",
            "minecraft:nether_wart",
            "minecraft:cocoa",
            "minecraft:sweet_berry_bush",
            "minecraft:torchflower_crop",
            "minecraft:pitcher_crop"
    );

    private static final List<String> DEFAULT_BUSHES = List.of(
            "minecraft:grass",
            "minecraft:short_grass",
            "minecraft:tall_grass",
            "minecraft:fern",
            "minecraft:large_fern",
            "minecraft:short_dry_grass",
            "minecraft:tall_dry_grass",
            "minecraft:seagrass",
            "minecraft:tall_seagrass",
            "minecraft:dead_bush",
            "minecraft:bush"
    );

    private static final class Factory implements ItemBehaviorFactory<SickleRangeHarvestBehavior> {
        private static final String[] RADIUS_KEYS = {"radius", "horizontal_radius", "horizontal-radius"};
        private static final String[] HEIGHT_KEYS = {"height"};
        private static final String[] COOLDOWN_KEYS = {"cooldown", "cooldown_ticks", "cooldown-ticks"};
        private static final String[] DAMAGE_KEYS = {"damage_item", "damage-item"};
        private static final String[] DURABILITY_KEYS = {"durability_per_use", "durability-per-use"};
        private static final int DEFAULT_DURABILITY_PER_USE = 1;
        private static final String[] CROP_KEYS = {"crops", "crop"};
        private static final String[] BUSH_KEYS = {"bushes", "bush"};
        private static final String[] BLACKLIST_KEYS = {"blacklist", "black_list", "black-list"};
        private static final String[] CHAIN_KEYS = {"chain_same_crop", "chain-same-crop"};
        private static final String[] BONUS_DROP_KEYS = {"bonus_drop_fraction", "bonus-drop-fraction"};

        @Override
        public SickleRangeHarvestBehavior create(Pack pack, Path path, Key key, ConfigSection section) {
            double rawBonus = section.getDouble(BONUS_DROP_KEYS, 0.0);
            double bonusFraction = Double.isFinite(rawBonus) && rawBonus > 0.0 ? rawBonus : 0.0;
            return new SickleRangeHarvestBehavior(
                    Math.max(0, Math.min(MAX_HORIZONTAL_RADIUS, BehaviorConfig.getInt(section, DEFAULT_HORIZONTAL_RADIUS, RADIUS_KEYS))),
                    Math.max(1, BehaviorConfig.getInt(section, DEFAULT_HEIGHT, HEIGHT_KEYS)),
                    BehaviorConfig.getInt(section, DEFAULT_COOLDOWN_TICKS, COOLDOWN_KEYS),
                    BehaviorConfig.getBoolean(section, true, DAMAGE_KEYS),
                    BehaviorConfig.getInt(section, DEFAULT_DURABILITY_PER_USE, DURABILITY_KEYS),
                    BehaviorConfig.getKeySet(section, DEFAULT_CROPS, CROP_KEYS),
                    BehaviorConfig.getKeySet(section, DEFAULT_BUSHES, BUSH_KEYS),
                    BehaviorConfig.getKeySet(section, List.of(), BLACKLIST_KEYS),
                    BehaviorConfig.getBoolean(section, false, CHAIN_KEYS),
                    bonusFraction);
        }
    }
}
