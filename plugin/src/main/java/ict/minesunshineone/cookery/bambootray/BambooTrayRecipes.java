package ict.minesunshineone.cookery.bambootray;

import net.momirealms.craftengine.core.util.Key;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/** Lossless built-in import of the fixed original simple-ingredient recipes. */
final class BambooTrayRecipes {
    static final String RESOURCE="kitchen-source/bamboo-tray.tsv";
    record Recipe(Key output,int count,int duration) { }
    private static final class Loaded {
        static final Map<BambooTrayRules.Stage,Map<Key,Recipe>> RECIPES=load();
    }
    private BambooTrayRecipes() { }
    static Recipe find(BambooTrayRules.Stage mode,Key input) { return Loaded.RECIPES.getOrDefault(mode,Map.of()).get(input); }
    static void verify() { if(Loaded.RECIPES.size()!=2)throw new IllegalStateException("Missing bamboo tray climate"); }
    private static Map<BambooTrayRules.Stage,Map<Key,Recipe>> load() {
        var result=new EnumMap<BambooTrayRules.Stage,Map<Key,Recipe>>(BambooTrayRules.Stage.class);
        var stream=BambooTrayRecipes.class.getClassLoader().getResourceAsStream(RESOURCE);
        if(stream==null)throw new IllegalStateException("Missing bundled "+RESOURCE);
        try(var reader=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            String line;
            while((line=reader.readLine())!=null) {
                if(line.isBlank()||line.startsWith("#"))continue;
                var s=line.split("\t",-1);
                if(s.length!=5)throw new IllegalArgumentException("Invalid bamboo tray row: "+line);
                var mode=BambooTrayRules.Stage.valueOf(s[0]);int n=Integer.parseInt(s[3]),tick=Integer.parseInt(s[4]);
                if(mode==BambooTrayRules.Stage.NONE||n<1||tick<1)throw new IllegalArgumentException("Invalid bamboo tray recipe: "+line);
                if(result.computeIfAbsent(mode,k->new HashMap<>()).putIfAbsent(Key.of(s[1]),new Recipe(Key.of(s[2]),n,tick))!=null)
                    throw new IllegalArgumentException("Duplicate bamboo tray input: "+line);
            }
        } catch(IOException e){throw new IllegalStateException("Cannot read bundled bamboo tray recipes",e);}
        if(result.getOrDefault(BambooTrayRules.Stage.DRYING,Map.of()).size()!=5||result.getOrDefault(BambooTrayRules.Stage.WETTING,Map.of()).size()!=23)
            throw new IllegalStateException("Expected source 5 drying and 23 wetting recipes");
        result.replaceAll((k,v)->Map.copyOf(v));
        return Map.copyOf(result);
    }
}
