package ict.minesunshineone.cookery.worldgen;

import java.util.function.Consumer;
import java.util.function.BiFunction;

/** Loaded by the server, not a plugin loader. All types crossing the link belong to the JDK. */
public final class VillageCookbookLootBridge {
    public static volatile Object[] binding;

    private VillageCookbookLootBridge() {}

    @SuppressWarnings("unchecked")
    public static Consumer<Object> decorate(Object table,Object context,Consumer<Object> receiver) {
        var bound = binding;
        if (bound == null || bound[0] != table) return receiver;
        return ((BiFunction<Object,Consumer<Object>,Consumer<Object>>)bound[1]).apply(context,receiver);
    }
}
