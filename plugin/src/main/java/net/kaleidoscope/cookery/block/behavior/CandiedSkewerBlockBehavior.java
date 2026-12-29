package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.cookery.util.BehaviorConfig;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.lib.recipe.ItemPolicy;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.BlockShape;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviorFactory;
import net.momirealms.craftengine.core.block.property.IntegerProperty;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.loot.function.LootFunctions;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

/**
 * Generic stackable candied skewer block behavior (upright and side placements).
 * Supports stacking with matching skewer item, single extraction with empty/other hand,
 * full count drop on break, and no collision.
 */
public final class CandiedSkewerBlockBehavior extends BukkitBlockBehavior implements BlockShape {
    public static final Key TYPE = Key.of("kaleidoscopecookery:candied_skewer_block");
    public static final Key DROP_LOOT = Key.of("kaleidoscopecookery:candied_skewer_drop");
    public static final BlockBehaviorFactory<CandiedSkewerBlockBehavior> FACTORY = new Factory();

    private static final Object UPRIGHT = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0, 0, 0, 1, 1.25, 1));
    private static final Object LARGE = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(-.25, 0, -.25, 1.25, 1.25, 1.25));
    private static final Object SIDE = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0, 0, 0, 1, 1.5, 1));

    private final boolean upright;
    private final Key item;
    private final int maxCount;
    private final IntegerProperty countProperty;

    private CandiedSkewerBlockBehavior(BlockDefinition block, Key item, int maxCount, IntegerProperty countProperty, boolean upright) {
        super(block);
        this.upright = upright;
        this.item = item;
        this.maxCount = maxCount;
        this.countProperty = countProperty;
    }

    public Key item() {
        return this.item;
    }

    public int maxCount() {
        return this.maxCount;
    }

    public IntegerProperty countProperty() {
        return this.countProperty;
    }

    public static void registerLoot() {
        if (BuiltInRegistries.LOOT_FUNCTION_TYPE.getValue(DROP_LOOT) != null) {
            return;
        }
        LootFunctions.register(DROP_LOOT, section -> {
            String propertyName = section.getString("property", "count");
            return (item, ctx) -> {
                if (ItemUtils.isEmpty(item)) {
                    return item;
                }
                ImmutableBlockState state = ctx.getOptionalParameter(DirectContextParameters.CUSTOM_BLOCK_STATE).orElse(null);
                if (state == null) {
                    return item;
                }
                Property<Integer> prop = state.getProperty(propertyName);
                if (prop == null) {
                    CandiedSkewerBlockBehavior behavior = state.behavior().getFirst(CandiedSkewerBlockBehavior.class);
                    prop = behavior != null ? behavior.countProperty() : null;
                }
                if (prop == null) {
                    return item;
                }
                Integer count = state.get(prop);
                int amount = count == null ? 1 : Math.max(1, count);
                return item.copyWithCount(amount);
            };
        });
    }

    @Override
    public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext context, ImmutableBlockState state) {
        if (context.getPlayer() == null || context.getHand() != InteractionHand.MAIN_HAND) {
            return false;
        }
        Item held = context.getPlayer().getItemInHand(InteractionHand.MAIN_HAND);
        if (!held.id().equals(this.item)) {
            return false;
        }
        Integer count = state.get(this.countProperty);
        return count != null && count < this.maxCount;
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        return handleInteract(context, state);
    }

    @Override
    public InteractionResult useWithoutItem(UseOnContext context, ImmutableBlockState state) {
        return handleInteract(context, state);
    }

    private InteractionResult handleInteract(UseOnContext context, ImmutableBlockState state) {
        Player player = context.getPlayer();
        if (player == null || context.getHand() != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        org.bukkit.entity.Player actor = (org.bukkit.entity.Player) player.platformPlayer();
        BlockPos pos = context.getClickedPos();
        World world = (World) context.getLevel().platformWorld();
        Location at = new Location(world, pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !Bukkit.isOwnedByCurrentRegion(at)
                || !actor.isValid() || actor.isDead() || actor.getGameMode() == GameMode.SPECTATOR) {
            return InteractionResult.FAIL;
        }
        if (!InteractGuard.canInteract(player, context.getLevel(), pos)) {
            return InteractionResult.FAIL;
        }
        if (CraftEngineBlocks.getCustomBlockState(at.getBlock()) != state) {
            return InteractionResult.FAIL;
        }

        Item held = player.getItemInHand(InteractionHand.MAIN_HAND);
        int count = state.get(this.countProperty);

        if (held.id().equals(this.item)) {
            if (count >= this.maxCount) {
                return InteractionResult.PASS;
            }
            if (!ItemPolicy.placeable(this.item.asString())) return InteractionResult.FAIL;
            ImmutableBlockState next = state.with(this.countProperty, count + 1);
            if (!CraftEngineBlocks.place(at, next, false)) {
                return InteractionResult.FAIL;
            }
            world.playSound(at.clone().add(0.5, 0.5, 0.5), Sound.BLOCK_WOOD_PLACE, SoundCategory.BLOCKS, 1.0f, 1.0f);
            if (!player.canInstabuild()) {
                InventoryUtils.shrinkHeld(player, held, 1);
            }
            player.swingHand(InteractionHand.MAIN_HAND);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }

        if (count <= 1 && !InteractGuard.canBreak(player, context.getLevel(), pos.x(), pos.y(), pos.z())) {
            return InteractionResult.FAIL;
        }
        Item skewer = InventoryUtils.createOrEmpty(this.item);
        if (ItemUtils.isEmpty(skewer)) {
            return InteractionResult.FAIL;
        }
        boolean applied = count <= 1
                ? CraftEngineBlocks.remove(at.getBlock())
                : CraftEngineBlocks.place(at, state.with(this.countProperty, count - 1), false);
        if (!applied) {
            return InteractionResult.FAIL;
        }
        if (held.isEmpty()) {
            InventoryUtils.giveOrHold(player, InteractionHand.MAIN_HAND, skewer.copyWithCount(1));
        } else {
            ItemStack dropStack = ItemStackUtils.getBukkitStack(skewer.copyWithCount(1));
            world.dropItem(at.clone().add(0.5, 0.75, 0.5), dropStack);
        }
        world.playSound(at.clone().add(0.5, 0.5, 0.5), Sound.BLOCK_WOOD_BREAK, SoundCategory.BLOCKS, 1.0f, 1.0f);
        player.swingHand(InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    @Override
    public Object getShape(Object block, Object state, Object world, Object pos, Object context) {
        if (!upright) return SIDE;
        var placed = BlockStateUtils.getNullableCustomBlockState(state);
        return placed != null && !placed.isEmpty() && placed.get(countProperty) > 4 ? LARGE : UPRIGHT;
    }

    @Override
    public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) {
        return ShapesProxy.INSTANCE.empty();
    }

    @Override
    public Object getSupportShape(Object block, Object state, Object world, Object pos) {
        return ShapesProxy.INSTANCE.empty();
    }

    @Override
    public boolean isPathFindable(Object thisBlock, Object[] args) {
        return true;
    }

    public static CandiedSkewerBlockBehavior from(ImmutableBlockState state) {
        return state == null ? null : state.behavior().getFirst(CandiedSkewerBlockBehavior.class);
    }

    private static final class Factory implements BlockBehaviorFactory<CandiedSkewerBlockBehavior> {
        private static final String[] ITEM_KEYS = {"item"};
        private static final String[] MAX_COUNT_KEYS = {"max_count", "max-count"};
        private static final String[] COUNT_PROP_KEYS = {"count_property", "count-property"};

        @Override
        public CandiedSkewerBlockBehavior create(BlockDefinition block, ConfigSection section) {
            Key item = Key.of(BehaviorConfig.getString(section, "", ITEM_KEYS));
            if (item.value().isEmpty()) {
                throw new IllegalArgumentException(section.path() + " requires 'item'");
            }
            String propName = BehaviorConfig.getString(section, "count", COUNT_PROP_KEYS);
            Property<?> rawProp = block.getProperty(propName);
            if (!(rawProp instanceof IntegerProperty intProp)) {
                throw new IllegalArgumentException(section.path() + " requires integer property '" + propName + "'");
            }
            int configuredMax = BehaviorConfig.getInt(section, intProp.max, MAX_COUNT_KEYS);
            int maxCount = Math.max(intProp.min, Math.min(intProp.max, configuredMax));
            return new CandiedSkewerBlockBehavior(block, item, maxCount, intProp, section.getBoolean("upright", true));
        }
    }
}
