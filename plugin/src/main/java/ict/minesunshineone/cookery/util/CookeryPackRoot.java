package ict.minesunshineone.cookery.util;

import net.kaleidoscope.cookery.item.ItemKeys;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import org.bukkit.configuration.file.YamlConfiguration;
import java.util.Collection;

/** Input paths must already belong to enabled packs with the Kitchen namespace. */
public final class CookeryPackRoot {
    private CookeryPackRoot() {}
    private static boolean effects(Path root) {
        return (ItemKeys.NAMESPACE + "_effects").equals(String.valueOf(root.getFileName()))
                || Files.isRegularFile(root.resolve("configuration/food/source_effects.yml"));
    }

    private static boolean base(Path root) {
        return ItemKeys.NAMESPACE.equals(String.valueOf(root.getFileName()))
                || Files.isRegularFile(root.resolve("configuration/recipe/generated_crafting_shapeless.yml"))
                || Files.isRegularFile(root.resolve("configuration/block/source_teacups.yml"));
    }

    /** Resolve before CE has parsed packs. Same-namespace extensions are not installation targets. */
    public static Path installationRoot(Path resources, boolean effectPack) throws IOException {
        Path canonical = resources.resolve(ItemKeys.NAMESPACE + (effectPack ? "_effects" : ""));
        if (!Files.isDirectory(resources)) return canonical;
        var matches = new ArrayList<Path>();
        try (var children = Files.list(resources)) {
            for (Path root : children.filter(Files::isDirectory).toList()) {
                Path file = root.resolve("pack.yml");
                if (!Files.isRegularFile(file)) continue;
                var meta = YamlConfiguration.loadConfiguration(file.toFile());
                if (!ItemKeys.NAMESPACE.equals(meta.getString("namespace"))) {
                    if (root.equals(canonical)) throw new IOException("Unrelated pack at " + root);
                    continue;
                }
                if (!meta.getBoolean("enable", true)) continue;
                if (effectPack ? effects(root) : !effects(root) && base(root)) matches.add(root);
            }
        }
        if (matches.size() > 1) throw new IOException("Duplicate Kitchen packs: " + matches);
        return matches.isEmpty() ? canonical : matches.getFirst();
    }

    public static Path select(Collection<Path> candidates) {
        // The managed effects pack shares IDs but never owns user recipes or generated item fonts.
        var roots = candidates.stream().filter(path -> !effects(path)).toList();
        if (roots.size() == 1) return roots.getFirst();
        var canonical = roots.stream().filter(CookeryPackRoot::base).toList();
        if (canonical.size() == 1) return canonical.getFirst();
        throw new IllegalStateException(roots.isEmpty()
                ? "找不到已启用且 namespace 为 " + ItemKeys.NAMESPACE + " 的资源包"
                : "存在多个厨房命名空间资源包，无法确定主包；请保留唯一的标准目录 " + ItemKeys.NAMESPACE + ": " + candidates);
    }
}
