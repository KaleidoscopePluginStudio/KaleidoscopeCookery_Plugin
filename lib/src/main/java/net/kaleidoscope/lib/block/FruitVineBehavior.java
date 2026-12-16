package net.kaleidoscope.lib.block;

import net.kaleidoscope.lib.recipe.CropSettings;
import net.kaleidoscope.lib.recipe.CropLoot;
import java.lang.reflect.Method;
import java.util.List;
import net.kaleidoscope.lib.item.Items;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.AbstractCanSurviveBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.DirectionUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.UpdateFlags;
import net.momirealms.craftengine.core.block.behavior.BonemealableBlock;
import net.momirealms.craftengine.core.block.behavior.RandomTickBlock;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.core.BlockPosProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelAccessorProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelWriterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.SupportTypeProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Constant-work native random-tick fruit vine behavior with bonemeal, berry harvesting, and shearing.
 */
public class FruitVineBehavior extends AbstractCanSurviveBlockBehavior implements RandomTickBlock, BonemealableBlock {
    public record Profile(String head, String body, String fruit, Direction growth, boolean cave) { }

    private static volatile Method randomAgeMethod;
    private static volatile Method randomDoubleMethod;
    private static volatile Method randomFloatMethod;
    private static volatile Method spreadMethod;
    private static volatile Method harvestedMethod;
    private static volatile Method beforeShearMethod;
    private static volatile Method shearedMethod;

    private final Profile profile;
    private final boolean head;

    public FruitVineBehavior(BlockDefinition block, boolean head, Profile profile) {
        super(block, 1);
        this.head = head;
        this.profile = profile;
    }

    public static FruitVineBehavior from(ImmutableBlockState state) {
        return state == null ? null : state.behavior().getFirst(FruitVineBehavior.class);
    }

    private static Object relative(Object pos, Direction direction) {
        return BlockPosProxy.INSTANCE.relative(pos, DirectionUtils.toNMSDirection(direction));
    }

    private static boolean berry(ImmutableBlockState state) {
        return state.get(state.<Boolean>getProperty("berries"));
    }

    private static ImmutableBlockState berries(ImmutableBlockState state, boolean value) {
        return state.with(state.<Boolean>getProperty("berries"), value);
    }

    private ImmutableBlockState part(boolean isHead, boolean hasBerries, Object level) {
        BlockDefinition block = CraftEngineBlocks.byId(Key.of(isHead ? this.profile.head() : this.profile.body()));
        if (block == null) {
            return null;
        }
        ImmutableBlockState state = berries(block.defaultState(), hasBerries);
        return isHead ? state.with(state.<Integer>getProperty("age"), randomAge(level)) : state;
    }

    private boolean vine(Object raw) {
        ImmutableBlockState state = BlockStateUtils.getNullableCustomBlockState(raw);
        if (state == null) {
            return false;
        }
        String id = state.owner().value().id().asString();
        return id.equals(this.profile.head()) || id.equals(this.profile.body());
    }

    public static boolean known(Location at) {
        return at.getWorld() != null
                && at.getBlockY() >= at.getWorld().getMinHeight()
                && at.getBlockY() < at.getWorld().getMaxHeight()
                && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                && Bukkit.isOwnedByCurrentRegion(at);
    }

    private static Location location(Object level, Object pos) {
        BlockPos p = LocationUtils.fromBlockPos(pos);
        return new Location(LevelProxy.INSTANCE.getWorld(level), p.x(), p.y(), p.z());
    }

    private static boolean ready(Object level, Object pos, ImmutableBlockState expected) {
        return known(location(level, pos))
                && BlockStateUtils.getNullableCustomBlockState(BlockGetterProxy.INSTANCE.getBlockState(level, pos)) == expected;
    }

    @Override
    public void onPlace(Object block, Object[] args) { }

    @Override
    protected boolean canSurvive(Object block, Object state, Object level, Object pos) {
        Object support = relative(pos, this.profile.growth().opposite());
        Object raw = BlockGetterProxy.INSTANCE.getBlockState(level, support);
        return vine(raw) || BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isFaceSturdy(
                raw, level, support, DirectionUtils.toNMSDirection(this.profile.growth()), SupportTypeProxy.FULL);
    }

