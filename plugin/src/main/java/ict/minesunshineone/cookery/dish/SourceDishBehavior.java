package ict.minesunshineone.cookery.dish;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import net.kaleidoscope.cookery.util.InteractGuard;
import net.kaleidoscope.lib.compat.GameRuleCompat;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviorFactory;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.context.*;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.sound.SoundData;
import net.momirealms.craftengine.core.util.*;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Source serving rules, driven only by interactions; dish quality lives in non-ticking BlockEntity NBT. */
public class SourceDishBehavior extends BukkitBlockBehavior implements EntityBlock, BlockShape {
    public static final Key TYPE = Key.of("kaleidoscopecookery:source_dish");
    public static final BlockBehaviorFactory<SourceDishBehavior> FACTORY = (block, section) -> section.getBoolean("wide", false)
            ? new WideSourceDishBehavior(block, section) : new SourceDishBehavior(block, section);
    private record Effect(double probability, List<Function<Context>> qualities) { }
    private final int maxBites, nutrition;
    private final double saturation;
    private final boolean always;
    private final List<Effect> effects;
    private final Object shape;
    protected SourceDishBehavior(BlockDefinition block, ConfigSection section) {
        super(block);
        maxBites = section.getInt("bites", 3); nutrition = section.getInt("nutrition", 0);
        saturation = section.getDouble("saturation-modifier", 0); always = section.getBoolean("always-edible", false);
        if (maxBites < 1 || maxBites > 16 || nutrition < 0 || nutrition > 100 || !Double.isFinite(saturation) || saturation < 0 || saturation > 100)
            throw new IllegalArgumentException("Invalid source dish food values");
        effects = section.getList("effects", value -> {
            var effect = value.getAsSection(); String id = effect.getNonEmptyString("id");
            int ticks = effect.getInt("duration", 0), amplifier = effect.getInt("amplifier", 0);
            double probability = effect.getDouble("probability", 1);
            if (ticks <= 0 || amplifier < 0 || amplifier > 255 || !Double.isFinite(probability) || probability < 0 || probability > 1)
                throw new IllegalArgumentException("Invalid source dish effect");
            List<Function<Context>> qualities = new ArrayList<>();
            for (int quality = 0; quality <= 4; quality++) {
                Map<String, Object> data = new HashMap<>(); data.put("type", id.startsWith("minecraft:") ? "potion_effect" : id);
                if (id.startsWith("minecraft:")) data.put("potion_effect", id);
                data.put("duration", SourceDishRules.scaled(ticks, quality)); data.put("amplifier", amplifier);
                qualities.add(CommonFunctions.fromConfig(ConfigSection.ofRoot(data)));
            }
            return new Effect(probability, List.copyOf(qualities));
        });
        List<Object> boxes = section.getList("shape", value -> {
            var box = value.getAsList(v -> v.getAsDouble());
            if (box.size() != 6) throw new IllegalArgumentException("Dish box requires six numbers");
            for (double number : box) if (!Double.isFinite(number) || number < 0 || number > 16) throw new IllegalArgumentException("Dish box outside block");
            for (int i = 0; i < 3; i++) if (box.get(i) >= box.get(i + 3)) throw new IllegalArgumentException("Empty dish box");
            return ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(box.get(0)/16, box.get(1)/16, box.get(2)/16, box.get(3)/16, box.get(4)/16, box.get(5)/16));
        });
        shape = boxes.stream().reduce(ShapesProxy.INSTANCE::or).orElseThrow();
    }
    public static SourceDishBehavior from(ImmutableBlockState state) { return state == null ? null : state.behavior().getFirst(SourceDishBehavior.class); }
    @Override public void initControllerId(int id) { }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new SourceDishController(entity); }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return state.with(state.<Direction>getProperty("facing"), context.getHorizontalDirection().opposite())
                .with(state.<Integer>getProperty("bites"), 0);
    }
    private static Location at(UseOnContext context) { var p = context.getClickedPos(); return new Location((World) context.getLevel().platformWorld(), p.x(), p.y(), p.z()); }
    protected boolean structureReady(Location at, ImmutableBlockState state) { return true; }
    protected boolean canInteract(UseOnContext context, Location at, ImmutableBlockState state) { return InteractGuard.canInteract((Player) context.getPlayer().platformPlayer(), at); }
    protected boolean canBreak(UseOnContext context, Location at, ImmutableBlockState state) { return InteractGuard.canBreak(context.getPlayer(), context.getLevel(), at.getBlockX(), at.getBlockY(), at.getBlockZ()); }
    protected boolean change(Location at, ImmutableBlockState old, ImmutableBlockState next) {
        int quality = SourceDishController.qualityAt(at);
        if (!CraftEngineBlocks.place(at, next, false)) {
            return false;
        }
        SourceDishController.writeQuality(at, quality);
        return true;
    }
    protected boolean remove(Location at, ImmutableBlockState old) { return CraftEngineBlocks.remove(at.getBlock()); }
    private boolean ready(Player player, Location at, ImmutableBlockState state) {
        return Bukkit.isOwnedByCurrentRegion(player) && Bukkit.isOwnedByCurrentRegion(at) && player.getWorld() == at.getWorld()
                && player.isValid() && !player.isDead() && player.getGameMode() != GameMode.SPECTATOR
                && CraftEngineBlocks.getCustomBlockState(at.getBlock()) == state && structureReady(at, state);
    }
    @Override public InteractionResult useWithoutItem(UseOnContext context, ImmutableBlockState state) {
        if (context.getPlayer() == null || context.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        Player player = (Player) context.getPlayer().platformPlayer(); Location at = at(context);
        if (!ready(player, at, state) || !canInteract(context, at, state) || !ready(player, at, state)) return InteractionResult.FAIL;
        int bites = state.get(state.<Integer>getProperty("bites"));
        if (bites >= maxBites) return clear(context, player, at, state);
        String dishId = state.owner().value().id().asString();
        if (!ItemPolicy.consumable(dishId)) return InteractionResult.FAIL;
        if (!always && player.getFoodLevel() >= 20 && player.getGameMode() != GameMode.CREATIVE) return InteractionResult.PASS;
        int quality = SourceDishController.qualityAt(at);
        int oldFood = player.getFoodLevel(); float oldSaturation = player.getSaturation();
        FoodLevelChangeEvent event = new FoodLevelChangeEvent(player, Math.min(20, oldFood + SourceDishRules.scaled(nutrition, quality)));
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled() || !ItemPolicy.consumable(dishId) || !ready(player, at, state) || player.getFoodLevel() != oldFood || player.getSaturation() != oldSaturation) return InteractionResult.FAIL;
        var next = state.with(state.<Integer>getProperty("bites"), bites + 1);
        if (!change(at, state, next)) return InteractionResult.FAIL;
        if (!ready(player, at, next) || player.getFoodLevel() != oldFood || player.getSaturation() != oldSaturation) {
            if (Bukkit.isOwnedByCurrentRegion(at) && CraftEngineBlocks.getCustomBlockState(at.getBlock()) == next) change(at, next, state);
            return InteractionResult.FAIL;
        }
        player.setFoodLevel(Math.max(0, Math.min(20, event.getFoodLevel())));
        player.setSaturation(Math.min(player.getFoodLevel(), oldSaturation + SourceDishRules.saturationGain(nutrition, saturation, quality)));
        if (net.kaleidoscope.lib.recipe.GameplaySettings.foodEnabled(dishId)) {
            var effectContext = PlayerOptionalContext.of(context.getPlayer());
            for (var effect : effects) if (ThreadLocalRandom.current().nextFloat() < effect.probability()) effect.qualities().get(quality).run(effectContext);
        }
        at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EAT, SoundCategory.PLAYERS, .5f, .9f + ThreadLocalRandom.current().nextFloat() * .1f);
        at.getWorld().sendGameEvent(player, GameEvent.EAT, at.toVector());
        return InteractionResult.SUCCESS_AND_CANCEL;
    }
    private InteractionResult clear(UseOnContext context, Player player, Location at, ImmutableBlockState state) {
        if (!canBreak(context, at, state)) return InteractionResult.FAIL;
        BlockBreakEvent event = new BlockBreakEvent(at.getBlock(), player); Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled() || !ready(player, at, state)) return InteractionResult.FAIL;
        var position = new WorldPosition(context.getLevel(), at.getX()+.5, at.getY()+.5, at.getZ()+.5);
        var drops = state.getDrops(ContextHolder.builder().withParameter(DirectContextParameters.CUSTOM_BLOCK_STATE, state)
                .withParameter(DirectContextParameters.POSITION, position).build(), context.getLevel(), context.getPlayer());
        if (!remove(at, state)) return InteractionResult.FAIL;
        if (event.isDropItems() && GameRuleCompat.blockDrops(at.getWorld()))
            for (var drop : drops) context.getLevel().dropItemNaturally(position, drop);
        SoundData breakSound = net.kaleidoscope.lib.block.BlockSoundAccess.breakSound(state.settings().sounds());
        boolean hasBreakSound = breakSound != null;
        String soundKey = hasBreakSound ? breakSound.id().asString() : "minecraft:block.wood.break";
        float volume = hasBreakSound ? breakSound.volume().get() : 1.0f;
        float pitch = hasBreakSound ? breakSound.pitch().get() : 0.8f;
        at.getWorld().playSound(at.clone().add(0.5, 0.5, 0.5), soundKey, SoundCategory.BLOCKS, volume, pitch);
        return InteractionResult.SUCCESS_AND_CANCEL;
    }
    @Override public boolean hasAnalogOutputSignal(Object block, Object[] args) { return true; }
    @Override public int getAnalogOutputSignal(Object block, Object[] args) {
        var state = BlockStateUtils.getOptionalCustomBlockState(args[0]).orElse(null);
        return state == null ? 0 : SourceDishRules.signal(state.get(state.<Integer>getProperty("bites")));
    }
    @Override public Object getShape(Object block, Object state, Object world, Object pos, Object context) { return shape; }
    @Override public Object getCollisionShape(Object block, Object state, Object world, Object pos, Object context) { return shape; }
    @Override public Object getSupportShape(Object block, Object state, Object world, Object pos) { return shape; }
}
