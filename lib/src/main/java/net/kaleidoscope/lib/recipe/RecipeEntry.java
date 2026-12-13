package net.kaleidoscope.lib.recipe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Unified immutable recipe descriptor rendered by {@link RecipeHub}.
 * Supports 0..9 input slots (single or cycling alternatives, ordered steps, non-consumed tools),
 * liquids with optional mB quantities, carriers, byproducts with probabilities, processing notes,
 * and search terms.
 */
public record RecipeEntry(
        String id,
        ResultSlot result,
        List<InputSlot> inputs,
        boolean ordered,
        List<LiquidSlot> liquids,
        List<String> carriers,
        List<ByproductSlot> byproducts,
        List<String> notes,
        List<String> searchTerms
) {
    public static final int MAX_INPUTS = 9;

    public record ResultSlot(List<String> choices, int count, String displayName, List<String> extraLore, boolean glint) {
        public ResultSlot {
            Objects.requireNonNull(choices, "choices");
            choices = List.copyOf(choices);
            if (choices.isEmpty()) {
                throw new IllegalArgumentException("Result choices must not be empty");
            }
            for (String choice : choices) {
                if (choice == null || choice.isBlank()) {
                    throw new IllegalArgumentException("Result itemId must not be blank");
                }
            }
            if (count < 1 || count > 64) {
                throw new IllegalArgumentException("Result count must be in 1..64: " + count);
            }
            extraLore = extraLore == null ? List.of() : List.copyOf(extraLore);
        }

        public ResultSlot(String itemId, int count, String displayName, List<String> extraLore) {
            this(List.of(requireItemId(itemId)), count, displayName, extraLore, false);
        }

        private static String requireItemId(String itemId) {
            if (itemId == null || itemId.isBlank()) {
                throw new IllegalArgumentException("Result itemId must not be blank");
            }
            return itemId;
        }

        public String itemId() {
            return this.choices.get(0);
        }

        public static ResultSlot of(String itemId) {
            return new ResultSlot(List.of(requireItemId(itemId)), 1, null, List.of(), false);
        }

        public static ResultSlot of(String itemId, int count) {
            return new ResultSlot(List.of(requireItemId(itemId)), count, null, List.of(), false);
        }

        public static ResultSlot of(String itemId, int count, List<String> extraLore) {
            return new ResultSlot(List.of(requireItemId(itemId)), count, null, extraLore, false);
        }

        public static ResultSlot of(List<String> choices) {
            return new ResultSlot(choices, 1, null, List.of(), false);
        }

        public static ResultSlot of(List<String> choices, int count) {
            return new ResultSlot(choices, count, null, List.of(), false);
        }

        public static ResultSlot of(List<String> choices, int count, boolean glint) {
            return new ResultSlot(choices, count, null, List.of(), glint);
        }
    }

    public record InputSlot(List<String> choices, int count, boolean notConsumed,
                            String displayName, List<String> extraLore) {
        public InputSlot {
            Objects.requireNonNull(choices, "choices");
            choices = List.copyOf(choices);
            if (choices.isEmpty()) {
                throw new IllegalArgumentException("InputSlot choices must not be empty");
            }
            if (count < 1 || count > 64) {
                throw new IllegalArgumentException("InputSlot count must be in 1..64: " + count);
            }
            extraLore = extraLore == null ? List.of() : List.copyOf(extraLore);
        }

        public static InputSlot of(String itemId) {
            return new InputSlot(List.of(itemId), 1, false, null, List.of());
        }

        public static InputSlot of(String itemId, int count) {
            return new InputSlot(List.of(itemId), count, false, null, List.of());
        }

        public static InputSlot of(Collection<String> choices, int count) {
            return new InputSlot(List.copyOf(choices), count, false, null, List.of());
        }

        public static InputSlot tool(String itemId) {
            return new InputSlot(List.of(itemId), 1, true, null, List.of());
        }

        public static InputSlot tool(Collection<String> choices) {
            return new InputSlot(List.copyOf(choices), 1, true, null, List.of());
        }
    }

    public record LiquidSlot(String iconId, String label, int amountMb, List<String> extraLore) {
        public LiquidSlot {
            if (iconId == null || iconId.isBlank()) {
                throw new IllegalArgumentException("LiquidSlot iconId must not be blank");
            }
            if (amountMb < 0) {
                throw new IllegalArgumentException("LiquidSlot amountMb must be >= 0: " + amountMb);
            }
            extraLore = extraLore == null ? List.of() : List.copyOf(extraLore);
        }

        public static LiquidSlot of(String iconId) {
            return new LiquidSlot(iconId, null, 0, List.of());
        }

        public static LiquidSlot of(String iconId, int amountMb) {
            return new LiquidSlot(iconId, null, amountMb, List.of());
        }

        public static LiquidSlot of(String iconId, String label, int amountMb) {
            return new LiquidSlot(iconId, label, amountMb, List.of());
        }
    }

    public record ByproductSlot(String itemId, int count, double chance, List<String> extraLore) {
        public ByproductSlot {
            if (itemId == null || itemId.isBlank()) {
                throw new IllegalArgumentException("ByproductSlot itemId must not be blank");
            }
            if (count < 1 || count > 64) {
                throw new IllegalArgumentException("ByproductSlot count must be in 1..64: " + count);
            }
            if (Double.isNaN(chance) || chance < 0.0 || chance > 1.0) {
                throw new IllegalArgumentException("ByproductSlot chance must be in 0.0..1.0: " + chance);
            }
            extraLore = extraLore == null ? List.of() : List.copyOf(extraLore);
        }

        public static ByproductSlot of(String itemId, int count) {
            return new ByproductSlot(itemId, count, 1.0, List.of());
        }

        public static ByproductSlot of(String itemId, int count, double chance) {
            return new ByproductSlot(itemId, count, chance, List.of());
        }
    }

    public RecipeEntry {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("RecipeEntry id must not be blank");
        }
        Objects.requireNonNull(result, "result");
        inputs = inputs == null ? List.of() : List.copyOf(inputs);
        if (inputs.size() > MAX_INPUTS) {
            throw new IllegalArgumentException("RecipeEntry supports at most 9 input slots: " + id);
        }
        liquids = liquids == null ? List.of() : List.copyOf(liquids);
        carriers = carriers == null ? List.of() : List.copyOf(carriers);
        byproducts = byproducts == null ? List.of() : List.copyOf(byproducts);
        notes = notes == null ? List.of() : List.copyOf(notes);
        searchTerms = searchTerms == null ? List.of() : List.copyOf(searchTerms);
    }

    public static Builder builder(String id, String resultItemId) {
        return new Builder(id, ResultSlot.of(resultItemId, 1));
    }

    public static Builder builder(String id, String resultItemId, int resultCount) {
        return new Builder(id, ResultSlot.of(resultItemId, resultCount));
    }

    public static Builder builder(String id, ResultSlot result) {
        return new Builder(id, result);
    }

    public static RecipeEntry fromStationRecipe(StationRecipe recipe) {
        Objects.requireNonNull(recipe, "recipe");
        Builder builder = builder(recipe.id(), recipe.result(), recipe.count());
        int limit = Math.min(recipe.ingredients().size(), MAX_INPUTS);
        for (int i = 0; i < limit; i++) {
            List<String> sorted = recipe.ingredients().get(i).stream().sorted().toList();
            builder.input(sorted, 1);
        }
        if (recipe.carrier() != null && !recipe.carrier().isBlank()) {
            builder.carrier(recipe.carrier());
        }
        if (recipe.remainder() != null && !recipe.remainder().isBlank()) {
            builder.byproduct(recipe.remainder(), 1, 1.0);
        }
        if (recipe.ticks() > 0) {
            builder.note("加工时间：" + formatSeconds(recipe.ticks()));
        }
        return builder.build();
    }

    public static RecipeEntry fromGuideEntry(RecipeGuide.Entry entry) {
        Objects.requireNonNull(entry, "entry");
        Builder builder = builder(entry.id(), entry.result(), entry.count());
        for (RecipeGuide.Ingredient ingredient : entry.inputs()) {
            List<String> sorted = ingredient.choices().stream().sorted().toList();
            builder.input(sorted, ingredient.count());
        }
        builder.notes(entry.notes());
        if (entry.station() != null && !entry.station().isBlank()) {
            builder.searchTerm(entry.station());
        }
        return builder.build();
    }

    private static String formatSeconds(int ticks) {
        double seconds = ticks / 20.0;
        if (ticks % 20 == 0) {
            return (ticks / 20) + " 秒";
        }
        return seconds + " 秒";
    }

    public static final class Builder {
        private final String id;
        private ResultSlot result;
        private final List<InputSlot> inputs = new ArrayList<>();
        private boolean ordered;
        private final List<LiquidSlot> liquids = new ArrayList<>();
        private final List<String> carriers = new ArrayList<>();
        private final List<ByproductSlot> byproducts = new ArrayList<>();
        private final List<String> notes = new ArrayList<>();
        private final List<String> searchTerms = new ArrayList<>();

        private Builder(String id, ResultSlot result) {
            this.id = id;
            this.result = result;
        }

        public Builder result(ResultSlot result) {
            this.result = Objects.requireNonNull(result, "result");
            return this;
        }

        public Builder resultName(String displayName) {
            this.result = new ResultSlot(this.result.choices(), this.result.count(), displayName,
                    this.result.extraLore(), this.result.glint());
            return this;
        }

        public Builder resultLore(String... lines) {
            List<String> merged = new ArrayList<>(this.result.extraLore());
            for (String line : lines) {
                if (line != null) {
                    merged.add(line);
                }
            }
            this.result = new ResultSlot(this.result.choices(), this.result.count(), this.result.displayName(),
                    merged, this.result.glint());
            return this;
        }

        public Builder resultChoices(List<String> choices) {
            this.result = new ResultSlot(choices, this.result.count(), this.result.displayName(),
                    this.result.extraLore(), this.result.glint());
            return this;
        }

        public Builder resultChoices(List<String> choices, int amount) {
            this.result = new ResultSlot(choices, amount, this.result.displayName(),
                    this.result.extraLore(), this.result.glint());
            return this;
        }

        public Builder resultGlint(boolean glint) {
            this.result = new ResultSlot(this.result.choices(), this.result.count(), this.result.displayName(),
                    this.result.extraLore(), glint);
            return this;
        }

        public Builder input(String itemId) {
            this.inputs.add(InputSlot.of(itemId, 1));
            return this;
        }

        public Builder input(String itemId, int count) {
            this.inputs.add(InputSlot.of(itemId, count));
            return this;
        }

        public Builder input(Collection<String> choices, int count) {
            this.inputs.add(InputSlot.of(choices, count));
            return this;
        }

        public Builder input(InputSlot slot) {
            this.inputs.add(Objects.requireNonNull(slot, "slot"));
            return this;
        }

        public Builder tool(String itemId) {
            this.inputs.add(InputSlot.tool(itemId));
            return this;
        }

        public Builder tool(Collection<String> choices) {
            this.inputs.add(InputSlot.tool(choices));
            return this;
        }

        public Builder ordered(boolean ordered) {
            this.ordered = ordered;
            return this;
        }

        public Builder liquid(String iconId) {
            this.liquids.add(LiquidSlot.of(iconId));
            return this;
        }

        public Builder liquid(String iconId, String label, int amountMb) {
            this.liquids.add(LiquidSlot.of(iconId, label, amountMb));
            return this;
        }

        public Builder liquid(LiquidSlot liquid) {
            this.liquids.add(Objects.requireNonNull(liquid, "liquid"));
            return this;
        }

        public Builder carrier(String itemId) {
            if (itemId != null && !itemId.isBlank()) {
                this.carriers.add(itemId);
            }
            return this;
        }

        public Builder carriers(Collection<String> itemIds) {
            if (itemIds != null) {
                for (String itemId : itemIds) {
                    carrier(itemId);
                }
            }
            return this;
        }

        public Builder byproduct(String itemId, int count) {
            this.byproducts.add(ByproductSlot.of(itemId, count));
            return this;
        }

        public Builder byproduct(String itemId, int count, double chance) {
            this.byproducts.add(ByproductSlot.of(itemId, count, chance));
            return this;
        }

        public Builder byproduct(ByproductSlot byproduct) {
            this.byproducts.add(Objects.requireNonNull(byproduct, "byproduct"));
            return this;
        }

        public Builder note(String line) {
            if (line != null && !line.isBlank()) {
                this.notes.add(line);
            }
            return this;
        }

        public Builder notes(Collection<String> lines) {
            if (lines != null) {
                for (String line : lines) {
                    note(line);
                }
            }
            return this;
        }

        public Builder searchTerm(String term) {
            if (term != null && !term.isBlank()) {
                this.searchTerms.add(term);
            }
            return this;
        }

        public Builder searchTerms(Collection<String> terms) {
            if (terms != null) {
                for (String term : terms) {
                    searchTerm(term);
                }
            }
            return this;
        }

        public RecipeEntry build() {
            return new RecipeEntry(
                    this.id,
                    this.result,
                    this.inputs,
                    this.ordered,
                    this.liquids,
                    this.carriers,
                    this.byproducts,
                    this.notes,
                    this.searchTerms
            );
        }
    }
}
