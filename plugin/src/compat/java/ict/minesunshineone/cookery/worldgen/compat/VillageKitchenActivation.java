package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.kaleidoscope.cookery.util.RecipeUtils;
import net.minecraft.world.level.storage.loot.LootTable;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.inventory.ItemStack;

/** The cold activation boundary: validate real data and CE recipes before any of the five house additions are visible. */
public final class VillageKitchenActivation implements AutoCloseable {
    private static final String MANIFEST_HASH = "e36ebc7eaf354d256da590485c7f90ff6031b54b05271843610132cb7ada4bb0";
    private static final String PROFILE_HASH = "cb8f94e6d1eeff319b1c98529f7a28ebc6a9677754b366500279511aa5c75e47";
    private static final String HIDDEN_SEQUENCE = "kaleidoscope_cookery:chest/village_hide_chest";
    private final VillageKitchenPlacement placement;
    private final VillageCookbookLoot loot;
    private final VillageKitchenPools pools;
    private boolean closed;

    /** Return the content of every active pack resource of this exact archive-relative name in load order. */
    @FunctionalInterface public interface ResourceStack { List<byte[]> read(String archivePath) throws IOException; }

    private record Entry(VillageCookbookSelector.Book book,String liquid) {}
    private record Parsed(Map<String,List<VillageKitchenPlacement.Marker>> layouts,VillageCookbookSelector selector,List<Entry> recipes) {}

    /** Must be called from the server lifecycle when neither native resources nor the CE recipe registry is reloading. */
    public static VillageKitchenActivation enable(Instrumentation agent,byte[] manifest,byte[] originalProfile,ResourceStack resources,
            Map<String,?> installedHouses,Object cropProcessors,Object ordinaryTable,Object hiddenTable) throws IOException {
        return enable(agent,manifest,originalProfile,resources,installedHouses,cropProcessors,ordinaryTable,hiddenTable,true,()->{});
    }

    static VillageKitchenActivation enable(Instrumentation agent,byte[] manifest,byte[] originalProfile,ResourceStack resources,
            Map<String,?> installedHouses,Object cropProcessors,Object ordinaryTable,Object hiddenTable,
            boolean generate,Runnable beforePublish) throws IOException {
        var data = inspect(manifest,originalProfile,resources);
        verifyHidden(ordinaryTable,hiddenTable);
        var rejected = blockedRecipes(data.recipes());
        if (!rejected.isEmpty()) throw new IllegalStateException("Village kitchen native recipes not admitted: "+rejected);
        return new VillageKitchenActivation(agent,data,installedHouses,cropProcessors,ordinaryTable,generate,beforePublish);
    }

    private VillageKitchenActivation(Instrumentation agent,Parsed data,Map<String,?> houses,Object processor,Object ordinary,
                                     boolean generate,Runnable beforePublish) {
        var cleanups = new ArrayList<AutoCloseable>();
        try {
            placement = new VillageKitchenPlacement(agent,data.layouts());
            cleanups.add(placement);
            loot = new VillageCookbookLoot(agent,ordinary,data.selector());
            cleanups.add(loot);
            beforePublish.run();
            // Never publish even a transient pool overlay in preservation-only mode.
            pools = generate ? new VillageKitchenPools(agent,houses,processor) : null;
        } catch (RuntimeException|Error failure) {
            for (var prior:cleanups.reversed()) try{prior.close();}catch(Exception cleanup){failure.addSuppressed(cleanup);}
            throw failure;
        }
    }

    /** Stop creating new starts, but keep existing undecorated starts and unopened village chests functional. */
    public synchronized void stopStarting() { if (pools != null) pools.close(); }

    /** Only for fully stopped gameplay. Persisted starts and unopened chests still need the two callbacks. */
    @Override public synchronized void close() {
        if (closed) return;
        // If reachability cannot be withdrawn, never disable the handlers beneath it.
        stopStarting();
        closed=true;
        try { loot.close(); }
        finally { placement.close(); }
    }

