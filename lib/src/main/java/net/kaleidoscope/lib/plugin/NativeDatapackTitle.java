package net.kaleidoscope.lib.plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Objects;
import net.kyori.adventure.text.TextComponent;

/**
 * Seeds Paper's lazy AdventureComponent vanilla literal cache on discovered datapacks before
 * CraftRegistry exists during multi-pack bootstrap (pure reflection, safe across 1.21.1-26.3).
 */
public final class NativeDatapackTitle {
    private NativeDatapackTitle() { }

    public static void prepare(Object discovered) {
        Objects.requireNonNull(discovered, "Datapack discovery failed");
        try {
            Field packField = discovered.getClass().getDeclaredField("pack");
            packField.setAccessible(true);
            Object pack = packField.get(discovered);
            Method titleMethod = pack.getClass().getMethod("getTitle");
            Object title = titleMethod.invoke(pack);
            if (!"io.papermc.paper.adventure.AdventureComponent".equals(title.getClass().getName())) {
                return;
            }
            Field vanillaField = title.getClass().getDeclaredField("vanilla");
            vanillaField.setAccessible(true);
            if (vanillaField.get(title) != null) {
                return;
            }
            Method getTitleMethod = discovered.getClass().getMethod("getTitle");
            Method getNameMethod = discovered.getClass().getMethod("getName");
            Object rawTitle = getTitleMethod.invoke(discovered);
            String literal = rawTitle instanceof TextComponent text
                    ? text.content()
                    : String.valueOf(getNameMethod.invoke(discovered));
            Method literalFactory = titleMethod.getReturnType().getMethod("literal", String.class);
            vanillaField.set(title, literalFactory.invoke(null, literal));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot prepare native datapack literal title", error);
        }
    }
}
