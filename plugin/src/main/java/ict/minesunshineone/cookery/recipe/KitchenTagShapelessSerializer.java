package ict.minesunshineone.cookery.recipe;

import net.kaleidoscope.cookery.api.ItemTags;
import net.momirealms.craftengine.core.item.recipe.CustomShapelessRecipe;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.ConfigConstants;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.util.Key;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.HashSet;
import java.util.function.Function;
import java.util.function.Predicate;

/** Bridge the Kitchen add-on ingredient registry into an ordinary native workbench recipe. */
public final class KitchenTagShapelessSerializer extends CustomShapelessRecipe.Serializer {
    public static final Key ID=Key.of("kaleidoscopecookery:tag_shapeless");
    private static final String PREFIX="craftengine:";

    @Override public CustomShapelessRecipe readConfig(Key id, ConfigSection section) {
        var variants=section.getNonNullValue("ingredients",ConfigConstants.ARGUMENT_LIST).getAsList(value -> {
            String key=value.getAsString();
            if(!key.startsWith("#"))return (Object)key;
            return (Object)resolve(key.substring(1), tag -> ItemTags.instance().members(Key.of(tag)),
                    item -> CraftEngine.instance().itemManager().getBuildableItem(Key.of(item)).isPresent());
        });
        var resolved=new LinkedHashMap<>(section.values());resolved.put("ingredients",variants);
        return super.readConfig(id,section.withSamePath(resolved));
    }

    static List<String> resolve(String tag,Function<String,Set<String>> members,Predicate<String> installed) {
        var present=new TreeSet<String>();expand(tag,members,installed,new HashSet<>(),present);
        if(present.isEmpty())throw new IllegalArgumentException("No installed Kitchen ingredients in #"+tag);
        return List.copyOf(present);
    }

    private static void expand(String tag,Function<String,Set<String>> members,Predicate<String> installed,
                               Set<String> current,Set<String> result) {
        if(current.size()>=8||!current.add(tag))throw new IllegalArgumentException("Cyclic or too deep Kitchen tag #"+tag);
        for(String value:members.apply(tag)) {
            if(value.startsWith("#"))expand(value.substring(1),members,installed,current,result);
            else {
                String candidate=value.startsWith(PREFIX)?value.substring(PREFIX.length()):value;
                if(installed.test(candidate))result.add(candidate);
            }
        }
        current.remove(tag);
    }
}
