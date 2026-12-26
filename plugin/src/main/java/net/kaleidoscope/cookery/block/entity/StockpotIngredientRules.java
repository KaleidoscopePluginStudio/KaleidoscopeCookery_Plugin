package net.kaleidoscope.cookery.block.entity;

import net.kaleidoscope.cookery.api.ItemTags;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Kitchen 4d39e36: stockpot admission is a blacklist, independent of loaded recipes. */
final class StockpotIngredientRules {
    // Native items from the pinned Kitchen ingredient_blocklist plus the literal leaves of NeoForge's c:tools.
    private static final Set<Key> EXCLUDED = java.util.stream.Stream.of(
            "minecraft:shulker_box", "minecraft:white_shulker_box", "minecraft:orange_shulker_box",
            "minecraft:magenta_shulker_box", "minecraft:light_blue_shulker_box", "minecraft:yellow_shulker_box",
            "minecraft:lime_shulker_box", "minecraft:pink_shulker_box", "minecraft:gray_shulker_box",
            "minecraft:light_gray_shulker_box", "minecraft:cyan_shulker_box", "minecraft:purple_shulker_box",
            "minecraft:blue_shulker_box", "minecraft:brown_shulker_box", "minecraft:green_shulker_box",
            "minecraft:red_shulker_box", "minecraft:black_shulker_box", "minecraft:bundle",
            "minecraft:bucket", "minecraft:milk_bucket", "minecraft:water_bucket", "minecraft:lava_bucket",
            "minecraft:powder_snow_bucket", "minecraft:pufferfish_bucket", "minecraft:salmon_bucket",
            "minecraft:cod_bucket", "minecraft:tropical_fish_bucket", "minecraft:axolotl_bucket", "minecraft:tadpole_bucket",
            "minecraft:bowl", "minecraft:glass_bottle", "kaleidoscope_cookery:recipe_item",
            "kaleidoscopecookery:recipe_binder", "kaleidoscopecookery:recipe_item_no_recipe", "kaleidoscopecookery:recipe_item_has_recipe",
            "minecraft:bow", "minecraft:brush", "minecraft:crossbow", "minecraft:fishing_rod",
            "minecraft:flint_and_steel", "minecraft:shears", "minecraft:shield", "minecraft:trident", "minecraft:mace"
    ).map(Key::of).collect(java.util.stream.Collectors.toUnmodifiableSet());

    // Paper/Folia does not ship the NeoForge c:tools/c:armors root definitions. Keep their leaves usable,
    // and honor explicit source tags from server datapacks and configured Kitchen/CraftEngine item tags.
    private static final List<Key> EXCLUDED_TAGS = Arrays.stream(new String[]{
            "kaleidoscope_cookery:ingredient_blocklist", "kaleidoscopecookery:ingredient_blocklist",
            "c:tools", "c:armors", "forge:tools", "forge:armors",
            "minecraft:axes", "minecraft:hoes", "minecraft:pickaxes", "minecraft:shovels", "minecraft:swords",
            "minecraft:head_armor", "minecraft:chest_armor", "minecraft:leg_armor", "minecraft:foot_armor",
            "c:tools/bow", "c:tools/bows", "forge:tools/bows", "c:tools/brush", "c:tools/brushes", "forge:tools/brushes",
            "c:tools/crossbow", "c:tools/crossbows", "forge:tools/crossbows", "c:tools/fishing_rod", "c:tools/fishing_rods",
            "forge:tools/fishing_rods", "c:tools/igniter", "c:tools/shear", "c:tools/shears", "forge:shears",
            "forge:tools/shears", "c:tools/shield", "c:tools/shields", "forge:tools/shields", "c:tools/spear",
            "c:tools/tridents", "forge:tridents", "forge:tools/tridents", "c:tools/mace", "c:tools/wrench",
            "c:tools/mining_tool", "c:tools/melee_weapon", "c:tools/ranged_weapon"
    }).map(Key::of).toList();

    private StockpotIngredientRules() {}

    static boolean blocks(Item item) {
        Key id = item.id();
        if (EXCLUDED.contains(id)) return true;
        boolean custom = !id.equals(item.vanillaId());
        var configured = ItemTags.instance();
        // CE builds customItemIdsByTag from these same settings. Do not blacklist a custom
        // ingredient just because its vanilla carrier happens to be a tool or a bucket.
        var definition = custom ? CraftEngine.instance().itemManager().getItemDefinitionOrNull(id) : null;
        Set<Key> tags = definition == null ? Set.of() : definition.settings().tags();
        for (Key tag : EXCLUDED_TAGS) {
            if (configured.matchesId(tag, id)) return true;
            if (custom ? tags.contains(tag) : item.hasVanillaTag(tag)) return true;
        }
        return false;
    }
}
