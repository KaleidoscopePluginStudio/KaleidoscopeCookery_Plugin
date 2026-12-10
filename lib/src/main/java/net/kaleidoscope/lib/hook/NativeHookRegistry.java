package net.kaleidoscope.lib.hook;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-class registry injected into the server classloader so ByteBuddy @Advice hooks
 * dispatch directly to addon callbacks with zero reflection and zero $*.class inner classes.
 */
public final class NativeHookRegistry {
    private static final ConcurrentHashMap<String, Object> HOOKS = new ConcurrentHashMap<>();

    private NativeHookRegistry() { }

    public static void bind(String key, Object callback) {
        if (key == null) {
            throw new IllegalArgumentException("Hook key must not be null");
        }
        if (callback == null) {
            HOOKS.remove(key);
        } else {
            HOOKS.put(key, callback);
        }
    }

    public static void unbind(String key, Object callback) {
        if (key != null && callback != null) {
            HOOKS.remove(key, callback);
        }
    }

    public static void unbind(String key) {
        if (key != null) {
            HOOKS.remove(key);
        }
    }

    public static Object get(String key) {
        return key == null ? null : HOOKS.get(key);
    }
}
