package net.kaleidoscope.lib.recipe;

import org.bukkit.permissions.Permissible;

/** Resolve against the live player context; never cache a grant in a menu or recipe index. */
public final class RecipePermissions {
    public static final String BROWSE_ALL = "kaleidoscopecookery.recipe.browse.all";

    private RecipePermissions() { }

    public static boolean canBrowse(Permissible viewer, String namespace) {
        return canBrowse(viewer, namespace, false);
    }

    // The hub historically lets editors inspect their own module without a separate command grant.
    static boolean canBrowse(Permissible viewer, String namespace, boolean includeEditors) {
        String local = namespace + ".recipe.browse";
        if (viewer.hasPermission(local)) return true;
        // A false value is different from an unset node: only the latter inherits global access.
        return (viewer.hasPermission(BROWSE_ALL) || includeEditors && viewer.hasPermission(namespace + ".recipe.edit"))
                && !viewer.isPermissionSet(local);
    }
}
