package ict.minesunshineone.kaleido.tundra;

import java.util.ArrayList;
import java.util.List;

/** Packs whole effect entries; never splits a label or paints beneath the protected HUD area. */
final class EffectStatusLayout {
    static final int PITCH = 15;
    private static final int GAP = 5;
    record Slot(int index, int x, int y) {}
    record Layout(List<Slot> slots, int omitted, boolean iconsOnly) {}
    private EffectStatusLayout() {}

    static Layout arrange(int width, int top, int bottom, int[] full, int[] icons, int summaryWidth) {
        if (full.length != icons.length) throw new IllegalArgumentException("unpaired entries");
        var normal = place(width, top, bottom, full, full.length, 0, false);
        if (normal.omitted == 0) return normal;
        var compact = place(width, top, bottom, icons, icons.length, 0, true);
        if (compact.omitted == 0) return compact;
        // Keep an explicit overflow receipt rather than silently hiding the tail as BossHealthOverlay does.
        var clipped = place(width, top, bottom, icons, Math.max(0, compact.slots.size()-1), summaryWidth, true);
        while (clipped.slots.stream().noneMatch(slot -> slot.index == -1) && !clipped.slots.isEmpty()) {
            clipped = place(width, top, bottom, icons, clipped.slots.size()-1, summaryWidth, true);
        }
        return clipped;
    }

    private static Layout place(int width, int top, int bottom, int[] sizes, int limit, int summary, boolean compact) {
        var output = new ArrayList<Slot>();
        int max = width - 8;
        int used = 0, y = top, first = 0, count = 0;
        for (int i=0; i<limit+(summary>0?1:0); i++) {
            int item = i==limit ? summary : sizes[i];
            if (item > max || item <= 0) break;
            int gap = used==0 ? 0 : GAP;
            if (used+gap+item > max) {
                center(output, first, width, used);
                used=0;gap=0;first=output.size();y+=PITCH;
            }
            if (y+11 > bottom) break;
            output.add(new Slot(i==limit?-1:i, used+gap, y));
            used+=gap+item;
            if(i<limit)count++;
        }
        center(output, first, width, used);
        return new Layout(List.copyOf(output),sizes.length-count,compact);
    }

    private static void center(List<Slot> rows, int first, int width, int used) {
        int offset=(width-used)/2;
        for(int i=first;i<rows.size();i++) {
            var old=rows.get(i);
            rows.set(i,new Slot(old.index,old.x+offset,old.y));
        }
    }
}
