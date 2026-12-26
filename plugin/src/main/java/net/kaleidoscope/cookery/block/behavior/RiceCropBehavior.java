package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.lib.recipe.CropSettings;
import net.kaleidoscope.lib.block.WaterStates;
import net.kaleidoscope.cookery.block.entity.render.Particles;
import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.ChunkEntityCache;
import net.kaleidoscope.cookery.util.Hands;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.SoundCluster;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.user.BukkitServerPlayer;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.LevelUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.UpdateFlags;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviorFactory;
import net.momirealms.craftengine.core.block.behavior.BonemealableBlock;
import net.momirealms.craftengine.core.block.behavior.BucketPickup;
import net.momirealms.craftengine.core.block.behavior.RandomTickBlock;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.ConfigConstants;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.SimpleContext;
import net.momirealms.craftengine.core.plugin.context.number.NumberProvider;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.core.util.random.RandomUtils;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.WorldAccessor;
import net.momirealms.craftengine.core.world.WorldEvents;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.event.CraftEventFactoryProxy;
import net.momirealms.craftengine.proxy.minecraft.core.DirectionProxy;
import net.momirealms.craftengine.proxy.minecraft.server.level.ServerPlayerProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemsProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockAndLightGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelAccessorProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelWriterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.ScheduledTickAccessProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.BlocksProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.BonemealableBlockProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.material.FluidsProxy;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.EquipmentSlot;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

