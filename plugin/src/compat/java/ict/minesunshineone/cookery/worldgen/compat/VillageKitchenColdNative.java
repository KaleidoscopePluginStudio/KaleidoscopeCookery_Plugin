package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import java.util.function.Predicate;

/** Server-classloader fence used before the CE registry is usable. */
public final class VillageKitchenColdNative {
    public static volatile boolean ready;
    public static volatile Predicate<Object> kitchen, unopenedBox;

    private VillageKitchenColdNative() {}

    public static void checkKitchen(Object element) {
        var scope=kitchen;
        if (!ready&&scope!=null&&scope.test(element)) throw new IllegalStateException("Village kitchen placement requested before its CE handlers were ready");
    }

    public static void checkChest(Object chest) {
        var scope=unopenedBox;
        if (!ready&&scope!=null&&scope.test(chest)) throw new IllegalStateException("Village kitchen chest is not yet ready to unpack");
    }
}
