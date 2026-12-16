package net.kaleidoscope.lib.recipe;

import net.kaleidoscope.lib.block.CropRegistry;
import java.util.ArrayList;
import java.util.List;
import net.kaleidoscope.lib.recipe.CropSettings.Method;
import net.kaleidoscope.lib.recipe.CropSettings.Rule;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.loot.LootTable;
import net.momirealms.craftengine.core.loot.function.ApplyBonusCountFunction;
import net.momirealms.craftengine.core.loot.function.LootFunctions;
import net.momirealms.craftengine.core.loot.function.formula.CropDrops;
import net.momirealms.craftengine.core.plugin.context.CommonConditions;
import net.momirealms.craftengine.core.plugin.context.Condition;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.ContextKey;
import net.momirealms.craftengine.core.plugin.context.condition.TableBonusCondition;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.WorldPosition;
import org.bukkit.inventory.ItemStack;

/** Explicitly opted-in CE tables only. A route marker keeps manual rolls out of the break multiplier. */
public final class CropLoot {
    private static final ContextKey<Method> ROUTE = ContextKey.direct("kaleidoscope:crop_route");
    private CropLoot() { }

    public interface RangeTool { }
    public static boolean isRangeTool(Item held) {
        return !ItemUtils.isEmpty(held) && held.getBehavior().map(b -> b.getFirst(RangeTool.class)).isPresent();
    }

    public static void register(String namespace) {
        Key drops = Key.of(namespace + ":crop_drops");
        Key bonus = Key.of(namespace + ":crop_bonus");
        Key chance = Key.of(namespace + ":crop_table_bonus");
        if (BuiltInRegistries.LOOT_FUNCTION_TYPE.getValue(drops) == null) {
            LootFunctions.register(drops, section -> (item, context) -> {
                if (context.contexts().has(ROUTE) || ItemUtils.isEmpty(item)) return item;
                var state = context.contexts().getOrNull(DirectContextParameters.CUSTOM_BLOCK_STATE);
                if (state == null) return item;
                Rule rule = CropSettings.of(state);
                int count = count(rule, Method.BREAK, item.id().asString(), item.count());
                // Never multiply a planting refund: instant place/break cycles must not grow inventory.
                if (count > item.count()) {
                    var crop = CropRegistry.find(state);
                    if ((crop != null && !crop.mature(state)) || rule.produce().isEmpty()) return item;
                }
                // Attach at pool scope: CE 26.11 runs table functions twice. CE splits the result afterwards.
                return count == item.count() ? item : item.copyWithCount(Math.min(item.maxStackSize() * 16, count));
            });
        }
        if (BuiltInRegistries.LOOT_FUNCTION_TYPE.getValue(bonus) == null) {
            LootFunctions.register(bonus, section -> {
                var vanilla = ApplyBonusCountFunction.FACTORY.create(section);
                return (item, context) -> {
                    var state = context.contexts().getOrNull(DirectContextParameters.CUSTOM_BLOCK_STATE);
                    if (state == null) return vanilla.apply(item, context);
                    var rule = CropSettings.of(state);
                    var tuning = rule.special();
                    boolean fortune = rule.route(context.contexts().getOrDefault(ROUTE, Method.BREAK)).fortune();
                    if (vanilla.formula instanceof CropDrops crop && (tuning.bonusRolls() >= 0 || tuning.bonusProbability() >= 0)) {
                        int rolls = tuning.bonusRolls() < 0 ? crop.extra : tuning.bonusRolls();
                        double probability = tuning.bonusProbability() < 0 ? crop.probability : tuning.bonusProbability();
                        if (fortune) rolls += context.getOptionalParameter(DirectContextParameters.ITEM_IN_HAND)
                                .flatMap(tool -> tool.getEnchantment(vanilla.enchantment)).map(e -> e.level()).orElse(0);
                        int amount = item.count();
                        for (int i = 0; i < rolls; i++) if (context.random().nextFloat() < probability) amount++;
                        return item.count(amount);
                    }
                    return fortune ? vanilla.apply(item, context) : item.count(vanilla.formula.apply(item.count(), 0));
                };
            });
        }
        if (BuiltInRegistries.COMMON_CONDITION_TYPE.getValue(chance) == null) {
            CommonConditions.register(chance, section -> {
                var original = TableBonusCondition.<Context>factory().create(section);
                var base = section.copy();
                base.put("chances", List.of(section.getNonEmptyList("chances", v -> v.getAsFloat()).getFirst()));
                var unenchanted = TableBonusCondition.<Context>factory().create(base);
                return new Condition<Context>() {
                    @Override public boolean test(Context context) {
                        return (fortune(context) ? original : unenchanted).test(context);
                    }
                };
            });
        }
    }