// 水稻 三格高 只有底部一段参与生长与掉落（单属性 stage 折叠为 21 个可达状态）
public final class RiceCropBehavior extends BukkitBlockBehavior
        implements RandomTickBlock, BonemealableBlock, BucketPickup, HarvestableCrop {
    public static final BlockBehaviorFactory<RiceCropBehavior> FACTORY = new Factory();

    private static final int SHAPE_TICK_TARGET = VersionHelper.isOrAbove1_21_2 ? 2 : 3;
    private static final int SHAPE_POS = VersionHelper.isOrAbove1_21_2 ? 3 : 4;
    // 原版 WaterFluid#getTickDelay 水是 5
    private static final int WATER_TICK_DELAY = 5;

    private static final int PICKUP_PLAYER = 0;
    private static final int PICKUP_LEVEL = 1;
    private static final int PICKUP_POS = 2;
    private static final int PICKUP_STATE = 3;

    private static final int BOTTOM = 0;
    private static final int MIDDLE = 1;
    private static final int TOP = 2;
    private static final int SEGMENTS = 3;
    private static final int MIN_AGE = 0;
    private static final int MAX_AGE = 7;
    private static final int TOP_VISIBLE_AGE = 4;

    private static final String[] DOWN_STAGES = {
            "down_0", "down_1", "down_2", "down_3", "down_4", "down_5", "down_6", "down_7"
    };
    private static final String[] MIDDLE_STAGES = {
            "middle_0", "middle_1", "middle_2", "middle_3", "middle_4", "middle_5", "middle_6", "middle_7"
    };
    private static final String[] UP_STAGES = {
            "up_hidden", "up_hidden", "up_hidden", "up_hidden", "up_4", "up_5", "up_6", "up_7"
    };

    // 原版 Level#isNight 的判定区间
    private static final long NIGHT_START = 13000L;
    private static final long NIGHT_END = 23000L;
    private static final float SOUND_VOLUME_BASE = 0.2f;
    private static final float SOUND_VOLUME_RANGE = 0.2f;
    private static final float SOUND_PITCH_BASE = 0.9f;
    private static final float SOUND_PITCH_RANGE = 0.1f;
    // 原版 BoneMealItem 的粒子参数
    private static final int BONE_MEAL_PARTICLE_COUNT = 15;
    private static final double BONE_MEAL_PARTICLE_SPREAD = 0.25;

    private final Property<String> stageProperty;
    private final int baseGrowth;
    private final float extraGrowChance;
    private final int minGrowLight;
    private final int maxGrowLight;
    private final NumberProvider boneMealBonus;
    private final Key nightSound;
    private final SoundCluster soundCluster;
    private final int boosterRadius;
    private final ChunkEntityCache boosterCache;
    private final CropHarvestRules harvestRules;

    private RiceCropBehavior(BlockDefinition block, Property<String> stageProperty, float growSpeed,
                             int minGrowLight, int maxGrowLight, NumberProvider boneMealBonus, Key nightSound,
                             SoundCluster soundCluster, int boosterRadius, ChunkEntityCache boosterCache,
                             CropHarvestRules harvestRules) {
        super(block);
        this.stageProperty = stageProperty;
        this.baseGrowth = (int) growSpeed;
        this.extraGrowChance = growSpeed - this.baseGrowth;
        this.minGrowLight = minGrowLight;
        this.maxGrowLight = maxGrowLight;
        this.boneMealBonus = boneMealBonus;
        this.nightSound = nightSound;
        this.soundCluster = soundCluster;
        this.boosterRadius = boosterRadius;
        this.boosterCache = boosterCache;
        this.harvestRules = harvestRules;
    }

    public boolean isGrowthBooster(EntityType type) {
        return this.boosterCache.tracks(type);
    }

    private int segmentOf(ImmutableBlockState state) {
        String value = state.get(this.stageProperty);
        if (value == null || value.startsWith("down_")) {
            return BOTTOM;
        }
        if (value.startsWith("middle_")) {
            return MIDDLE;
        }
        return TOP;
    }

    public static int growthAge(ImmutableBlockState state) {
        var rice = state.behavior().getFirst(RiceCropBehavior.class);
        if (rice == null || "up_hidden".equals(state.get(rice.stageProperty))) return -1;
        return rice.ageOf(state);
    }

    private int ageOf(ImmutableBlockState state) {
        String value = state.get(this.stageProperty);
        if (value == null || value.equals("up_hidden")) {
            return MIN_AGE;
        }
        int underscore = value.lastIndexOf('_');
        if (underscore < 0 || underscore + 1 >= value.length()) {
            return MIN_AGE;
        }
        char digit = value.charAt(underscore + 1);
        int age = digit - '0';
        return age >= MIN_AGE && age <= MAX_AGE ? age : MIN_AGE;
    }

    /** Match the source stalk, independently of the visual carrier selected at startup. */
    public static double[][] outline(ImmutableBlockState state) {
        var rice = state.behavior().getFirst(RiceCropBehavior.class);
        int segment = rice.segmentOf(state), age = rice.ageOf(state);
        int height = switch (segment) {
            case MIDDLE -> age < TOP_VISIBLE_AGE ? 6 + age * 2 : 16;
            case TOP -> Math.max(0, age - TOP_VISIBLE_AGE) * 2;
            default -> 16;
        };
        return height == 0 ? new double[0][] : new double[][]{{2, 0, 2, 14, height, 14}};
    }

    private ImmutableBlockState stateFor(ImmutableBlockState template, int segment, int age) {
        int clamped = Math.max(MIN_AGE, Math.min(MAX_AGE, age));
        String stage = switch (segment) {
            case BOTTOM -> DOWN_STAGES[clamped];
            case MIDDLE -> MIDDLE_STAGES[clamped];
            default -> clamped < TOP_VISIBLE_AGE ? UP_STAGES[0] : UP_STAGES[clamped];
        };
        return template.with(this.stageProperty, stage);
    }

    @Override
    public boolean canRandomlyTick(ImmutableBlockState state) {
        return segmentOf(state) == BOTTOM && ageOf(state) < MAX_AGE;
    }

    @Override
    public boolean hasMultiState(ImmutableBlockState baseState) {
        return true;
    }

    @Override
    public boolean canPlaceMultiState(WorldAccessor accessor, BlockPos pos, ImmutableBlockState state) {
        if (pos.y() >= accessor.worldHeight().getMaxBuildHeight() - TOP) {
            return false;
        }
        for (int i = MIDDLE; i <= TOP; i++) {
            if (!accessor.getBlockState(pos.relative(Direction.UP, i)).isAir()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        World world = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (pos.y() >= world.worldHeight().getMaxBuildHeight() - TOP) {
            return null;
        }
        for (int i = MIDDLE; i <= TOP; i++) {
            if (!world.getBlock(pos.relative(Direction.UP, i)).canBeReplaced(context)) {
                return null;
            }
        }
        return stateFor(state, BOTTOM, MIN_AGE);
    }

    // 底段泡在水里才活得下去，上两段校验同株连接
    @Override
    public boolean canSurvive(Object thisBlock, Object[] args) {
        ImmutableBlockState state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        if (state == null || state.isEmpty()) {
            return false;
        }
        int segment = segmentOf(state);
        Object level = args[1];
        Object pos = args[2];
        if (segment == BOTTOM) {
            return WaterStates.isWater(BlockGetterProxy.INSTANCE.getFluidState(level, pos));
        }
        if (segment == MIDDLE) {
            return isSameStalk(level, LocationUtils.above(pos), TOP)
                    && isSameStalk(level, LocationUtils.below(pos), BOTTOM);
        }
        return isSameStalk(level, LocationUtils.below(pos), MIDDLE);
    }

    // 分流与源水是两个不同的 Fluid 实例 只比 WATER 会把流动的水判成没水 稻子就种不下去
    // 含水底段排水流 tick，同时维持三段联动破坏
    @Override
    public Object updateShape(Object thisBlock, Object[] args) {
        Object blockState = args[0];
        ImmutableBlockState state = BlockStateUtils.getOptionalCustomBlockState(blockState).orElse(null);
        if (state == null || state.isEmpty() || state.owner().value() != super.blockDefinition) {
            return blockState;
        }
        int segment = segmentOf(state);
        if (segment == BOTTOM) {
            if (VersionHelper.isOrAbove1_21_2) {
                ScheduledTickAccessProxy.INSTANCE.scheduleTick$1(args[SHAPE_TICK_TARGET], args[SHAPE_POS], FluidsProxy.WATER, WATER_TICK_DELAY);
            } else {
                LevelAccessorProxy.INSTANCE.scheduleTick$1(args[SHAPE_TICK_TARGET], args[SHAPE_POS], FluidsProxy.WATER, WATER_TICK_DELAY);
            }
        }
        Object direction = args[updateShape$direction];
        Object level = args[updateShape$level];
        Object blockPos = args[updateShape$blockPos];
        if (direction == DirectionProxy.UP && segment < TOP) {
            if (!isSameStalk(level, LocationUtils.above(blockPos), segment + 1)) {
                playBreakEffect(state, blockPos, level);
                return segment == BOTTOM ? BlocksProxy.WATER$defaultState : BlocksProxy.AIR$defaultState;
            }
        } else if (direction == DirectionProxy.DOWN && segment > BOTTOM) {
            if (!isSameStalk(level, LocationUtils.below(blockPos), segment - 1)) {
                playBreakEffect(state, blockPos, level);
                return BlocksProxy.AIR$defaultState;
            }
        }
        return blockState;
    }

    private static void playBreakEffect(ImmutableBlockState customState, Object blockPos, Object level) {
        BlockPos pos = LocationUtils.fromBlockPos(blockPos);
        World world = BukkitAdaptor.adapt(LevelProxy.INSTANCE.getWorld(level));
        WorldPosition position = new WorldPosition(world, Vec3d.atCenterOf(pos));
        var sound = net.kaleidoscope.lib.block.BlockSoundAccess.breakSound(customState.settings().sounds());
        if (sound != null) world.playBlockSound(position, sound);
        LevelAccessorProxy.INSTANCE.levelEvent(level, WorldEvents.BLOCK_BREAK_EFFECT, blockPos, customState.customBlockState().registryId());
    }

    @Override
    public Object playerWillDestroy(Object thisBlock, Object[] args) {
        Object player = args[3];
        Object state = args[2];
        ImmutableBlockState blockState = BlockStateUtils.getOptionalCustomBlockState(state).orElse(null);
        if (blockState == null || blockState.isEmpty()) {
            return state;
        }
        BukkitServerPlayer serverPlayer = BukkitAdaptor.adapt(ServerPlayerProxy.INSTANCE.getBukkitEntity(player));
        if (serverPlayer == null) {
            return state;
        }
        Item item = serverPlayer.getItemInHand(InteractionHand.MAIN_HAND);
        if (serverPlayer.canInstabuild() || !BlockStateUtils.isCorrectTool(blockState, item)) {
            preventDropFromBasePart(args[0], args[1], blockState, player);
        }
        return state;
    }

    private void preventDropFromBasePart(Object level, Object pos, ImmutableBlockState state, Object player) {
        int segment = segmentOf(state);
        if (segment == BOTTOM) {
            return;
        }
        Object basePos = LocationUtils.below(pos, segment);
        Object baseRaw = BlockGetterProxy.INSTANCE.getBlockState(level, basePos);
        ImmutableBlockState baseState = BlockStateUtils.getOptionalCustomBlockState(baseRaw).orElse(null);
        if (baseState == null || baseState.isEmpty()
                || baseState.owner().value() != super.blockDefinition
                || segmentOf(baseState) != BOTTOM) {
            return;
        }
        LevelWriterProxy.INSTANCE.setBlock(
                level,
                basePos,
                BlocksProxy.WATER$defaultState,
                UpdateFlags.UPDATE_NEIGHBORS | UpdateFlags.UPDATE_CLIENTS | UpdateFlags.UPDATE_SUPPRESS_DROPS
        );
        LevelUtils.levelEvent(level, player, WorldEvents.BLOCK_BREAK_EFFECT, basePos, baseState.customBlockState().registryId());
    }

    // 放置时一次性写好干燥的上两段，避免半空水闪烁
    @Override
    public void placeMultiState(Object thisBlock, Object[] args) {
        Object level = args[0];
        Object bottomPos = args[1];
        ImmutableBlockState bottom = BlockStateUtils.getOptionalCustomBlockState(args[2]).orElse(null);
        if (bottom == null) {
            return;
        }
        int age = ageOf(bottom);
        for (int segment = MIDDLE; segment < SEGMENTS; segment++) {
            LevelWriterProxy.INSTANCE.setBlock(
                    level,
                    LocationUtils.above(bottomPos, segment),
                    stateFor(bottom, segment, age).customBlockState().minecraftState(),
                    UpdateFlags.UPDATE_ALL
            );
        }
    }

    @Override
    public void randomTick(Object thisBlock, Object[] args) {
        Object blockState = args[0];
        Object level = args[1];
        Object blockPos = args[2];
        ImmutableBlockState state = BlockStateUtils.getOptionalCustomBlockState(blockState).orElse(null);
        if (state == null || segmentOf(state) != BOTTOM) {
            return;
        }
        org.bukkit.World bukkitWorld = LevelProxy.INSTANCE.getWorld(level);
        BlockPos pos = LocationUtils.fromBlockPos(blockPos);
        playNightAmbience(bukkitWorld, pos);

        int age = ageOf(state);
        if (age >= MAX_AGE) {
            return;
        }
        int brightness = BlockAndLightGetterProxy.INSTANCE.getRawBrightness(level, blockPos, 0);
        if (brightness < this.minGrowLight || brightness > this.maxGrowLight) {
            return;
        }
        int after = age + this.baseGrowth;
        if (after < MAX_AGE && RandomUtils.generateRandomFloat(0, 1) < growChance(bukkitWorld, pos)) {
            after++;
        }
        if (after > age) {
            grow(level, blockPos, state, Math.min(after, MAX_AGE));
        }
    }

    // 鱼越多长得越快 与模组一致 speed + speed * log2(count)
    private float growChance(org.bukkit.World world, BlockPos pos) {
        if (this.extraGrowChance <= 0) {
            return this.extraGrowChance;
        }
        double multiplier = CropSettings.of(blockDefinition).special().booster();
        if (multiplier == 0) return this.extraGrowChance;
        int boosters = this.boosterCache.countAround(world, pos.x(), pos.y(), pos.z(), this.boosterRadius);
        if (boosters <= 0) {
            return this.extraGrowChance;
        }
        return this.extraGrowChance * (1f + (float) (multiplier * Math.log(boosters) / Math.log(2)));
    }

    // 每次随机 tick 必响会让一大片田叠成噪音 概率下采样又会断断续续
    // 走 SoundCluster 按网格聚合 密的田更饱满但不会更吵
    private void playNightAmbience(org.bukkit.World world, BlockPos pos) {
        if (this.nightSound == null || world == null) {
            return;
        }
        long time = world.getTime();
        if (time < NIGHT_START || time > NIGHT_END) {
            return;
        }
        float bonus = this.soundCluster.accumulate(world, pos.x(), pos.y(), pos.z());
        if (bonus < 0) {
            return;
        }
        World ceWorld = BukkitAdaptor.adapt(world);
        if (ceWorld == null) {
            return;
        }
        ceWorld.playBlockSound(
                new WorldPosition(ceWorld, Vec3d.atCenterOf(new BlockPos(pos.x(), pos.y() + 1, pos.z()))),
                this.nightSound,
                SOUND_VOLUME_BASE + RandomUtils.generateRandomFloat(0, SOUND_VOLUME_RANGE) + bonus,
                SOUND_PITCH_BASE + RandomUtils.generateRandomFloat(0, SOUND_PITCH_RANGE)
        );
    }

    // 三段共用一个 age 上两段只是同一株的渲染 必须跟着底部一起改 否则模型会断层
    private boolean grow(Object level, Object bottomPos, ImmutableBlockState bottomState, int age) {
        ImmutableBlockState grown = stateFor(bottomState, BOTTOM, age);
        boolean success = VersionHelper.isOrAbove1_21_5
                ? CraftEventFactoryProxy.INSTANCE.handleBlockGrowEvent(level, bottomPos, grown.customBlockState().minecraftState(), UpdateFlags.UPDATE_CLIENTS)
                : CraftEventFactoryProxy.INSTANCE.handleBlockGrowEvent(level, bottomPos, grown.customBlockState().minecraftState());
        if (success) {
            writeUpperSegments(level, bottomPos, grown, age);
        }
        return success;
    }

    private void writeUpperSegments(Object level, Object bottomPos, ImmutableBlockState template, int age) {
        for (int segment = MIDDLE; segment < SEGMENTS; segment++) {
            Object segmentPos = LocationUtils.above(bottomPos, segment);
            if (!isSameStalk(level, segmentPos, segment)) {
                continue;
            }
            LevelWriterProxy.INSTANCE.setBlock(
                    level,
                    segmentPos,
                    stateFor(template, segment, age).customBlockState().minecraftState(),
                    UpdateFlags.UPDATE_CLIENTS
            );
        }
    }

    private boolean isSameStalk(Object level, Object pos, int segment) {
        ImmutableBlockState state = BlockStateUtils.getOptionalCustomBlockState(BlockGetterProxy.INSTANCE.getBlockState(level, pos)).orElse(null);
        return state != null && state.owner().value() == super.blockDefinition && segmentOf(state) == segment;
    }

    // 空桶抽走底段的水 整株一起没且不残留水方块
    @Override
    public Object pickupBlock(Object thisBlock, Object[] args) {
        Object level = args[PICKUP_LEVEL];
        Object pos = args[PICKUP_POS];
        ImmutableBlockState state = BlockStateUtils.getOptionalCustomBlockState(args[PICKUP_STATE]).orElse(null);
        if (state == null || segmentOf(state) != BOTTOM) {
            return ItemStackProxy.EMPTY;
        }
        LevelWriterProxy.INSTANCE.destroyBlock(level, pos, true);
        LevelWriterProxy.INSTANCE.setBlock(level, pos, BlocksProxy.AIR$defaultState, UpdateFlags.UPDATE_ALL);
        swingBucketHand(args);
        return ItemStackProxy.INSTANCE.newInstance(ItemsProxy.WATER_BUCKET, 1);
    }

    // 服务端补一个动画包
    private static void swingBucketHand(Object[] args) {
        if (args[PICKUP_PLAYER] == null) {
            return;
        }
        if (!(EntityProxy.INSTANCE.getBukkitEntity(args[PICKUP_PLAYER]) instanceof org.bukkit.entity.Player player)) {
            return;
        }
        Hands.swing(player, player.getInventory().getItemInMainHand().getType() == Material.BUCKET
                ? EquipmentSlot.HAND
                : EquipmentSlot.OFF_HAND);
    }

    // 交给 CE 的含水行为出原版舀水音效
    @Override
    public Object getPickupSound(Object thisBlock, Object[] args) {
        return Optional.empty();
    }

    @Override
    public boolean isValidBonemealTarget(Object thisBlock, Object[] args) {
        return CropSettings.of(blockDefinition).boneMeal() && bottomOf(args[0], args[1], args[2])
                .filter(state -> ageOf(state) < MAX_AGE)
                .isPresent();
    }

    @Override
    public boolean isBonemealSuccess(Object thisBlock, Object[] args) {
        return true;
    }

    @Override
    public void performBonemeal(Object thisBlock, Object[] args) {
        if (!CropSettings.of(blockDefinition).boneMeal()) return;
        Object level = args[0];
        Object pos = args[2];
        ImmutableBlockState clicked = BlockStateUtils.getOptionalCustomBlockState(args[3]).orElse(null);
        if (clicked == null) {
            return;
        }
        int segment = segmentOf(clicked);
        Object bottomPos = segment == BOTTOM ? pos : LocationUtils.below(pos, segment);
        ImmutableBlockState bottom = BlockStateUtils.getOptionalCustomBlockState(BlockGetterProxy.INSTANCE.getBlockState(level, bottomPos)).orElse(null);
        if (bottom == null || bottom.owner().value() != super.blockDefinition) {
            return;
        }
        int age = ageOf(bottom);
        if (age >= MAX_AGE) {
            return;
        }
        org.bukkit.World bukkitWorld = LevelProxy.INSTANCE.getWorld(level);
        World world = BukkitAdaptor.adapt(bukkitWorld);
        int bonus = this.boneMealBonus.getInt(SimpleContext.of(ContextHolder.builder()
                .withParameter(DirectContextParameters.CUSTOM_BLOCK_STATE, bottom)
                .withParameter(DirectContextParameters.POSITION,
                        new WorldPosition(world, Vec3d.atCenterOf(LocationUtils.fromBlockPos(bottomPos))))
                .build()));
        int after = Math.min(age + bonus, MAX_AGE);
        if (after > age && grow(level, bottomPos, bottom, after)) {
            emitBoneMealParticles(bukkitWorld, LocationUtils.fromBlockPos(pos), clicked);
        }
    }

    // 视觉方块不是原版可施肥方块时 客户端收到 levelEvent 也不会自己出粒子 必须服务端补发
    private void emitBoneMealParticles(org.bukkit.World world, BlockPos pos, ImmutableBlockState clicked) {
        Object visualState = clicked.visualBlockState().minecraftState();
        if (BonemealableBlockProxy.CLASS.isInstance(BlockStateUtils.getBlockOwner(visualState))) {
            return;
        }
        Particles.emit(world, Particle.HAPPY_VILLAGER, pos.x() + 0.5, pos.y() + 0.5, pos.z() + 0.5,
                BONE_MEAL_PARTICLE_COUNT, BONE_MEAL_PARTICLE_SPREAD, BONE_MEAL_PARTICLE_SPREAD, BONE_MEAL_PARTICLE_SPREAD,
                0, null);
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        Player player = context.getPlayer();
        if (player == null || player.isAdventureMode()) {
            return InteractionResult.PASS;
        }
        if (context.getHand() != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (this.harvestRules.isBlocked(context.getItem())) {
            return InteractionResult.PASS;
        }
        if (!harvest(context.getLevel(), context.getClickedPos(), state, player)) {
            return InteractionResult.PASS;
        }
        player.swingHand(InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    @Override
    public BlockPos rootPos(World world, BlockPos pos, ImmutableBlockState state) {
        int segment = segmentOf(state);
        return segment == BOTTOM ? pos : new BlockPos(pos.x(), pos.y() - segment, pos.z());
    }

    // 三段共用一个 age 收割一律归到底段 整株一起重置
    @Override
    public boolean harvest(World world, BlockPos pos, ImmutableBlockState state, Player player) {
        return harvest(world, pos, state, player, false);
    }

    @Override
    public boolean harvestWithSickle(World world, BlockPos pos, ImmutableBlockState state, Player player) {
        return harvest(world, pos, state, player, true);
    }

    private boolean harvest(World world, BlockPos pos, ImmutableBlockState state, Player player, boolean sickle) {
        var rule = CropSettings.of(state);
        if (!rule.allow(sickle)) return false;
        BlockPos bottomPos = rootPos(world, pos, state);
        if (!InteractGuard.canBreak(player, world, bottomPos.x(), bottomPos.y(), bottomPos.z())) {
            return false;
        }
        Object level = world.minecraftWorld();
        Object nmsBottomPos = LocationUtils.toBlockPos(bottomPos);
        ImmutableBlockState bottom = BlockStateUtils.getOptionalCustomBlockState(
                BlockGetterProxy.INSTANCE.getBlockState(level, nmsBottomPos)).orElse(null);
        if (bottom == null || bottom.owner().value() != super.blockDefinition
                || !this.harvestRules.isMatureAge(ageOf(bottom))) {
            return false;
        }
        this.harvestRules.logBreak(world, bottomPos, player);
        WorldPosition position = new WorldPosition(world, Vec3d.atCenterOf(bottomPos));
        int resetAge = rule.reset(sickle, sickle ? MIN_AGE : this.harvestRules.resetAge(), MAX_AGE);
        ImmutableBlockState reset = stateFor(bottom, BOTTOM, resetAge);
        if (BlockStateUtils.getNullableCustomBlockState(BlockGetterProxy.INSTANCE.getBlockState(level, nmsBottomPos)) != bottom
                || !LevelWriterProxy.INSTANCE.setBlock(level, nmsBottomPos,
                reset.customBlockState().minecraftState(), UpdateFlags.UPDATE_CLIENTS)) return false;
        writeUpperSegments(level, nmsBottomPos, reset, resetAge);
        if (sickle) this.harvestRules.dropSickleLoot(world, position, bottom, player);
        else this.harvestRules.dropLoot(world, position, bottom, player);
        this.harvestRules.playSound(world, position);
        return true;
    }

    // 骨粉可能点在任意一段上 统一回到底部判断
    private Optional<ImmutableBlockState> bottomOf(Object level, Object pos, Object blockState) {
        ImmutableBlockState state = BlockStateUtils.getOptionalCustomBlockState(blockState).orElse(null);
        if (state == null) {
            return Optional.empty();
        }
        int segment = segmentOf(state);
        if (segment == BOTTOM) {
            return Optional.of(state);
        }
        return BlockStateUtils.getOptionalCustomBlockState(BlockGetterProxy.INSTANCE.getBlockState(level, LocationUtils.below(pos, segment)))
                .filter(bottom -> bottom.owner().value() == super.blockDefinition);
    }

    private static class Factory implements BlockBehaviorFactory<RiceCropBehavior> {
        private static final String[] GROW_SPEED = {"grow_speed", "grow-speed"};
        private static final String[] LIGHT_REQUIREMENT = {"light_requirement", "light-requirement"};
        private static final String[] MAX_LIGHT_REQUIREMENT = {"max_light_requirement", "max-light-requirement"};
        private static final String[] AGE_BONUS = {"bone_meal_age_bonus", "bone-meal-age-bonus"};
        private static final String[] BOOSTER_ENTITIES = {"booster_entities", "booster-entities"};
        private static final String[] BOOSTER_RADIUS = {"booster_radius", "booster-radius"};
        private static final String[] BOOSTER_CACHE_TICKS = {"booster_cache_ticks", "booster-cache-ticks"};
        private static final String[] BOOSTER_CACHE_MAX_CHUNKS = {"booster_cache_max_chunks", "booster-cache-max-chunks"};
        private static final String[] SOUND_MAX_CELLS = {"night_sound_max_cells", "night-sound-max-cells"};
        // 每世界的缓存上限 超了按时间戳砍掉较旧的一半 取值只影响内存占用不影响行为
        private static final int DEFAULT_CACHE_MAX_ENTRIES = 4096;
        private static final String[] NIGHT_SOUND = {"night_sound", "night-sound"};
        private static final String[] SOUND_CELL_SIZE = {"night_sound_cell_size", "night-sound-cell-size"};
        private static final String[] SOUND_COOLDOWN = {"night_sound_cooldown", "night-sound-cooldown"};
        private static final String[] SOUND_VOLUME_STEP = {"night_sound_volume_step", "night-sound-volume-step"};
        private static final String[] SOUND_MAX_BONUS = {"night_sound_max_bonus", "night-sound-max-bonus"};
        // 一个代表声源覆盖八格见方 与原版音效 16 格衰减半径匹配
        private static final int DEFAULT_CELL_SIZE = 8;
        // 同一格最短间隔两秒 一片田有多个格 错开之后整体是连续的
        private static final int DEFAULT_SOUND_COOLDOWN = 40;
        // 数量每翻十倍加这么多音量 取自声压的对数叠加
        private static final float DEFAULT_VOLUME_STEP = 0.15f;
        private static final float DEFAULT_MAX_BONUS = 0.4f;
        private static final float DEFAULT_GROW_SPEED = 0.0625f;
        private static final int DEFAULT_BOOSTER_RADIUS = 1;
        private static final int DEFAULT_BOOSTER_CACHE_TICKS = 2000;
        private static final int DEFAULT_HARVEST_RESET_AGE = 5;

        @Override
        public RiceCropBehavior create(BlockDefinition block, ConfigSection section) {
            var rule = CropSettings.of(block);
            section = rule.growthSection(section);
            String sound = BehaviorConfig.getString(section, null, NIGHT_SOUND);
            return new RiceCropBehavior(
                    block,
                    BlockBehaviorFactory.getProperty(section.path(), block, "stage", String.class),
                    (float) (section.getFloat(GROW_SPEED, DEFAULT_GROW_SPEED) * rule.growth()),
                    rule.light(section.getInt(LIGHT_REQUIREMENT)),
                    section.getInt(MAX_LIGHT_REQUIREMENT, 15),
                    section.getNumber(AGE_BONUS, ConfigConstants.CONSTANT_ONE),
                    sound == null ? null : Key.of(sound),
                    new SoundCluster(
                            BehaviorConfig.getInt(section, DEFAULT_CELL_SIZE, SOUND_CELL_SIZE),
                            BehaviorConfig.getInt(section, DEFAULT_SOUND_COOLDOWN, SOUND_COOLDOWN),
                            BehaviorConfig.getFloat(section, DEFAULT_VOLUME_STEP, SOUND_VOLUME_STEP),
                            BehaviorConfig.getFloat(section, DEFAULT_MAX_BONUS, SOUND_MAX_BONUS),
                            BehaviorConfig.getInt(section, DEFAULT_CACHE_MAX_ENTRIES, SOUND_MAX_CELLS)),
                    BehaviorConfig.getInt(section, DEFAULT_BOOSTER_RADIUS, BOOSTER_RADIUS),
                    new ChunkEntityCache(
                            boosterTypes(BehaviorConfig.getStringList(section, List.of(), BOOSTER_ENTITIES)),
                            BehaviorConfig.getInt(section, DEFAULT_BOOSTER_CACHE_TICKS, BOOSTER_CACHE_TICKS),
                            BehaviorConfig.getInt(section, DEFAULT_CACHE_MAX_ENTRIES, BOOSTER_CACHE_MAX_CHUNKS)),
                    CropHarvestRules.fromConfigWithoutAge(section, MIN_AGE, MAX_AGE, DEFAULT_HARVEST_RESET_AGE)
            );
        }

        private static Set<EntityType> boosterTypes(List<String> ids) {
            Set<EntityType> types = EnumSet.noneOf(EntityType.class);
            for (String id : ids) {
                String name = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
                try {
                    types.add(EntityType.valueOf(name.trim().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("rice_crop: 未知的加速生物 " + id);
                }
            }
            return types;
        }
    }
}
