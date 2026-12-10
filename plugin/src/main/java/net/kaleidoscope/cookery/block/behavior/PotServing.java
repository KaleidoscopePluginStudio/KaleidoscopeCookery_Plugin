package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.cookery.recipe.FoodRecipeManager;
import net.momirealms.craftengine.core.util.Key;

import java.util.Objects;

/** Finished-pot output consumes exact held IDs or actual members of a declared tag, never their underlying vanilla material. */
final class PotServing {
    private PotServing() {}

    static boolean matches(Key carrier, Key heldItem) {
        return Objects.equals(carrier, heldItem);
    }

    static boolean covers(Key carrier, Key heldItem, int heldCount, int portions) {
        return covers(carrier, null, heldItem, heldCount, portions);
    }

    static boolean matches(Key carrier, Key tag, Key heldItem) {
        return tag == null ? matches(carrier, heldItem) : FoodRecipeManager.matchesServingTag(tag, heldItem);
    }

    static boolean covers(Key carrier, Key tag, Key heldItem, int heldCount, int portions) {
        return portions > 0 && matches(carrier, tag, heldItem) && (carrier == null || heldCount >= portions);
    }
}
