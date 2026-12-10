package ict.minesunshineone.cookery.oaktable;

import java.util.List;

public final class OakTableRules {
    public static final List<String> PARTS = List.of("right_bottom", "left_bottom", "right_top", "left_top");
    private OakTableRules() { }
    public static int[] offset(String facing, String part) {
        int[] forward = switch (facing) {
            case "north" -> new int[]{0,-1}; case "south" -> new int[]{0,1};
            case "east" -> new int[]{1,0}; case "west" -> new int[]{-1,0};
            default -> throw new IllegalArgumentException("Invalid table facing");
        };
        int leftX = forward[1], leftZ = -forward[0];
        return switch (part) {
            case "right_bottom" -> new int[]{0,0};
            case "left_bottom" -> new int[]{leftX,leftZ};
            case "right_top" -> forward;
            case "left_top" -> new int[]{forward[0]+leftX,forward[1]+leftZ};
            default -> throw new IllegalArgumentException("Invalid table part");
        };
    }
}
