package ict.minesunshineone.cookery.bambootray;

/** Deterministic state rules from the pinned source tray, independent of CraftEngine and the world. */
final class BambooTrayRules {
    static final int SLOT_COUNT = 4;
    static final int PERIOD = 19;
    enum Stage { NONE, DRYING, WETTING }
    record Progress(Stage completion, int ticks, boolean converted) { }

    private BambooTrayRules() { }
    static int slot(double x,double z) { return (z>=.5?2:0)+(x>=.5?1:0); }
    static boolean due(long time,int x,int y,int z) { return (time+(long)x+y+z)%PERIOD==0; }
    static Stage climate(boolean wet,boolean dry) { return wet ? Stage.WETTING : dry ? Stage.DRYING : Stage.NONE; }
    static Progress advance(Stage complete,int current,Stage condition,int duration) {
        if (condition==Stage.NONE || condition==complete) return new Progress(complete,current,false);
        if (duration<=0) return new Progress(complete,0,false);
        int progress=(complete==Stage.NONE?current:0)+PERIOD;
        return progress>=duration ? new Progress(condition,duration,true) : new Progress(Stage.NONE,progress,false);
    }
    static boolean restoresNativeLastItem(long removed,long now,int oldCount,int candidateCount){ return removed==now && oldCount==candidateCount; }
    static int batchCount(int current,int resultEach,int max) { return (int)Math.min(max,(long)current*resultEach); }
    static int visibleCopies(int count) { return count<=1 ? count : Math.min(5,(count-1)/16+2); }
}
