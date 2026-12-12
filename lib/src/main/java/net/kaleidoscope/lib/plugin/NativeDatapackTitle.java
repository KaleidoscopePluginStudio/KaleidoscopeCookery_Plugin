package net.kaleidoscope.lib.plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Seeds Paper's lazy AdventureComponent vanilla literal cache on discovered datapacks before
 * CraftRegistry exists during multi-pack bootstrap (pure reflection, safe across 1.21.1-26.3).
 */
public final class NativeDatapackTitle {
    private static final String ADVENTURE_COMPONENT = "io.papermc.paper.adventure.AdventureComponent";

    private NativeDatapackTitle() { }

    public static void prepare(Object discovered) {
        Objects.requireNonNull(discovered, "Datapack discovery failed");
        try {
            prepareInternal(discovered);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot prepare native datapack literal title", error);
        }
    }

    /**
     * Seeds every discovered datapack registered on the Paper DatapackRegistrar so that
     * JDK 25 record equality on PackLocationInfo never forces deepConverted() on any third-party
     * plugin datapack before CraftRegistry is initialized.
     */
    public static void prepareAll(Object registrar) {
        if (registrar == null) {
            return;
        }
        try {
            Method getDiscovered = registrar.getClass().getMethod("getDiscoveredPacks");
            Object result = getDiscovered.invoke(registrar);
            if (!(result instanceof Map<?, ?> packs)) {
                return;
            }
            for (Object discovered : packs.values()) {
                if (discovered == null) {
                    continue;
                }
                try {
                    prepareInternal(discovered);
                } catch (ReflectiveOperationException ignoredUnrelatedWrapper) {
                    // Best-effort across third-party DiscoveredDatapack implementations
                }
            }
        } catch (ReflectiveOperationException ignoredRegistrarChanged) {
            // Best-effort fallback if registrar API differs
        }
    }

    private static void prepareInternal(Object discovered) throws ReflectiveOperationException {
        Field packField = findField(discovered.getClass(), "pack");
        if (packField == null) {
            return;
        }
        Object pack = packField.get(discovered);
        if (pack == null) {
            return;
        }
        Method titleMethod = pack.getClass().getMethod("getTitle");
        Object title = titleMethod.invoke(pack);
        if (title == null || !ADVENTURE_COMPONENT.equals(title.getClass().getName())) {
            return;
        }
        Field vanillaField = title.getClass().getDeclaredField("vanilla");
        vanillaField.setAccessible(true);
        if (vanillaField.get(title) != null) {
            return;
        }
        String literal = extractPlainTitle(title, discovered);
        Method literalFactory = titleMethod.getReturnType().getMethod("literal", String.class);
        vanillaField.set(title, literalFactory.invoke(null, literal));
    }

    private static String extractPlainTitle(Object adventureComponent, Object discovered) throws ReflectiveOperationException {
        Field adventureField = findField(adventureComponent.getClass(), "adventure");
        Object raw = adventureField != null ? adventureField.get(adventureComponent) : null;
        if (raw instanceof TextComponent text && text.children().isEmpty()) {
            return text.content();
        }
        if (raw instanceof Component component) {
            String plain = PlainTextComponentSerializer.plainText().serialize(component);
            if (!plain.isEmpty()) {
                return plain;
            }
        }
        Method getNameMethod = discovered.getClass().getMethod("getName");
        return String.valueOf(getNameMethod.invoke(discovered));
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // Walk superclass chain
            }
        }
        return null;
    }
}
