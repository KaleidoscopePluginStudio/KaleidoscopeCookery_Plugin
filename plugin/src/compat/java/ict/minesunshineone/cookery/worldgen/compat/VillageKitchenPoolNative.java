package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import java.lang.invoke.MethodHandle;
import java.util.Map;

/** Server-loader hooks; immutable identity redirects are published as one complete five-pool view. */
public final class VillageKitchenPoolNative {
    public static volatile Map<Object,Object> redirects = Map.of();
    public static volatile Map<String,MethodHandle> calls = Map.of();

    private VillageKitchenPoolNative() {}

    public static Object redirect(Object pool) { return redirects.get(pool); }

    public static Object invoke(Object shadow,String method,Object[] arguments) throws Throwable {
        if (arguments.length == 0) return (Object)calls.get(method).invokeExact(shadow);
        if (arguments.length == 1) return (Object)calls.get(method).invokeExact(shadow,arguments[0]);
        throw new IllegalStateException("Unexpected native Jigsaw pool signature "+method);
    }
}