    private static boolean fortune(Context context) {
        var state = context.contexts().getOrNull(DirectContextParameters.CUSTOM_BLOCK_STATE);
        var method = context.contexts().getOrDefault(ROUTE, Method.BREAK);
        return state == null || CropSettings.of(state).route(method).fortune();
    }

    public static List<Item> roll(ImmutableBlockState state, WorldPosition position, Player player,
                                  boolean sickle, LootTable handLoot, boolean defaultSeeds, double bonusFraction) {
        Method method = sickle ? Method.SICKLE : Method.HAND;
        Rule rule = CropSettings.of(state);
        if (!rule.allow(sickle)) return List.of();
        var context = ContextHolder.builder().withParameter(DirectContextParameters.CUSTOM_BLOCK_STATE, state)
                .withParameter(DirectContextParameters.POSITION, position).withOptionalParameter(DirectContextParameters.PLAYER, player)
                .withParameter(ROUTE, method);
        if (player != null && rule.route(method).fortune() && (!sickle || CropSettings.tools().fortune())) {
            Item held = player.getItemInHand(InteractionHand.MAIN_HAND);
            if (sickle && !isRangeTool(held)) held = player.getItemInHand(InteractionHand.OFF_HAND);
            if (!ItemUtils.isEmpty(held) && (!sickle || isRangeTool(held))) context.withParameter(DirectContextParameters.ITEM_IN_HAND, held);
        }
        var raw = handLoot != null && !sickle ? handLoot.getRandomItems(context.build(), position.world(), player)
                : state.getDrops(context.build(), position.world(), player);
        return adjust(rule, method, raw, defaultSeeds, bonusFraction);
    }

    private static int count(Rule rule, Method method, String id, int base) {
        var route = rule.route(method);
        if (id.equals(rule.seed())) {
            if (Boolean.FALSE.equals(route.seeds()) || method == Method.BREAK && !rule.breakDrops()) return 0;
            // A returned cutting/trellis is the planting item itself, not a harvestable crop.
            return CropSettings.scale(base, rule.produce().isEmpty() ? Math.min(1, route.seedScale()) : route.seedScale());
        }
        if (!rule.produce().contains(id)) return base; // tools, containers and incidental loot are not produce
        if (method == Method.BREAK && !rule.breakDrops()) return 0;
        return CropSettings.scale(base, route.yieldScale());
    }

    private static List<Item> adjust(Rule rule, Method method, List<Item> raw, boolean defaultSeeds, double bonusFraction) {
        var route = rule.route(method);
        boolean seeds = route.seeds() == null ? defaultSeeds : route.seeds();
        boolean hasSeed = false, mainSeen = false;
        var result = new ArrayList<Item>(raw.size());
        for (Item item : raw) {
            if (ItemUtils.isEmpty(item)) continue;
            String id = item.id().asString();
            if (id.equals(rule.seed())) {
                hasSeed = true;
                if (!seeds) continue;
            }
            int base = item.count();
            if (bonusFraction > 0) {
                int extra = (int) Math.floor(base * bonusFraction);
                base = CropSettings.scale(extra, CropSettings.tools().bonus());
            } else if (route.min() >= 0 && rule.produce().contains(id)) {
                base = mainSeen ? 0 : route.primaryCount(base);
                mainSeen = true;
            }
            add(result, item, count(rule, method, id, base));
        }
        if (method == Method.HAND && Boolean.TRUE.equals(route.seeds()) && !hasSeed && !rule.seed().isEmpty()) {
            Item seed = Item.byId(Key.of(rule.seed()));
            if (!ItemUtils.isEmpty(seed)) add(result, seed, count(rule, method, rule.seed(), 1));
        }
        return result;
    }
    private static void add(List<Item> out, Item item, int amount) {
        int max = Math.max(1, item.maxStackSize());
        for (int left = Math.min(amount, max * 16); left > 0; left -= max) {
            out.add(left == item.count() ? item : item.copyWithCount(Math.min(left, max)));
        }
    }
    public static List<ItemStack> stacks(List<Item> items) {
        var result = new ArrayList<ItemStack>(items.size());
        for (Item item : items) result.add(ItemStackUtils.getBukkitStack(item).clone());
        return result;
    }
    /** For direct (non-table) harvests, before exposing the list to a cancellable Bukkit event. */
    public static List<ItemStack> adjust(ImmutableBlockState state, boolean sickle, List<ItemStack> items) {
        Rule rule = CropSettings.of(state);
        if (!rule.allow(sickle)) return new ArrayList<>();
        var raw = new ArrayList<Item>(items.size());
        for (ItemStack stack : items) if (stack != null && !stack.isEmpty()) raw.add(BukkitAdaptor.adapt(stack));
        return stacks(adjust(rule, sickle ? Method.SICKLE : Method.HAND, raw, true, 0));
    }
}