    @Override
    public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        Object level = context.getLevel().minecraftWorld();
        Object pos = LocationUtils.toBlockPos(context.getClickedPos());
        if (!known(location(level, pos))) {
            return null;
        }
        return part(!vine(BlockGetterProxy.INSTANCE.getBlockState(level, relative(pos, this.profile.growth()))), false, level);
    }

    @Override
    public Object updateShape(Object block, Object[] args) {
        ImmutableBlockState state = BlockStateUtils.getNullableCustomBlockState(args[0]);
        if (from(state) != this) {
            return args[0];
        }
        Direction direction = DirectionUtils.fromNMSDirection(args[updateShape$direction]);
        Object level = args[updateShape$level];
        Object pos = args[updateShape$blockPos];
        if (direction == this.profile.growth().opposite() && !canSurvive(block, args[0], level, pos)) {
            LevelAccessorProxy.INSTANCE.scheduleTick$0(level, pos, block, 1);
        }
        if (direction == this.profile.growth() && this.head == vine(args[updateShape$neighborState])) {
            ImmutableBlockState converted = part(!this.head, this.profile.cave() && berry(state), level);
            if (converted != null) {
                return converted.customBlockState().minecraftState();
            }
        }
        return args[0];
    }

    @Override
    public boolean canRandomlyTick(ImmutableBlockState state) {
        return this.head && state.get(state.<Integer>getProperty("age")) < 25;
    }

    @Override
    public void randomTick(Object block, Object[] args) {
        ImmutableBlockState state = BlockStateUtils.getNullableCustomBlockState(args[0]);
        if (from(state) != this || !canRandomlyTick(state) || !ready(args[1], args[2], state)) {
            return;
        }
        if (randomDouble(args[3]) >= CropSettings.of(state).chance(0.1)) {
            return;
        }
        Object target = relative(args[2], this.profile.growth());
        if (!known(location(args[1], target))
                || !BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isAir(BlockGetterProxy.INSTANCE.getBlockState(args[1], target))) {
            return;
        }
        boolean fruit = this.profile.cave() ? randomFloat(args[1]) < CropSettings.of(state).special().fruitChance(0.11f) : berry(state);
        ImmutableBlockState next = berries(state, fruit)
                .with(state.<Integer>getProperty("age"), state.get(state.<Integer>getProperty("age")) + 1);
        handleSpread(args[1], args[2], target, next.customBlockState().minecraftState());
    }

    @Override
    public boolean isValidBonemealTarget(Object block, Object[] args) {
        ImmutableBlockState state = BlockStateUtils.getNullableCustomBlockState(args[2]);
        return from(state) == this && CropSettings.of(state).boneMeal()
                && (!berry(state) || !this.profile.cave() && CropSettings.of(state).hand());
    }

    @Override
    public boolean isBonemealSuccess(Object block, Object[] args) {
        return true;
    }

    @Override
    public void performBonemeal(Object block, Object[] args) {
        ImmutableBlockState state = BlockStateUtils.getNullableCustomBlockState(args[3]);
        if (from(state) != this || !ready(args[0], args[2], state)) {
            return;
        }
        boolean harvest = berry(state);
        if (!CropSettings.of(state).boneMeal() || harvest && (this.profile.cave() || !CropSettings.of(state).hand())) {
            return;
        }
        Object next = berries(state, !harvest).customBlockState().minecraftState();
        if (!LevelWriterProxy.INSTANCE.setBlock(args[0], args[2], next, UpdateFlags.UPDATE_CLIENTS)) {
            return;
        }
        if (harvest) {
            ItemStack fruit = Items.create(this.profile.fruit(), 1);
            harvested(args[0], args[2], null, next, fruit == null ? List.of() : CropLoot.adjust(state, false, List.of(fruit)));
        }
    }

    @Override
    public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext context, ImmutableBlockState state) {
        return this.head && canRandomlyTick(state) && "minecraft:shears".equals(context.getItem().id().asString());
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        if (context.getPlayer() == null) {
            return InteractionResult.PASS;
        }
        Player actor = (Player) context.getPlayer().platformPlayer();
        Object level = context.getLevel().minecraftWorld();
        Object pos = LocationUtils.toBlockPos(context.getClickedPos());
        Location at = location(level, pos);
        if (!isActorReady(actor, at) || !ready(level, pos, state)) {
            return InteractionResult.FAIL;
        }
        EquipmentSlot slot = context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        Location before = actor.getLocation();
        ItemStack held = actor.getInventory().getItem(slot).clone();
        boolean secondary = actor.isSneaking()
                && (!actor.getInventory().getItemInMainHand().isEmpty() || !actor.getInventory().getItemInOffHand().isEmpty());
        boolean shear = this.head
                && "minecraft:shears".equals(Items.id(held))
                && canRandomlyTick(state)
                && (secondary || context.getHand() == InteractionHand.OFF_HAND || !berry(state));
        if (!shear && (context.getHand() != InteractionHand.MAIN_HAND || secondary)) {
            return InteractionResult.PASS;
        }
        if (!shear && (!berry(state) || !CropSettings.of(state).hand())) {
            return InteractionResult.PASS;
        }
        if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, at)
                || !same(actor, at, before, held, slot, state)) {
            return InteractionResult.FAIL;
        }
        if (shear) {
            beforeShear(actor, pos, held);
            if (!same(actor, at, before, held, slot, state)) {
                return InteractionResult.FAIL;
            }
            ImmutableBlockState next = state.with(state.<Integer>getProperty("age"), 25);
            if (!CraftEngineBlocks.place(at, next, false)) {
                return InteractionResult.FAIL;
            }
            sheared(level, pos, actor, next.customBlockState().minecraftState(), state.visualBlockState().minecraftState());
            context.getItem().hurtAndBreak(
                    1, context.getPlayer(),
                    context.getHand() == InteractionHand.MAIN_HAND
                            ? net.momirealms.craftengine.core.entity.EquipmentSlot.MAINHAND
                            : net.momirealms.craftengine.core.entity.EquipmentSlot.OFFHAND);
        } else {
            ItemStack fruit = Items.create(this.profile.fruit(), 1);
            if (fruit == null) {
                return InteractionResult.FAIL;
            }
            PlayerHarvestBlockEvent event = new PlayerHarvestBlockEvent(
                    actor, at.getBlock(), EquipmentSlot.HAND, CropLoot.adjust(state, false, List.of(fruit)));
            event.callEvent();
            if (event.isCancelled() || !same(actor, at, before, held, slot, state)) {
                return InteractionResult.FAIL;
            }
            ImmutableBlockState next = berries(state, false);
            if (!CraftEngineBlocks.place(at, next, false)) {
                return InteractionResult.FAIL;
            }
            harvested(level, pos, actor, next.customBlockState().minecraftState(), event.getItemsHarvested());
        }
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    @Override
    public InteractionResult useWithoutItem(UseOnContext context, ImmutableBlockState state) {
        return useOnBlock(context, state);
    }

    private static boolean isActorReady(Player actor, Location at) {
        return Bukkit.isOwnedByCurrentRegion(actor)
                && known(at)
                && actor.isValid()
                && !actor.isDead()
                && actor.getGameMode() != GameMode.SPECTATOR
                && actor.getWorld() == at.getWorld();
    }

    private static boolean same(Player actor, Location at, Location before, ItemStack held,
                                EquipmentSlot slot, ImmutableBlockState state) {
        return isActorReady(actor, at)
                && actor.getLocation().distanceSquared(before) == 0.0
                && actor.getInventory().getItem(slot).equals(held)
                && CraftEngineBlocks.getCustomBlockState(at.getBlock()) == state;
    }

    private static void ensureCompat() throws ReflectiveOperationException {
        if (randomAgeMethod == null) {
            Class<?> compat = Class.forName("net.kaleidoscope.lib.block.compat.FruitVineCompat");
            randomAgeMethod = compat.getMethod("randomAge", Object.class);
            randomDoubleMethod = compat.getMethod("randomDouble", Object.class);
            randomFloatMethod = compat.getMethod("randomFloat", Object.class);
            spreadMethod = compat.getMethod("handleSpread", Object.class, Object.class, Object.class, Object.class);
            harvestedMethod = compat.getMethod("harvested", Object.class, Object.class, Player.class, Object.class, List.class);
            beforeShearMethod = compat.getMethod("beforeShear", Player.class, Object.class, ItemStack.class);
            shearedMethod = compat.getMethod("sheared", Object.class, Object.class, Player.class, Object.class, Object.class);
        }
    }

    private static int randomAge(Object level) {
        try {
            ensureCompat();
            return (int) randomAgeMethod.invoke(null, level);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot sample vine age", error);
        }
    }

    private static double randomDouble(Object random) {
        try {
            ensureCompat();
            return (double) randomDoubleMethod.invoke(null, random);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot sample vine random double", error);
        }
    }

    private static float randomFloat(Object level) {
        try {
            ensureCompat();
            return (float) randomFloatMethod.invoke(null, level);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot sample vine random float", error);
        }
    }

    private static void handleSpread(Object level, Object sourcePos, Object targetPos, Object state) {
        try {
            ensureCompat();
            spreadMethod.invoke(null, level, sourcePos, targetPos, state);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot spread fruit vine", error);
        }
    }

    private static void harvested(Object level, Object pos, Player actor, Object replacement, List<ItemStack> drops) {
        try {
            ensureCompat();
            harvestedMethod.invoke(null, level, pos, actor, replacement, drops);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot dispatch vine harvest feedback", error);
        }
    }

    private static void beforeShear(Player actor, Object pos, ItemStack shears) {
        try {
            ensureCompat();
            beforeShearMethod.invoke(null, actor, pos, shears);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot dispatch vine shear criterion", error);
        }
    }

    private static void sheared(Object level, Object pos, Player actor, Object replacement, Object visualBefore) {
        try {
            ensureCompat();
            shearedMethod.invoke(null, level, pos, actor, replacement, visualBefore);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot dispatch vine shear feedback", error);
        }
    }
}
