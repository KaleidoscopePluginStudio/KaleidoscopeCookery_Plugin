package ict.minesunshineone.cookery.util;

import net.kaleidoscope.cookery.item.ItemKeys;
import java.nio.file.Path;
import java.util.Collection;

/** Input paths must already belong to enabled packs with the Kitchen namespace. */
public final class CookeryPackRoot {
    private CookeryPackRoot() {}
    public static Path select(Collection<Path> candidates) {
        // The managed effects pack shares IDs but never owns user recipes or generated item fonts.
        var roots = candidates.stream().filter(path -> !(ItemKeys.NAMESPACE + "_effects").equals(String.valueOf(path.getFileName()))).toList();
        if (roots.size() == 1) return roots.getFirst();
        var canonical = roots.stream().filter(path -> ItemKeys.NAMESPACE.equals(String.valueOf(path.getFileName()))).toList();
        if (canonical.size() == 1) return canonical.getFirst();
        throw new IllegalStateException(roots.isEmpty()
                ? "找不到已启用且 namespace 为 " + ItemKeys.NAMESPACE + " 的资源包"
                : "存在多个厨房命名空间资源包，无法确定主包；请保留唯一的标准目录 " + ItemKeys.NAMESPACE + ": " + candidates);
    }
}
