package net.kaleidoscope.lib.item;

import net.kaleidoscope.lib.item.AnvilMaterialRepair.RightInput;

/** Standalone policy checks; no live Bukkit server or CraftEngine registry required. */
public final class AnvilMaterialRepairTest {
    private static final String TOOL = "test:tool";
    private static final String MATERIAL = "test:material";
    private static final String BOOK = "minecraft:enchanted_book";

    public static void main(String[] args) {
        check(AnvilMaterialRepair.classify(TOOL, MATERIAL, MATERIAL) == RightInput.MATERIAL, "repair material");
        check(AnvilMaterialRepair.classify(TOOL, MATERIAL, TOOL) == RightInput.PASS_THROUGH, "combine");
        check(AnvilMaterialRepair.classify(TOOL, MATERIAL, BOOK) == RightInput.PASS_THROUGH, "enchant");
        check(AnvilMaterialRepair.classify(TOOL, MATERIAL, "minecraft:iron_ingot") == RightInput.REJECT,
                "reject base item repair");
        check(AnvilMaterialRepair.classify(TOOL, BOOK, BOOK) == RightInput.MATERIAL, "explicit ingredient wins");

        check(!AnvilMaterialRepair.renameChanged(null, false, "Tool"), "no custom name to clear");
        check(AnvilMaterialRepair.renameChanged("  ", true, "Tool"), "clear custom name");
        check(!AnvilMaterialRepair.renameChanged("Tool", false, "\u00a7aTool"), "formatted item name");
        check(!AnvilMaterialRepair.renameChanged("Tool", true, "\u00a7bTool"), "formatted display name");
        boolean renamed = AnvilMaterialRepair.renameChanged("New", true, "Tool");
        check(renamed, "new name");
        check(new KnifeRepairRules.Repair(0, 3, 11, 9).equals(KnifeRepairRules.repair(101, 51, 5, 3, 4, renamed)),
                "quarter durability, materials, both prior costs and rename surcharge");
        System.out.println("AnvilMaterialRepairTest PASSED");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
