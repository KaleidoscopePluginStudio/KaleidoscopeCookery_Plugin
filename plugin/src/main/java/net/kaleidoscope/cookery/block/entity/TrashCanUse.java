package net.kaleidoscope.cookery.block.entity;

/** Original Mod routing, after the furniture controller accepts a main-hand event. */
enum TrashCanUse {
    PASS, PUT, WITHDRAW;

    static TrashCanUse select(boolean emptyMainHand, boolean secondaryUseActive) {
        if (!emptyMainHand) {
            return PUT;
        }
        return secondaryUseActive ? WITHDRAW : PASS;
    }
}
