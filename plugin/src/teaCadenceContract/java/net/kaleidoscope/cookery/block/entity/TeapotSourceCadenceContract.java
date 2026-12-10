package net.kaleidoscope.cookery.block.entity;

public final class TeapotSourceCadenceContract {
    public static void main(String[] args) {
        int min = 9999, max = 0;
        for (int hash = -23; hash < 23; hash++) {
            int a = finish(200, 240, hash, true);
            min = Math.min(min, a); max = Math.max(max, a);
            require(finish(200, 240, hash, false) == 440, "legacy ticks changed");
        }
        require(min == 484 && max == 506, "phase window changed");
        require(TeapotSourceCadence.applies("kaleidoscopecookery:source_tea/butter_tea",12),"fixed tea not covered");
        require(TeapotSourceCadence.applies("kaleidoscopecookery:source_mystery_tea",4),"original wrong-input tea cadence missing");
        require(!TeapotSourceCadence.applies("custom:tea",12) && !TeapotSourceCadence.applies("kaleidoscopecookery:source_tea/modern",0),"custom continuous timing changed");
        System.out.println("Source Teapot cadence: phases 484–506 ticks; pre-upgrade and custom timers unchanged");
    }
    private static int finish(int first, int second, int hash, boolean source) {
        int remaining=first, phase=0;
        for(int t=1;t<600;t++){
            if(source&&!TeapotSourceCadence.due(t,hash))continue;
            if(remaining>0){remaining=TeapotSourceCadence.afterPoll(remaining,source);if(TeapotSourceCadence.waitForNextPoll(remaining,source))continue;}
            if(phase++==1)return t;
            remaining=second;
        }
        throw new AssertionError("did not finish");
    }
    private static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
}
