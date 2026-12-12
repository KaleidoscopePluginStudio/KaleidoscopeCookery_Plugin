package ict.minesunshineone.kaleido.tundra;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.LinkedHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;

/** Reuses explicitly marked server fallback rows; no new mob-effect instances or protocol transactions. */
public final class EffectStatusOverlay {
    private static final String MARKER = "ict_kaleidoscope:effect_hud/v1";
    private static final String EFFECT_MARKER = "ict_kaleidoscope:status_effect/v1/";
    private static final int MAX_ENTRIES = 72;
    private final IdentityHashMap<Component,List<Entry>> parsed = new IdentityHashMap<>();
    private record Entry(Component icon,Component full,InventoryEntry inventory) {}
    public record InventoryEntry(Identifier id,int amplifier,String time,Component fallbackIcon) {}

    public List<InventoryEntry> inventory(Collection<LerpingBossEvent> events) {
        if (parsed.size()>128) parsed.clear();
        var distinct=new LinkedHashMap<Identifier,InventoryEntry>();
        for(var event:events) for(var entry:entries(event.getName())) {
            var item=entry.inventory();
            if(item==null)continue;
            distinct.putIfAbsent(item.id(),item);
            if(distinct.size()==MAX_ENTRIES)return List.copyOf(distinct.values());
        }
        return List.copyOf(distinct.values());
    }

    public Collection<LerpingBossEvent> ordinary(Collection<LerpingBossEvent> events) {
        if (parsed.size()>128) parsed.clear();
        ArrayList<LerpingBossEvent> ordinary=null;
        int index=0;
        for(var event:events){
            if(!entries(event.getName()).isEmpty()){
                if(ordinary==null){
                    ordinary=new ArrayList<>(events.size());
                    int prior=0;
                    for(var before:events){if(prior++==index)break;ordinary.add(before);}
                }
            }else if(ordinary!=null)ordinary.add(event);
            index++;
        }
        return ordinary==null?events:ordinary;
    }

    private List<Entry> entries(Component title){
        if (!MARKER.equals(title.getStyle().getInsertion())) return List.of();
        return parsed.computeIfAbsent(title,EffectStatusOverlay::decode);
    }

    private static List<Entry> decode(Component title){
        if(title.getContents()!=PlainTextContents.EMPTY)return List.of();
        var parts=title.getSiblings();
        if(parts.size()<2||parts.size()>23)return List.of();
        var list=new ArrayList<Entry>(6);
        int i=0;
        while(i<parts.size()){
            if(list.size()>=6||i+1>=parts.size())return List.of();
            var icon=parts.get(i++);
            if(!icon.getSiblings().isEmpty())return List.of();
            Component time=parts.get(i++);
            if(!isDurationPart(time)){
                if(i>=parts.size())return List.of();
                time=parts.get(i++);
                if(!isDurationPart(time))return List.of();
            }
            if(i<parts.size()){
                if(!parts.get(i++).getString(4).equals("   ")||i>=parts.size())return List.of();
            }
            var plain=(PlainTextContents)time.getContents();
            list.add(new Entry(icon,Component.empty().append(icon).append(time),decodeInventory(icon,plain.text())));
        }
        return List.copyOf(list);
    }

    private static boolean isDurationPart(Component part){
        return part.getSiblings().isEmpty()
                && part.getContents() instanceof PlainTextContents plain
                && plain.text().length()<=24
                && plain.text().startsWith(" ");
    }

    private static InventoryEntry decodeInventory(Component icon,String durationLabel){
        var marker=icon.getStyle().getInsertion();
        // Older opaque glyph rows still draw in the HUD but cannot invent Inventory names.
        if(marker==null||marker.length()>170||!marker.startsWith(EFFECT_MARKER))return null;
        int split=marker.lastIndexOf('/');
        if(split<=EFFECT_MARKER.length()||split==marker.length()-1)return null;
        String idText=marker.substring(EFFECT_MARKER.length(),split);
        if(idText.indexOf(':')<1)return null;
        var id=Identifier.tryParse(idText);
        if(id==null||!(id.getNamespace().startsWith("kaleidoscope_")||id.getNamespace().equals("kaleidoscopecookery")))return null;
        int amp;
        try {amp=Integer.parseInt(marker.substring(split+1));}catch(NumberFormatException ignored){return null;}
        if(amp<0||amp>255)return null;
        String prefix=amp==0?" ":" "+(amp+1)+" ";
        if(!durationLabel.startsWith(prefix)||durationLabel.length()==prefix.length())return null;
        return new InventoryEntry(id,amp,durationLabel.substring(prefix.length()),icon);
    }

    public void extract(GuiGraphicsExtractor graphics,Font font,Collection<LerpingBossEvent> events){
        List<Entry> items=null;int normal=0, surplus=0;
        for(var event:events){
            var entries=entries(event.getName());
            if(entries.isEmpty()){normal++;continue;}
            if(items==null)items=new ArrayList<>();
            for(var entry:entries){if(items.size()<MAX_ENTRIES)items.add(entry);else surplus++;}
        }
        if(items==null)return;
        int height=graphics.guiHeight();
        // Mirror the native normal-boss vertical extent, but do not change its list or budget.
        int bossY=12,bossBottom=0;
        for(int i=0;i<normal;i++){
            bossBottom=bossY+5;
            bossY+=19;
            if(bossY>=height/3)break;
        }
        // Native potion icons use two 26px rows at the right; retain their whole strip.
        int top=Math.max(54,bossBottom+6),bottom=height-36;
        int[] full=new int[items.size()], icons=new int[items.size()];
        for(int i=0;i<items.size();i++){
            full[i]=font.width(items.get(i).full());
            icons[i]=font.width(items.get(i).icon());
        }
        int summaryWidth=font.width("+"+(items.size()+surplus));
        var plan=EffectStatusLayout.arrange(graphics.guiWidth(),top,bottom,full,icons,summaryWidth);
        if(plan.slots().isEmpty())return;
        graphics.nextStratum();
        for(var entry:plan.slots()){
            if(entry.index()<0)graphics.text(font,"+"+(plan.omitted()+surplus),entry.x(),entry.y(),-1);
            else{
                var item=items.get(entry.index());
                graphics.text(font,plan.iconsOnly()?item.icon():item.full(),entry.x(),entry.y(),-1);
            }
        }
    }
}
