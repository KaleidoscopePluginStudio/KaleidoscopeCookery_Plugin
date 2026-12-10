package ict.minesunshineone.addons.item;

import java.lang.reflect.Method;
import org.bukkit.plugin.Plugin;

/** Single-class server-loader cache for cross-plugin consumption callbacks; contains no inner classes. */
public final class NativeConsumptionLookup extends ClassValue<Method[]> {
    public static final int GATE = 0;
    public static final int LUNCH_BAG = 1;
    public static final int BEFORE = 2;
    public static final int DISPATCHER = 3;
    private static final NativeConsumptionLookup CACHE = new NativeConsumptionLookup();

    private NativeConsumptionLookup() { }

    @Override
    protected Method[] computeValue(Class<?> type) {
        return new Method[]{
                find(type, "ictNativeConsumptionGate"),
                find(type, "ictLunchBagHandler"),
                find(type, "ictNativeConsumptionBefore"),
                find(type, "ictNativeConsumptionDispatcher")
        };
    }

    private static Method find(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException unrelated) {
            return null;
        }
    }

    public static Object invoke(Plugin plugin, int slot) throws ReflectiveOperationException {
        Method method = CACHE.get(plugin.getClass())[slot];
        return method == null ? null : method.invoke(plugin);
    }
}
