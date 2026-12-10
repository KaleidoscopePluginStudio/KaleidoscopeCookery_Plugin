package ict.minesunshineone.cookery.worldgen;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntUnaryOperator;

/**
 * Selection in the source village cookbook loot function, independent of the output stack adapter.
 * All lists are snapshots in original registration / recipe-manager order, not maps or sorted CE sets.
 * The caller must bind actual source-order ingredient representatives and only currently active recipes.
 */
public final class VillageCookbookSelector {
    public enum Station { POT, STOCKPOT }

    public record Recipe(String id,String result,int resultCount,List<String> ingredients) {
        public Recipe {
            Objects.requireNonNull(id);
            Objects.requireNonNull(result);
            ingredients=List.copyOf(ingredients);
            if(id.isBlank()||result.isBlank()||resultCount<1||resultCount>64||ingredients.size()>9
                    ||ingredients.stream().anyMatch(String::isBlank))throw new IllegalArgumentException("Invalid source recipe: "+id);
        }
    }

    /** Literal source record: station, actual input sequence, result stack count and original fuzzy flag. */
    public record Book(Station station,Recipe recipe,boolean fuzzy) {
        public Book { Objects.requireNonNull(station); Objects.requireNonNull(recipe); }
    }

    private final List<String> foodBites;
    private final Map<String,Book> firstByResult;
    private final List<Book> explicitBooks;

    public VillageCookbookSelector(List<String> orderedFoodBites,List<Recipe> orderedPot,
                                   List<Recipe> orderedStockpot,List<Book> explicitBooks) {
        foodBites=List.copyOf(orderedFoodBites);
        if(foodBites.stream().anyMatch(String::isBlank)||new HashSet<>(foodBites).size()!=foodBites.size())
            throw new IllegalArgumentException("Food-bite membership/order is not an exact registry snapshot");
        var records=new LinkedHashMap<String,Book>();
        index(records,Station.POT,List.copyOf(orderedPot));
        index(records,Station.STOCKPOT,List.copyOf(orderedStockpot));
        firstByResult=Map.copyOf(records);
        this.explicitBooks=List.copyOf(explicitBooks);
    }

    /** Exactly the one draw from the native loot context; an unmatched drawn food never rerolls. */
    public Optional<Book> select(IntUnaryOperator nextLootInt) {
        Objects.requireNonNull(nextLootInt);
        if(!explicitBooks.isEmpty())return Optional.of(explicitBooks.get(nextLootInt.applyAsInt(explicitBooks.size())));
        if(foodBites.isEmpty())return Optional.empty();
        return Optional.ofNullable(firstByResult.get(foodBites.get(nextLootInt.applyAsInt(foodBites.size()))));
    }

    private static void index(Map<String,Book> out,Station station,List<Recipe> recipes) {
        var ids=new HashSet<String>();
        for(Recipe recipe:recipes){
            if(!ids.add(recipe.id()))throw new IllegalArgumentException("Duplicate active source recipe: "+recipe.id());
            out.putIfAbsent(recipe.result(),new Book(station,recipe,false));
        }
    }
}