    private static Parsed inspect(byte[] manifestRaw,byte[] profileRaw,ResourceStack source) throws IOException {
        if (!MANIFEST_HASH.equals(digest(manifestRaw)) || !PROFILE_HASH.equals(digest(profileRaw)))
            throw new IllegalArgumentException("Different verified 26.3 village asset contract or original cookbook profile");
        var manifest = json(manifestRaw);
        var resources = manifest.getAsJsonObject("per_asset_sha256");
        int assets=0;
        for(var e:resources.entrySet()) {
            if(!e.getKey().startsWith("data/"))continue;
            List<byte[]> stack=source.read(e.getKey());
            if(stack.size()!=1 || !e.getValue().getAsString().equals(digest(stack.getFirst())))
                throw new IllegalStateException("Missing, changed or shadowed village asset: "+e.getKey());
            assets++;
        }
        if(assets!=8)throw new IllegalStateException("Incomplete village resource contract");
        var layouts=new HashMap<String,List<VillageKitchenPlacement.Marker>>();
        for (String style:VillageKitchenPools.STYLES) {
            var pool=manifest.getAsJsonObject("pools").getAsJsonObject(style);
            String template=VillageKitchenPools.kitchenId(style);
            var markers=new ArrayList<VillageKitchenPlacement.Marker>();
            for(var item:pool.getAsJsonArray("markers")) {
                var marker=item.getAsJsonObject();var p=marker.getAsJsonArray("local");
                markers.add(new VillageKitchenPlacement.Marker(p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt(),marker.get("level").getAsInt()));
            }
            layouts.put(template,List.copyOf(markers));
        }
        var profile=json(profileRaw);
        var pool=new ArrayList<String>();
        for(var word:profile.getAsJsonArray("roster"))pool.add(word.getAsString());
        var pots=new ArrayList<VillageCookbookSelector.Recipe>(); var stocks=new ArrayList<VillageCookbookSelector.Recipe>();
        var records=new ArrayList<Entry>();
        for(var input:profile.getAsJsonArray("records")) {
            var item=input.getAsJsonObject();var slots=new ArrayList<String>();
            for(var slot:item.getAsJsonArray("ingredients"))slots.add(slot.getAsString());
            var station=VillageCookbookSelector.Station.valueOf(item.get("station").getAsString().toUpperCase(Locale.ROOT));
            var recipe=new VillageCookbookSelector.Recipe(item.get("recipe").getAsString(),item.get("target").getAsString(),item.get("count").getAsInt(),slots);
            String liquid=null;
            if(station==VillageCookbookSelector.Station.POT) pots.add(recipe);
            else {
                stocks.add(recipe);
                liquid=switch(item.get("source_liquid").getAsString()) {
                    case "minecraft:water" -> "minecraft:water_bucket";
                    case "minecraft:lava" -> "minecraft:lava_bucket";
                    default -> item.get("source_liquid").getAsString();
                };
            }
            records.add(new Entry(new VillageCookbookSelector.Book(station,recipe,false),liquid));
        }
        return new Parsed(Map.copyOf(layouts),new VillageCookbookSelector(pool,pots,stocks,List.of()),List.copyOf(records));
    }

    private static JsonObject json(byte[] raw){return JsonParser.parseString(new String(raw,StandardCharsets.UTF_8)).getAsJsonObject();}
    private static String digest(byte[] raw) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)); }
        catch(NoSuchAlgorithmException unavailable) { throw new AssertionError(unavailable); }
    }

    private static void verifyHidden(Object ordinary, Object hidden) {
        if (ordinary == hidden || !(hidden instanceof LootTable) || !(ordinary instanceof LootTable)) {
            throw new IllegalArgumentException("Missing registered village loot tables");
        }
        try {
            Field sequence = LootTable.class.getDeclaredField("randomSequence");
            if (!sequence.trySetAccessible()) {
                throw new IllegalAccessException("loot randomSequence");
            }
            if (!((Optional<?>) sequence.get(hidden)).map(Object::toString).orElse("").equals(HIDDEN_SEQUENCE)) {
                throw new IllegalArgumentException("Unverified hidden loot table identity");
            }
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException("Cannot read native hidden loot table", changed);
        }
    }

    private static List<String> blockedRecipes(List<Entry> rows) {
        var recipes=FoodRecipeRegistry.instance();
        if(recipes.isConfigurationLoading())throw new IllegalStateException("CE recipe publication is in progress");
        long generation=recipes.generation();
        var rejection=recipes.readSnapshot(()->{
            var bad=new ArrayList<String>();
            for(Entry entry:rows) {
                var book=entry.book();var recipe=book.recipe();
                var appliance=book.station()==VillageCookbookSelector.Station.POT?ApplianceType.POT:ApplianceType.STOCKPOT;
                var inputs=recipe.ingredients().stream().map(Key::of).toList();
                // Stored books and world fences require the definition, not permission to start a batch.
                if(!recipes.matchesCookingDefinition(appliance,inputs,entry.liquid()==null?null:Key.of(entry.liquid()),
                        recipe.result(),recipe.resultCount())) {bad.add(recipe.id());continue;}
                var blank=InventoryUtils.createOrEmpty(ItemKeys.RECIPE_ITEM_NO_RECIPE).platformItem();
                if(!(blank instanceof ItemStack b) || !RecipeUtils.hasRecipe(VillageCookbookItem.materialize(b,Optional.of(book)))) bad.add(recipe.id());
            }
            return List.copyOf(bad);
        });
        if(recipes.isConfigurationLoading()||recipes.generation()!=generation)
            throw new IllegalStateException("CE recipes changed while preparing village kitchens");
        return rejection;
    }
}
