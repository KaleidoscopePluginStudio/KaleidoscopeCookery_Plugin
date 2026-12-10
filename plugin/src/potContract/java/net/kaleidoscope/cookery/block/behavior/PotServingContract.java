package net.kaleidoscope.cookery.block.behavior;

import net.momirealms.craftengine.core.util.Key;

public final class PotServingContract {
    public static void main(String[] args) {
        var rice = Key.of("kaleidoscopecookery:cooked_rice");
        var bowl = Key.of("minecraft:bowl");
        var paper = Key.of("minecraft:paper");
        require(PotServing.covers(rice, rice, 1, 1), "custom rice carrier must collect");
        require(!PotServing.covers(rice, paper, 1, 1), "underlying vanilla carrier must not impersonate rice");
        require(!PotServing.covers(bowl, Key.of("test:custom_bowl"), 3, 3), "custom bowl must not impersonate plain bowl");
        require(!PotServing.covers(bowl, bowl, 2, 3), "partially filled held stack cannot debit or serve any portion");
        require(PotServing.covers(bowl, bowl, 3, 3) && PotServing.covers(bowl, bowl, 5, 3), "exact or sufficient held stack can collect");
        require(PotServing.covers(null, null, 0, 3) && !PotServing.covers(null, bowl, 4, 3), "existing hand-only route did not keep its scope");
        require(!PotServing.covers(bowl, bowl, 5, 0), "empty result cannot debit");
        System.out.println("Pot serving: custom identity, bound held stack and complete-batch policy passed");
    }

    private static void require(boolean expected, String message) {
        if (!expected) throw new AssertionError(message);
    }
}
