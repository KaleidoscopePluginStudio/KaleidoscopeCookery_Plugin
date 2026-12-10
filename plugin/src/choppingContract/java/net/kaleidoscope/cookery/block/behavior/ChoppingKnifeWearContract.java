package net.kaleidoscope.cookery.block.behavior;

/** Deterministic checks for the original half-open 25% roll and creative guard. */
public final class ChoppingKnifeWearContract {
    private ChoppingKnifeWearContract() {}

    public static void main(String[] args) {
        require(ChoppingKnifeWear.shouldDamage(false, () -> 0.0), "zero must cost one durability");
        require(ChoppingKnifeWear.shouldDamage(false, () -> Math.nextDown(0.25)), "just below quarter must wear");
        require(!ChoppingKnifeWear.shouldDamage(false, () -> 0.25), "quarter itself does not wear");
        require(!ChoppingKnifeWear.shouldDamage(false, () -> Math.nextDown(1.0)), "high roll must not wear");
        require(!ChoppingKnifeWear.shouldDamage(true, () -> { throw new AssertionError("creative rolled"); }), "creative must not wear");
        int[] attempts = {0};
        require(ChoppingKnifeWear.shouldDamage(false, () -> { attempts[0]++; return .125; }) && attempts[0] == 1,
                "one random draw per successful survival click");
        System.out.println("Chopping knife wear: source threshold and creative guard passed");
    }

    private static void require(boolean expected, String message) {
        if (!expected) throw new AssertionError(message);
    }
}
