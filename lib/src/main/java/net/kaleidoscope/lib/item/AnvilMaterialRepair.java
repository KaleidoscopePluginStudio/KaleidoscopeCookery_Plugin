package net.kaleidoscope.lib.item;

import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.Repairable;
import org.bukkit.inventory.view.AnvilView;

/** Material repair for a single CraftEngine item/ingredient pair. Call from the owning HIGHEST listener. */
public final class AnvilMaterialRepair {
    private AnvilMaterialRepair() { }

    enum RightInput { MATERIAL, PASS_THROUGH, REJECT }

    static RightInput classify(String itemId, String ingredientId, String rightId) {
        if (ingredientId.equals(rightId)) {
            return RightInput.MATERIAL;
        }
        // Preserve existing combine/enchant previews, but reject unrelated vanilla repair materials.
        return itemId.equals(rightId) || "minecraft:enchanted_book".equals(rightId)
                ? RightInput.PASS_THROUGH : RightInput.REJECT;
    }

    @SuppressWarnings("deprecation")
    static boolean renameChanged(String rename, boolean hasDisplayName, String currentName) {
        return (rename == null || rename.isBlank()) ? hasDisplayName : !rename.equals(ChatColor.stripColor(currentName));
    }

    @SuppressWarnings("deprecation")
    public static void prepare(PrepareAnvilEvent event, String itemId, String ingredientId) {
        if (!(event.getView().getPlayer() instanceof Player actor)
                || !Bukkit.isOwnedByCurrentRegion(actor)) {
            return;
        }
        AnvilView view = event.getView();
        AnvilInventory inventory = view.getTopInventory();
        ItemStack left = inventory.getItem(0);
        ItemStack right = inventory.getItem(1);
        if (!itemId.equals(Items.id(left)) || right == null || right.isEmpty()) {
            return;
        }
        RightInput input = classify(itemId, ingredientId, Items.id(right));
        if (input != RightInput.MATERIAL) {
            if (input == RightInput.REJECT) {
                event.setResult(null);
            }
            return;
        }
        if (left.getAmount() != 1
                || !(left.getItemMeta() instanceof Damageable damage)
                || !damage.hasDamage()
                || damage.isUnbreakable()) {
            event.setResult(null);
            return;
        }
        ItemStack result = left.clone();
        Damageable meta = (Damageable) result.getItemMeta();
        String rename = view.getRenameText();
        boolean hasDisplayName = meta.hasDisplayName();
        boolean renameChanged = renameChanged(rename, hasDisplayName,
                hasDisplayName ? meta.getDisplayName() : (meta.hasItemName() ? meta.getItemName() : ""));
        int priorLeft = meta instanceof Repairable repairable ? repairable.getRepairCost() : 0;
        int priorRight = right.getItemMeta() instanceof Repairable repairable ? repairable.getRepairCost() : 0;
        int maximum = ItemStackUtils.wrap(left).maxDamage();
        if (maximum <= 0 || damage.getDamage() >= maximum) {
            event.setResult(null);
            return;
        }
        KnifeRepairRules.Repair repair = KnifeRepairRules.repair(
                maximum, damage.getDamage(), right.getAmount(), priorLeft, priorRight, renameChanged);
        if (repair == null) {
            event.setResult(null);
            return;
        }
        meta.setDamage(repair.damage());
        if (renameChanged) {
            if (rename == null || rename.isBlank()) {
                meta.setDisplayName(null);
            } else {
                meta.displayName(Component.text(rename));
            }
        }
        if (meta instanceof Repairable repairable) {
            repairable.setRepairCost(repair.priorWork());
        }
        result.setItemMeta(meta);
        view.setRepairCost(repair.levels());
        view.setRepairItemCountCost(repair.materials());
        event.setResult(actor.getGameMode() != GameMode.CREATIVE && repair.levels() >= view.getMaximumRepairCost()
                ? null
                : result);
    }
}
