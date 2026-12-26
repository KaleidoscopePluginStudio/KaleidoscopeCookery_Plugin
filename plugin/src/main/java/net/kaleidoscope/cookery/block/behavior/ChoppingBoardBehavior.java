package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.lib.plugin.EnchantmentSettings;
import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;

import net.kaleidoscope.cookery.api.ChoppingBoardKnives;
import net.kaleidoscope.cookery.block.entity.ChoppingBoardController;
import net.kaleidoscope.cookery.item.behavior.KitchenToolEnchantments;

import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviorFactory;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.sound.SoundSource;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.kaleidoscope.cookery.block.entity.render.Particles;
import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.util.ItemMatcher;
import org.bukkit.Particle;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

public final class ChoppingBoardBehavior extends BukkitBlockBehavior implements EntityBlock {
    public static final BlockBehaviorFactory<ChoppingBoardBehavior> FACTORY = new Factory();

    public static final String DEFAULT_KNIFE_TAG = "#kaleidoscopecookery:kitchen_knife";
    private static final List<String> DEFAULT_KNIVES = List.of(DEFAULT_KNIFE_TAG);
    private static final String[] KNIVES = {"knives", "knife_items", "knife-items"};

    public ItemMatcher knives = ItemMatcher.of(DEFAULT_KNIVES);

    private static final float DEFAULT_VOLUME = 1.0f;
    private static final Key PLACE_SOUND = Key.of("minecraft:block.wood.place");
    private static final Key QUICK_KNIFE = Key.of("kaleidoscope_cookery:quick_knife");
    private static final Key TAKE_SOUND = Key.of("minecraft:entity.item_frame.remove_item");

    private int controllerId;
    private Property<Direction> facingProperty;

    private ChoppingBoardBehavior(BlockDefinition blockDefinition) {
        super(blockDefinition);
    }

