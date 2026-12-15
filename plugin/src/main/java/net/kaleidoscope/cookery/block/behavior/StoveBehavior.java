package net.kaleidoscope.cookery.block.behavior;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;
import net.kaleidoscope.cookery.util.InventoryUtils;

import net.kaleidoscope.cookery.block.entity.StoveController;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviorFactory;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.entity.EquipmentSlot;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelWriterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.material.FluidStateProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.material.FluidsProxy;
import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.Hands;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.item.ItemMatch;
import net.kaleidoscope.cookery.item.KitchenShovel;

public class StoveBehavior extends BukkitBlockBehavior implements EntityBlock {
    public static final BlockBehaviorFactory<StoveBehavior> FACTORY = new Factory();

    private static final Key[] SHOVELS = {
            ItemKeys.WOODEN_SHOVEL, ItemKeys.STONE_SHOVEL, ItemKeys.IRON_SHOVEL,
            ItemKeys.GOLDEN_SHOVEL, ItemKeys.DIAMOND_SHOVEL, ItemKeys.NETHERITE_SHOVEL
    };

    private static final Key IGNITE_FIRE_CHARGE_SOUND = Key.of("minecraft:item.firecharge.use");
    private static final Key IGNITE_FLINT_SOUND = Key.of("minecraft:item.flintandsteel.use");
    private static final Key EXTINGUISH_SOUND = Key.of("minecraft:block.fire.extinguish");
    private static final float SOUND_VOLUME = 1.0f;
    private static final float SOUND_PITCH = 1.0f;

    public Key kitchenShovelItem = ItemKeys.KITCHEN_SHOVEL;
    public Key kitchenShovelOilModel = ItemKeys.KITCHEN_SHOVEL_OIL_MODEL;
    public int particleInterval = 20;
    public int particleCount = 3;

    private static final class NativeEnv {
        static final MethodHandle RAIN_AT;
        static final MethodHandle PROJECTILE_ALLOWED;
        static final MethodHandle HIT_POSITION;
        static final MethodHandle ON_FIRE;

