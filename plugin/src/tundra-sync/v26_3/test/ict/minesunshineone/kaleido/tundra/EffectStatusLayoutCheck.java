package ict.minesunshineone.kaleido.tundra;

import java.util.Arrays;

public final class EffectStatusLayoutCheck {
    private static void require(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        int[] full={38,46,45,47,37,36,39,38,37}; int[] icons=new int[full.length];Arrays.fill(icons,13);
        var normal=EffectStatusLayout.arrange(640,54,324,full,icons,20);
        require(normal.omitted()==0&&!normal.iconsOnly()&&normal.slots().size()==9);
        require(normal.slots().stream().allMatch(s->s.y()==54&&s.x()>0));
        var compact=EffectStatusLayout.arrange(214,54,84,new int[]{55,56,50,57,55,56,58,57,54},icons,20);
        require(compact.omitted()==0&&compact.iconsOnly()&&compact.slots().size()==9);
        require(compact.slots().stream().allMatch(s->s.y()>=54&&s.y()+11<=84&&s.x()+13<=210));
        int[] large=new int[72];Arrays.fill(large,14);
        var overflow=EffectStatusLayout.arrange(214,54,84,large,large,20);
        require(overflow.omitted()>0&&overflow.omitted()+overflow.slots().size()-1==72);
        require(overflow.slots().getLast().index()==-1);
        System.out.println("EffectStatusLayoutCheck passed");
    }
}