    @Override
    public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }

        World level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        org.bukkit.entity.Player actor=(org.bukkit.entity.Player)player.platformPlayer();
        org.bukkit.Location at=new org.bukkit.Location((org.bukkit.World)level.platformWorld(),pos.x(),pos.y(),pos.z());
        if(!ready(actor,at,state))return InteractionResult.FAIL;

        if (!InteractGuard.canInteract(player, level, pos)) {
            return InteractionResult.PASS;
        }
        if(!ready(actor,at,state))return InteractionResult.FAIL;

        CEWorld world = level.storageWorld();
        BlockEntity blockEntity = world.getBlockEntityAtIfLoaded(pos);
        if (blockEntity == null) {
            return InteractionResult.PASS;
        }
        ChoppingBoardController controller = blockEntity.controller.get(ChoppingBoardController.class, this.controllerId);
        if (controller == null) {
            return InteractionResult.PASS;
        }

        InteractionHand hand = context.getHand();
        Item held = player.getItemInHand(hand);
        // The original lets the active hand put raw food down before checking for a main-hand action.
        if (!held.isEmpty()) {
            InteractionResult put = handlePlaceRaw(context, controller, hand, held);
            if (put != InteractionResult.PASS) return put;
        }
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;

        boolean knife = isKnife(held);
        int knifeLevel = knife && EnchantmentSettings.enabled(QUICK_KNIFE.asString())
                ? held.getEnchantment(QUICK_KNIFE).map(e -> e.level()).orElse(0) : 0;
        int step = knife ? KitchenToolEnchantments.chopStep(knifeLevel) : 0;
        InteractionResult cut = handleCut(context, controller, step);
        if (cut != InteractionResult.PASS) return cut;

        if (actor.isSneaking()) {
            InteractionResult take = handleTakeBack(context, controller);
            if (take != InteractionResult.PASS) return take;
        }
        if (knife && player.getItemInHand(InteractionHand.OFF_HAND).isEmpty()) {
            playChoppingFeedback(level, pos);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        return InteractionResult.PASS;
    }

    public ChoppingBoardController dispenserController(CEWorld world, BlockPos pos) {
        BlockEntity block = world.getBlockEntityAtIfLoaded(pos);
        return block != null && block.isValid() ? block.controller.get(ChoppingBoardController.class, controllerId) : null;
    }

    private boolean isKnife(Item item) {
        if (item.isEmpty()) {
            return false;
        }
        return ChoppingBoardKnives.instance().isKnife(item) || this.knives.matches(item);
    }

    // 处理切菜逻辑
    private InteractionResult handleCut(UseOnContext context, ChoppingBoardController controller, int step) {
        Player player = context.getPlayer();
        World level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Vec3d center = Vec3d.atCenterOf(pos);

        var actor = (org.bukkit.entity.Player) player.platformPlayer();
        ChoppingBoardController.CutResult result = controller.cut(step, actor, actor.getInventory().getItemInMainHand());
        if (result == ChoppingBoardController.CutResult.NOTHING) {
            return InteractionResult.PASS;
        }
        KaleidoscopeAdvancements.recordEvent(player, "use_chopping_board");
        Objects.requireNonNull(player).swingHand(InteractionHand.MAIN_HAND);

        // The original charges only one quarter of successful cuts, including collection.
        if (step > 0 && ChoppingKnifeWear.shouldDamage(player.canInstabuild(), ThreadLocalRandom.current()::nextDouble)) {
            damageHeldKnife((org.bukkit.entity.Player) player.platformPlayer());
        }
        if (result == ChoppingBoardController.CutResult.FINISHED) {
            playSound(level, center, PLACE_SOUND, 2.0f + (float) Math.random() * 0.2f);
        } else {
            playChoppingFeedback(level, pos);
        }
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private void playChoppingFeedback(World level, BlockPos pos) {
        spawnCutParticles(level.storageWorld(), pos);
        playSound(level, Vec3d.atCenterOf(pos), PLACE_SOUND, 1.5f + (float) Math.random() * 0.4f);
    }

    // 拿回砧板上的原料
    private InteractionResult handleTakeBack(UseOnContext context, ChoppingBoardController controller) {
        Player player = context.getPlayer();
        World level = context.getLevel();
        Vec3d center = Vec3d.atCenterOf(context.getClickedPos());

        Item taken = controller.takeBack();
        if (!taken.isEmpty()) {
            InventoryUtils.giveOrHold(player, InteractionHand.MAIN_HAND, taken);
            Objects.requireNonNull(player).swingHand(InteractionHand.MAIN_HAND);
            playSound(level, center, TAKE_SOUND, 1.2f + (float) Math.random() * 0.2f);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        return InteractionResult.PASS;
    }

    // 放置原料
    private InteractionResult handlePlaceRaw(UseOnContext context, ChoppingBoardController controller, InteractionHand hand, Item itemInHand) {
        if (!controller.isEmpty()) {
            return InteractionResult.PASS;
        }
        if (!controller.canChop(itemInHand)) {
            return InteractionResult.PASS;
        }
        if (controller.place(itemInHand)) {
            Player player = context.getPlayer();
            InventoryUtils.shrinkHeld(player, itemInHand, 1);
            Objects.requireNonNull(player).swingHand(hand);
            playSound(context.getLevel(), Vec3d.atCenterOf(context.getClickedPos()), PLACE_SOUND, 1.2f);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        return InteractionResult.PASS;
    }

    private void playSound(World world, Vec3d pos, Key sound, float pitch) {
        Key resolved = CookeryExtensionRegistry.instance().resolveChopSound(world, pos, sound, pitch);
        world.playSound(pos, resolved, DEFAULT_VOLUME, pitch, SoundSource.BLOCK);
    }

    // 菜刀扣 1 点耐久
    private void damageHeldKnife(org.bukkit.entity.Player bukkitPlayer) {
        if(!org.bukkit.Bukkit.isOwnedByCurrentRegion(bukkitPlayer)||!bukkitPlayer.isValid()||bukkitPlayer.isDead())return;
        EquipmentSlot slot = EquipmentSlot.HAND;
        ItemStack stack = bukkitPlayer.getInventory().getItem(slot);
        if (ItemStackUtils.wrap(stack).maxDamage() <= 0) {
            return;
        }
        bukkitPlayer.getInventory().setItem(slot, stack.damage(1, bukkitPlayer));
    }
    private static boolean ready(org.bukkit.entity.Player actor,org.bukkit.Location at,ImmutableBlockState state){
        return org.bukkit.Bukkit.isOwnedByCurrentRegion(actor)&&org.bukkit.Bukkit.isOwnedByCurrentRegion(at)&&actor.isValid()&&!actor.isDead()
                &&actor.getGameMode()!=org.bukkit.GameMode.SPECTATOR&&actor.getWorld()==at.getWorld()&&CraftEngineBlocks.getCustomBlockState(at.getBlock())==state;
    }

    // 剁菜时的粒子
    private void spawnCutParticles(CEWorld world, BlockPos pos) {
        double x = pos.x() + 0.25 + Math.random() / 2;
        double y = pos.y() + 0.25;
        double z = pos.z() + 0.25 + Math.random() / 2;
        Particles.emit(world, Particle.CRIT, x, y, z, 2, 0, 0, 0, 0.1, null);
    }

    @Override
    public BlockEntityController createBlockEntityController(BlockEntity blockEntity) {
        return new ChoppingBoardController(blockEntity, this);
    }

    @Override
    public void initControllerId(int id) {
        this.controllerId = id;
    }

    public int getControllerId() {
        return this.controllerId;
    }

    public Property<Direction> getFacingProperty() {
        return facingProperty;
    }

    private static class Factory implements BlockBehaviorFactory<ChoppingBoardBehavior> {
        @Override
        public ChoppingBoardBehavior create(BlockDefinition block, ConfigSection section) {
            ChoppingBoardBehavior behavior = new ChoppingBoardBehavior(block);
            behavior.facingProperty = BlockBehaviorFactory.getProperty(section.path(), block, "facing", Direction.class);
            behavior.knives = ItemMatcher.fromConfig(section, DEFAULT_KNIVES, KNIVES);
            return behavior;
        }
    }
}
