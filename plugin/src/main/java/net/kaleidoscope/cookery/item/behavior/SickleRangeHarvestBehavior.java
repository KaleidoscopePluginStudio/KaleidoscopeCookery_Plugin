package net.kaleidoscope.cookery.item.behavior;

import net.kaleidoscope.lib.plugin.EnchantmentSettings;
import net.kaleidoscope.lib.recipe.CropSettings;
import net.kaleidoscope.lib.recipe.CropLoot;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.kaleidoscope.cookery.api.event.SickleHarvestEvent;
import net.kaleidoscope.cookery.block.behavior.GenericAgeCrop;
import net.kaleidoscope.cookery.block.behavior.HarvestableCrop;
import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.DropUtils;
import net.kaleidoscope.cookery.util.EventUtils;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.lib.block.CropRegistry;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.item.BukkitItem;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.EquipmentSlot;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviorFactory;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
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
public final class SickleRangeHarvestBehavior extends ItemBehavior implements CropLoot.RangeTool {
    public static final ItemBehaviorFactory<SickleRangeHarvestBehavior> FACTORY = new Factory();

    private static final int DEFAULT_HORIZONTAL_RADIUS = 2;
    private static final Key SWEEP = Key.of("kaleidoscope_cookery:sweep");
    private static final int MAX_HORIZONTAL_RADIUS = 8;
    private static final int DEFAULT_HEIGHT = 2;
    private static final int DEFAULT_COOLDOWN_TICKS = 10;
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
        var tools = CropSettings.tools();
        Sweep sweep = new Sweep(level, world, player, bukkitPlayer, heldStack, new LongOpenHashSet(),
                this.chainSameCrop && tools.chainLimit() > 0 ? new ArrayDeque<>() : null);
        if (!available(sweep)) return InteractionResult.FAIL;
        int enchantment = held != null && EnchantmentSettings.enabled(SWEEP.asString())
                ? held.getEnchantment(SWEEP).map(e -> e.level()).orElse(0) : 0;
        int radius = KitchenToolEnchantments.sweepRadius(this.horizontalRadius, MAX_HORIZONTAL_RADIUS, enchantment);
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                harvestColumn(sweep, origin.x() + x, origin.y(), origin.z() + z);
            }
        }
        if (sweep.chain() != null && !sweep.chain().isEmpty()) {
            chainHarvestSameCrop(sweep, tools.chainLimit(), origin, radius);
        }
        if (!available(sweep)) return InteractionResult.FAIL;

        // One paid swing and cooldown, even when no crop was ready (as in the original).
        sweep.world.playSound(bukkitPlayer.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP,
                SoundCategory.PLAYERS, SWEEP_VOLUME, SWEEP_PITCH);
        player.swingHand(context.getHand());
        int wear = KitchenToolEnchantments.sweepWear(this.durabilityPerUse, enchantment);
        if (this.damageItem && wear > 0 && held != null && !player.canInstabuild()) {
            EquipmentSlot slot = context.getHand() == InteractionHand.OFF_HAND
                    ? EquipmentSlot.OFFHAND : EquipmentSlot.MAINHAND;
            held.hurtAndBreak(wear, player, slot);
        }
        if (this.cooldownTicks > 0 && heldStack != null) {
            ItemCompat.setCooldown(bukkitPlayer, heldStack, this.cooldownTicks);
        }
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    // 一次挥砍的上下文 逐格传六个参数会让每个方法签名都糊成一片
    // stalks 记已收过的根部 多段作物一刀会同时命中同一株的两段
    private record Sweep(World level, org.bukkit.World world, Player player,
                         org.bukkit.entity.Player bukkitPlayer, ItemStack sickle, LongSet stalks,
                         Deque<ChainRoot> chain) {
    }

    private record ChainRoot(BlockPos pos, Key id) {
    }

    // 收割一根竖列 返回这列收到的数量
    private int harvestColumn(Sweep sweep, int x, int baseY, int z) {
        if (!available(sweep) || !sweep.world.isChunkLoaded(x >> 4, z >> 4)
                || !org.bukkit.Bukkit.isOwnedByCurrentRegion(sweep.world, x >> 4, z >> 4)) return 0;
        int harvested = 0;
        for (int y = baseY; y < baseY + this.height; y++) {
            if (y < sweep.world.getMinHeight() || y >= sweep.world.getMaxHeight() || !available(sweep)) continue;
            Block block = sweep.world.getBlockAt(x, y, z);
            // 先筛掉空气和非可收割方块，避免对石头/泥土/未成熟作物执行昂贵的领地 AntiGrief 查询
            if (block.getType().isAir() || !isHarvestCandidate(block)) {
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

    private boolean isHarvestCandidate(Block block) {
        if (EventUtils.hasListeners(SickleHarvestEvent.getHandlerList())) {
            return true;
        }
        ImmutableBlockState customState = CraftEngineBlocks.getCustomBlockState(block);
        if (customState != null && !customState.isEmpty()) {
            if (!CropSettings.of(customState).sickle()) {
                return false;
            }
            HarvestableCrop crop = customState.behavior().getFirst(HarvestableCrop.class);
            if (crop == null) {
                crop = GenericAgeCrop.of(customState);
            }
            return crop != null;
        }
        Key id = blockKey(block);
        if (blacklist.contains(id)) {
            return false;
        }
        if (crops.contains(id)) {
            return block.getBlockData() instanceof Ageable ageable
                    && ageable.getAge() >= ageable.getMaximumAge();
        }
        return bushes.contains(id);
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
            if (!CropSettings.of(customState).sickle()) return false;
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
            harvestVanillaCrop(sweep, block, ageable);
            if (sweep.chain() != null && block.getType() != Material.NETHER_WART) {
                sweep.chain().add(new ChainRoot(new BlockPos(block.getX(), block.getY(), block.getZ()), id));
            }
            return true;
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
            var registered = CropRegistry.find(customState);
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

    // Only successful cuts can reach adjacent plants. A gap or a denied crop must not seed a new chain.
    private void chainHarvestSameCrop(Sweep sweep, int limit, BlockPos origin, int radius) {
        LongSet visited = new LongOpenHashSet();
        int harvested = 0;
        while (!sweep.chain().isEmpty() && available(sweep)) {
            ChainRoot from = sweep.chain().removeFirst();
            BlockPos pos = from.pos();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    int y = pos.y() + dy;
                    if (y < sweep.world.getMinHeight() || y >= sweep.world.getMaxHeight()) continue;
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        int x = pos.x() + dx, z = pos.z() + dz;
                        // Never retry a cancelled or protected candidate from the base sweep.
                        if (y >= origin.y() && y < origin.y() + height && Math.abs(x - origin.x()) <= radius
                                && Math.abs(z - origin.z()) <= radius) continue;
                        long key = packed(x, y, z);
                        if (visited.contains(key) || sweep.stalks().contains(key)) continue;
                        if (!sweep.world.isChunkLoaded(x >> 4, z >> 4)
                                || !org.bukkit.Bukkit.isOwnedByCurrentRegion(sweep.world, x >> 4, z >> 4)) continue;
                        Block block = sweep.world.getBlockAt(x, y, z);
                        Key candidate = matureCropIdentity(sweep, block);
                        // A different crop may be connected to another successful cut in the same swing.
                        if (candidate != null && !from.id().equals(candidate)) continue;
                        visited.add(key);
                        if (candidate == null || !InteractGuard.canBreak(sweep.player, sweep.level, x, y, z)
                                || !available(sweep, block)) continue;
                        if (harvestOne(sweep, block) && ++harvested >= limit) return;
                        if (!available(sweep)) return;
                    }
                }
            }
        }
    }

    private void harvestVanillaCrop(Sweep sweep, Block block, Ageable ageable) {
        if (!sweep.player().canInstabuild()) {
            // The source wart event uses normal player breaking. Field crops use an empty loot tool.
            boolean wart = block.getType() == Material.NETHER_WART;
            Location dropAt = block.getLocation().add(0.5, 0.5, 0.5);
            var tool = wart || CropSettings.tools().fortune() ? sweep.sickle() : null;
            double scale = CropSettings.tools().bonus();
            var extraRoll = !wart && this.bonusDropFraction > 0.0 && scale > 0
                    ? block.getDrops(tool, sweep.bukkitPlayer()) : List.<ItemStack>of();
            for (ItemStack drop : block.getDrops(tool, sweep.bukkitPlayer())) {
                block.getWorld().dropItemNaturally(dropAt, drop);
            }
            for (ItemStack drop : extraRoll) {
                int bonus = CropSettings.scale((int) Math.floor(drop.getAmount() * this.bonusDropFraction), scale);
                if (bonus > 0) {
                    ItemStack extra = drop.clone();
                    extra.setAmount(Math.min(bonus, extra.getMaxStackSize()));
                    block.getWorld().dropItemNaturally(dropAt, extra);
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
        // Retain the mature root before the behavior resets the entire stalk, even on an upper hit.
        var registered = CropRegistry.find(state);
        boolean field = registered == null || registered.fieldCrop();
        boolean bonusRoll = field && this.bonusDropFraction > 0.0 && CropSettings.tools().bonus() > 0 && !sweep.player().canInstabuild();
        ImmutableBlockState rootState = state;
        if (bonusRoll && !root.equals(pos)) {
            if (root.y() < block.getWorld().getMinHeight() || root.y() >= block.getWorld().getMaxHeight()
                    || !sweep.world.isChunkLoaded(root.x() >> 4, root.z() >> 4)
                    || !org.bukkit.Bukkit.isOwnedByCurrentRegion(sweep.world, root.x() >> 4, root.z() >> 4)) return false;
            rootState = CraftEngineBlocks.getCustomBlockState(sweep.world.getBlockAt(root.x(), root.y(), root.z()));
            if (rootState == null || rootState.isEmpty() || rootState.owner().value() != state.owner().value()) return false;
        }
        if (!crop.harvestWithSickle(world, pos, state, sweep.player())) {
            return false;
        }
        if (field && sweep.chain() != null) sweep.chain().add(new ChainRoot(root, state.owner().value().id()));
        if (bonusRoll) {
            WorldPosition position = new WorldPosition(world, root.x() + 0.5, root.y() + 0.5, root.z() + 0.5);
            DropUtils.dropAll(world, position, CropLoot.roll(rootState, position, sweep.player(), true, null, true, this.bonusDropFraction));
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
            "minecraft:sweet_berry_bush"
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
            var tools = CropSettings.tools();
            return new SickleRangeHarvestBehavior(
                    tools.radius() >= 0 ? tools.radius() : Math.max(0, Math.min(MAX_HORIZONTAL_RADIUS, BehaviorConfig.getInt(section, DEFAULT_HORIZONTAL_RADIUS, RADIUS_KEYS))),
                    tools.height() >= 0 ? tools.height() : Math.clamp(BehaviorConfig.getInt(section, DEFAULT_HEIGHT, HEIGHT_KEYS), 1, 8),
                    tools.cooldown() >= 0 ? tools.cooldown() : BehaviorConfig.getInt(section, DEFAULT_COOLDOWN_TICKS, COOLDOWN_KEYS),
                    BehaviorConfig.getBoolean(section, true, DAMAGE_KEYS),
                    tools.wear() >= 0 ? tools.wear() : BehaviorConfig.getInt(section, DEFAULT_DURABILITY_PER_USE, DURABILITY_KEYS),
                    BehaviorConfig.getKeySet(section, DEFAULT_CROPS, CROP_KEYS),
                    BehaviorConfig.getKeySet(section, DEFAULT_BUSHES, BUSH_KEYS),
                    BehaviorConfig.getKeySet(section, List.of(), BLACKLIST_KEYS),
                    BehaviorConfig.getBoolean(section, false, CHAIN_KEYS),
                    bonusFraction);
        }
    }
}
