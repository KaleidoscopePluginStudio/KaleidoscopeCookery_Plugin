package net.kaleidoscope.lib.util;

import java.lang.reflect.Method;
import org.bukkit.Location;

/**
 * Publishes a quiet block state commit with native client, neighbor, and physics notifications.
 */
public final class NativeBlockUpdates {
    private static volatile Method publishMethod;

    private NativeBlockUpdates() { }

    public static boolean publish(Location location, Object before, Object after) {
        try {
            Method method = publishMethod;
            if (method == null) {
                Class<?> compat = Class.forName("net.kaleidoscope.lib.util.compat.NativeBlockUpdatesCompat");
                method = compat.getMethod("publish", Location.class, Object.class, Object.class);
                publishMethod = method;
            }
            return (boolean) method.invoke(null, location, before, after);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot publish native block update", error);
        }
    }
}