        static {
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> level = Class.forName("net.minecraft.world.level.Level");
                Class<?> pos = Class.forName("net.minecraft.core.BlockPos");
                RAIN_AT = lookup.unreflect(level.getMethod("isRainingAt", pos));
                Class<?> projectile = Class.forName("net.minecraft.world.entity.projectile.Projectile");
                Method allowed;
                try {
                    allowed = projectile.getMethod("mayInteract", Class.forName("net.minecraft.server.level.ServerLevel"), pos);
                } catch (NoSuchMethodException older) {
                    allowed = projectile.getMethod("mayInteract", level, pos);
                }
                PROJECTILE_ALLOWED = lookup.unreflect(allowed);
                HIT_POSITION = lookup.unreflect(Class.forName("net.minecraft.world.phys.BlockHitResult").getMethod("getBlockPos"));
                ON_FIRE = lookup.unreflect(Class.forName("net.minecraft.world.entity.Entity").getMethod("isOnFire"));
            } catch (ReflectiveOperationException error) {
                throw new ExceptionInInitializerError(new IllegalStateException("Native stove environment API unavailable", error));
            }
        }
    }

    private Property<Boolean> litProperty;
    private Property<Direction> facingProperty;
    private int controllerId;

    public StoveBehavior(BlockDefinition blockDefinition, Property<Boolean> litProperty) {
        super(blockDefinition);
        this.litProperty = litProperty;
    }

    @Override
    public BlockEntityController createBlockEntityController(BlockEntity blockEntity) {
        return new StoveController(blockEntity, this);
    }

    @Override
    public void initControllerId(int id) {
        this.controllerId = id;
    }

    public Property<Boolean> getLitProperty() {
        return litProperty;
    }

    public Property<Direction> getFacingProperty() {
        return facingProperty;
    }

    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        // Keep the configured initial flame. Replacing a stove never rewrites existing placed states.
        return facingProperty == null ? state : state.with(facingProperty, context.getHorizontalDirection().opposite());
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (!InteractGuard.canInteract(player, context.getLevel(), context.getClickedPos())) {
            return InteractionResult.PASS;
        }
        // 只处理主手那次调用 避免主副手各触发一次
        if (context.getHand() == InteractionHand.OFF_HAND) {
            return InteractionResult.PASS;
        }

        // 点火 打火石/火焰弹 工具副手优先
        InteractionHand igniteHand = Hands.toolHand(player, this::isIgniteItem);
        Item igniteItem = player.getItemInHand(igniteHand);
        if (!state.get(litProperty) && isIgniteItem(igniteItem)) {
            return handleIgnite(context, state, player, igniteHand, igniteItem);
        }

        // 熄火 铲子 工具副手优先
        if (state.get(litProperty)) {
            InteractionHand extHand = Hands.toolHand(player, this::isExtinguishItem);
            Item extItem = player.getItemInHand(extHand);
            if (isExtinguishItem(extItem)) {
                return handleExtinguish(context, state, player, extHand);
            }
        }
        return InteractionResult.PASS;
    }

    private InteractionResult handleIgnite(UseOnContext context, ImmutableBlockState state, Player player,
                                          InteractionHand hand, Item igniteItem) {
        ImmutableBlockState newState = state.with(litProperty, true);

        LevelWriterProxy.INSTANCE.setBlock(
                context.getLevel().minecraftWorld(),
                LocationUtils.toBlockPos(context.getClickedPos()),
                newState.customBlockState().minecraftState(),
                3
        );

        boolean fireCharge = ItemMatch.is(igniteItem, ItemKeys.FIRE_CHARGE);
        KaleidoscopeAdvancements.recordEvent(player, "lit_the_stove");
        context.getLevel().playBlockSound(
                new Vec3d(context.getClickedPos().x() + 0.5, context.getClickedPos().y() + 0.5, context.getClickedPos().z() + 0.5),
                fireCharge ? IGNITE_FIRE_CHARGE_SOUND : IGNITE_FLINT_SOUND,
                SOUND_VOLUME, .8f + java.util.concurrent.ThreadLocalRandom.current().nextFloat() * .4f);
        if (fireCharge) {
            InventoryUtils.shrinkHeld(player, igniteItem, 1);
        } else {
            igniteItem.hurtAndBreak(1, player, hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
        }

        player.swingHand(hand);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private InteractionResult handleExtinguish(UseOnContext context, ImmutableBlockState state, Player player, InteractionHand hand) {
        Item tool = player.getItemInHand(hand);
        if (KitchenShovel.is(tool, kitchenShovelItem) && KitchenShovel.hasOil(tool, kitchenShovelOilModel))
            KitchenShovel.setHasOil(tool, false, kitchenShovelItem, kitchenShovelOilModel);
        ImmutableBlockState newState = state.with(litProperty, false);
        LevelWriterProxy.INSTANCE.setBlock(
                context.getLevel().minecraftWorld(),
                LocationUtils.toBlockPos(context.getClickedPos()),
                newState.customBlockState().minecraftState(),
                3
        );
        context.getLevel().playBlockSound(
                new Vec3d(context.getClickedPos().x() + 0.5, context.getClickedPos().y() + 0.5, context.getClickedPos().z() + 0.5),
                EXTINGUISH_SOUND,
                .5f, 2.6f + (java.util.concurrent.ThreadLocalRandom.current().nextFloat() - java.util.concurrent.ThreadLocalRandom.current().nextFloat()) * .8f
        );
        tool.hurtAndBreak(1, player, hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
        player.swingHand(hand);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private boolean isIgniteItem(Item item) {
        return ItemMatch.is(item, ItemKeys.FLINT_AND_STEEL) || ItemMatch.is(item, ItemKeys.FIRE_CHARGE);
    }

    @Override
    public void handlePrecipitation(Object thisBlock, Object[] args) {
        Object blockState = args[0];
        Object level = args[1];
        Object pos = args[2];
        Object precipitation = args[3];

        var optionalCustomState = BlockStateUtils.getOptionalCustomBlockState(blockState);
        if (optionalCustomState.isEmpty()) {
            return;
        }

        ImmutableBlockState state = optionalCustomState.get();
        // Source-style definitions use random ticks; keep precipitation compatibility for older kitchen packs.
        if (state.settings().isRandomlyTicking()) return;
        if (!state.get(litProperty)) {
            return;
        }

        if (precipitation != null && precipitation.toString().equals("RAIN")) {
            extinguishStove(level, pos, state);
        }
    }

    @Override
    public void neighborChanged(Object thisBlock, Object[] args) {
        Object blockState = args[0];
        Object level = args[1];
        Object blockPos = args[2];

        var optionalCustomState = BlockStateUtils.getOptionalCustomBlockState(blockState);
        if (optionalCustomState.isEmpty()) {
            return;
        }

        ImmutableBlockState state = optionalCustomState.get();
        if (!state.get(litProperty)) {
            return;
        }

        Object abovePos = LocationUtils.above(blockPos);
        Object aboveBlockState = BlockGetterProxy.INSTANCE.getBlockState(level, abovePos);
        if (aboveBlockState != null) {
            Object fluidState = BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.getFluidState(aboveBlockState);
            if (fluidState != null) {
                Object fluidType = FluidStateProxy.INSTANCE.getType(fluidState);
                if (fluidType == FluidsProxy.WATER || fluidType == FluidsProxy.FLOWING_WATER) {
                    extinguishStove(level, blockPos, state);
                }
            }
        }
    }

    private void extinguishStove(Object level, Object pos, ImmutableBlockState state) {
        ImmutableBlockState newState = state.with(litProperty, false);
        LevelWriterProxy.INSTANCE.setBlock(
                level,
                pos,
                newState.customBlockState().minecraftState(),
                3
        );
        var at = LocationUtils.fromBlockPos(pos);
        net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy.INSTANCE.getWorld(level)
                .playSound(new org.bukkit.Location(net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy.INSTANCE.getWorld(level), at.x()+.5, at.y()+.5, at.z()+.5),
                        org.bukkit.Sound.BLOCK_FIRE_EXTINGUISH, 1, 1);
    }

    @Override public void randomTick(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        if (state == null || !state.get(litProperty)) return;
        try {
            if ((boolean) NativeEnv.RAIN_AT.invoke(args[1], LocationUtils.above(args[2]))) extinguishStove(args[1], args[2], state);
        } catch (Throwable error) {
            if (error instanceof Error err) throw err;
            throw new IllegalStateException("Cannot check stove rain", error);
        }
    }

    @Override public void onProjectileHit(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[1]).orElse(null);
        if (state == null || state.get(litProperty)) return;
        try {
            if (!(EntityProxy.INSTANCE.getBukkitEntity(args[3]) instanceof org.bukkit.entity.Projectile projectile)
                    || !org.bukkit.Bukkit.isOwnedByCurrentRegion(projectile) || !(boolean) NativeEnv.ON_FIRE.invoke(args[3])) return;
            Object pos = NativeEnv.HIT_POSITION.invoke(args[2]); var at = LocationUtils.fromBlockPos(pos);
            var world = net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy.INSTANCE.getWorld(args[0]);
            var location = new org.bukkit.Location(world, at.x(), at.y(), at.z());
            if (!org.bukkit.Bukkit.isOwnedByCurrentRegion(location) || !(boolean) NativeEnv.PROJECTILE_ALLOWED.invoke(args[3], args[0], pos)) return;
            var cause = projectile instanceof org.bukkit.entity.Fireball ? org.bukkit.event.block.BlockIgniteEvent.IgniteCause.FIREBALL : org.bukkit.event.block.BlockIgniteEvent.IgniteCause.ARROW;
            if (!new org.bukkit.event.block.BlockIgniteEvent(location.getBlock(), cause, projectile).callEvent()) return;
            if (BlockGetterProxy.INSTANCE.getBlockState(args[0], pos) != args[1]) return;
            if (LevelWriterProxy.INSTANCE.setBlock(args[0], pos, state.with(litProperty, true).customBlockState().minecraftState(), 3)
                    && projectile.getShooter() instanceof org.bukkit.entity.Player shooter)
                net.kaleidoscope.cookery.util.FoliaUtil.runEntity(shooter, () -> KaleidoscopeAdvancements.recordEvent(
                        net.momirealms.craftengine.bukkit.api.BukkitAdaptor.adapt(shooter), "lit_the_stove"));
        } catch (Throwable error) {
            if (error instanceof Error err) throw err;
            throw new IllegalStateException("Cannot ignite stove from projectile", error);
        }
    }

    private boolean isExtinguishItem(Item item) {
        Key itemId = item.id();
        for (Key shovel : SHOVELS) {
            if (shovel.equals(itemId)) {
                return true;
            }
        }
        return KitchenShovel.is(item, kitchenShovelItem);
    }

    private static class Factory implements BlockBehaviorFactory<StoveBehavior> {
        @Override
        public StoveBehavior create(BlockDefinition block, ConfigSection section) {
            StoveBehavior behavior = new StoveBehavior(
                    block,
                    BlockBehaviorFactory.getProperty(section.path(), block, "lit", Boolean.class)
            );
            // facing 用于决定火焰贴在哪一面 可能不存在 缺失时火焰落在中心
            behavior.facingProperty = BlockBehaviorFactory.getOptionalProperty(block, "facing", Direction.class);
            behavior.kitchenShovelItem = Key.of(BehaviorConfig.getString(section, behavior.kitchenShovelItem.asString(), "extinguish_kitchen_shovel_item", "extinguish-kitchen-shovel-item"));
            behavior.kitchenShovelOilModel = Key.of(BehaviorConfig.getString(section, behavior.kitchenShovelOilModel.asString(), "shovel_oil_model", "shovel-oil-model"));
            behavior.particleInterval = BehaviorConfig.getInt(section, behavior.particleInterval, "particle_interval", "particle-interval");
            behavior.particleCount = BehaviorConfig.getInt(section, behavior.particleCount, "particle_count", "particle-count");
            return behavior;
        }
    }
}
