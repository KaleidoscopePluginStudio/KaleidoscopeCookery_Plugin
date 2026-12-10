package ict.minesunshineone.addons.effect;

import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Vanilla mob-effect registries are fixed; CE font icons use separate, owned boss bars. */
public final class EffectHud implements AutoCloseable {
    private record Row(Player player,List<BossBar> bars) { }
    private record Entry(String id,int ticks,int level) { }
    private final JavaPlugin plugin;
    private final String namespace;
    private final Map<UUID,Row> rows=new ConcurrentHashMap<>();
    private final AtomicBoolean reported=new AtomicBoolean();
    private volatile boolean closed;
    public EffectHud(JavaPlugin plugin,String namespace){this.plugin=plugin;this.namespace=namespace;}
    public void update(Player player,LivingEffects effects){
        try{updateOwned(player,effects);}catch(RuntimeException|LinkageError error){report(error);}
    }
    private void updateOwned(Player player,LivingEffects effects){
        if(closed||!Bukkit.isOwnedByCurrentRegion(player))return;
        var entries=new TreeMap<String,Entry>();
        effects.durations(player).forEach((id,ticks)->entries.put(id,new Entry(id,ticks,effects.amplifier(player,id))));
        if(entries.isEmpty()){remove(player);return;}
        Row before=rows.get(player.getUniqueId());
        List<BossBar> bars=before!=null&&before.player==player?new ArrayList<>(before.bars):new ArrayList<>();
        var values=new ArrayList<>(entries.values());int needed=(values.size()+5)/6;
        while(bars.size()>needed)bars.removeLast();
        for(int i=0;i<needed;i++){
            // Invisible on the vanilla fallback, explicit opt-in for the Fabric client.
            Component title=Component.empty().insertion("ict_kaleidoscope:effect_hud/v1");
            for(int j=i*6;j<Math.min(values.size(),(i+1)*6);j++){
                if(j>i*6)title=title.append(Component.text("   "));
                Entry entry=values.get(j);title=title.append(icon(entry.id).insertion("ict_kaleidoscope:status_effect/v1/"+entry.id+"/"+entry.level)).append(Component.text(" "+(entry.level>0?(entry.level+1)+" ":"")+time(entry.ticks),NamedTextColor.WHITE));
            }
            if(i==bars.size())bars.add(BossBar.bossBar(title,0,BossBar.Color.WHITE,BossBar.Overlay.PROGRESS));
            else if(!bars.get(i).name().equals(title))bars.get(i).name(title);
        }
        Row row=new Row(player,List.copyOf(bars));
        synchronized(rows){if(closed)return;rows.put(player.getUniqueId(),row);}
        if(before!=null)hideRetired(before);
        for(var bar:row.bars)if(before==null||before.player!=player||!before.bars.contains(bar))player.showBossBar(bar);
        if(closed||rows.get(player.getUniqueId())!=row)hideRetired(row);
    }
    private Component icon(String id){
        Key effect=Key.of(id);var image=CraftEngine.instance().fontManager().bitmapImageById(Key.of(namespace,"status/"+effect.namespace()+"/"+effect.value()));
        if(image.isPresent()){var bitmap=image.get();return Component.text(new String(Character.toChars(bitmap.codepointAt(0,0)))).font(net.kyori.adventure.key.Key.key(bitmap.font().asString())).color(NamedTextColor.WHITE);}
        return Component.translatable("effect."+effect.namespace()+"."+effect.value()).color(NamedTextColor.WHITE);
    }
    static String time(int ticks){long seconds=Math.max(0L,ticks)/20;if(seconds>=86400)return seconds/86400+"d "+seconds%86400/3600+"h";if(seconds>=3600)return seconds/3600+":"+two(seconds%3600/60)+":"+two(seconds%60);return seconds/60+":"+two(seconds%60);}
    private static String two(long value){return value<10?"0"+value:Long.toString(value);}
    private void report(Throwable error){if(reported.compareAndSet(false,true))plugin.getLogger().log(java.util.logging.Level.WARNING,"Effect HUD update failed; gameplay effects remain active",error);}
    private void hideRetired(Row row){
        Runnable hide=()->{try{Row current=rows.get(row.player.getUniqueId());for(var bar:row.bars)if(current==null||current.player!=row.player||!current.bars.contains(bar))row.player.hideBossBar(bar);}catch(RuntimeException|LinkageError error){report(error);}};
        try{if(Bukkit.isOwnedByCurrentRegion(row.player))hide.run();else{var owner=Bukkit.getPluginManager().getPlugin("CraftEngine");if(owner!=null&&owner.isEnabled())row.player.getScheduler().run(owner,task->hide.run(),null);}}catch(RuntimeException|LinkageError error){report(error);}
    }
    public void remove(Player player){Row row=rows.get(player.getUniqueId());if(row!=null&&row.player==player&&rows.remove(player.getUniqueId(),row))hideRetired(row);}
    @Override public void close(){
        List<Row> retiring;synchronized(rows){closed=true;retiring=List.copyOf(rows.values());rows.clear();}
        for(var row:retiring)hideRetired(row);
    }
}
