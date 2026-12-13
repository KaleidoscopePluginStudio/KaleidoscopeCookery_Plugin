package ict.minesunshineone.cookery.oaktable;

import java.util.List;
import net.kaleidoscope.lib.block.GridMultiBlockStructure;

public final class OakTableRules {
    public static final List<String> PARTS = GridMultiBlockStructure.TABLE_2X2_PARTS;

    private OakTableRules() { }

    public static int[] offset(String facing, String part) {
        return GridMultiBlockStructure.offset2x2(facing, part);
    }
}
