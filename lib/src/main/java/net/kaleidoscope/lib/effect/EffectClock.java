package net.kaleidoscope.lib.effect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Tracks remaining game ticks for custom effects, including weaker layers hidden under stronger doses.
 */
public final class EffectClock {
    public static final int MAX_TICKS = Integer.MAX_VALUE;
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private final Map<String, List<Layer>> layers = new TreeMap<>();
    private int layerCount;
    private Map<String, Integer> activeSnapshot;
    private List<Map.Entry<String, List<Layer>>> tickingEntries;

    private static final class Layer {
        final int amplifier;
        int ticks;

        Layer(int amplifier, int ticks) {
            this.amplifier = amplifier;
            this.ticks = ticks;
        }
    }

    public static void validate(String id, int ticks, int amplifier) {
        if (id == null || !ID_PATTERN.matcher(id).matches() || ticks < 1 || amplifier < 0 || amplifier > 255) {
            throw new IllegalArgumentException("Invalid custom effect: " + id);
        }
    }

    public static final class LayerLimitException extends IllegalArgumentException {
        private LayerLimitException() { super("Too many effect layers"); }
    }

    public void add(String id, int ticks, int amplifier) {
        validate(id, ticks, amplifier);
        List<Layer> entries = this.layers.get(id);
        if (entries != null) {
            for (Layer entry : entries) {
                if (entry.amplifier == amplifier) {
                    entry.ticks = Math.max(entry.ticks, ticks);
                    return;
                }
            }
        }
        if (this.layerCount >= 128) {
            throw new LayerLimitException();
        }
        if (entries == null) {
            entries = new ArrayList<>();
            this.layers.put(id, entries);
            this.tickingEntries = null;
        }
        int index = 0;
        while (index < entries.size() && entries.get(index).amplifier > amplifier) {
            index++;
        }
        entries.add(index, new Layer(amplifier, ticks));
        this.layerCount++;
        if (index == 0) {
            this.activeSnapshot = null;
        }
    }

    public Set<String> tick() {
        return advance(1);
    }

    public Set<String> advance(int ticks) {
        if (ticks < 0) {
            throw new IllegalArgumentException("Negative effect tick offset");
        }
        if (ticks == 0) {
            return Set.of();
        }
        Set<String> expired = null;
        if (this.tickingEntries == null) {
            List<Map.Entry<String, List<Layer>>> copy = new ArrayList<>(this.layers.size());
            this.layers.forEach((id, entries) -> copy.add(Map.entry(id, entries)));
            this.tickingEntries = copy;
        }
        List<Map.Entry<String, List<Layer>>> current = this.tickingEntries;
        for (int group = 0; group < current.size(); group++) {
            Map.Entry<String, List<Layer>> entry = current.get(group);
            List<Layer> entries = entry.getValue();
            int previous = entries.getFirst().amplifier;
            for (int index = entries.size() - 1; index >= 0; index--) {
                Layer layer = entries.get(index);
                if (layer.ticks <= ticks) {
                    entries.remove(index);
                    this.layerCount--;
                } else {
                    layer.ticks -= ticks;
                }
            }
            if (entries.isEmpty()) {
                if (expired == null) {
                    expired = new HashSet<>();
                }
                expired.add(entry.getKey());
                this.layers.remove(entry.getKey());
                this.activeSnapshot = null;
                this.tickingEntries = null;
            } else if (entries.getFirst().amplifier != previous) {
                this.activeSnapshot = null;
            }
        }
        return expired == null ? Set.of() : expired;
    }

    public Map<String, Integer> active() {
        if (this.activeSnapshot != null) {
            return this.activeSnapshot;
        }
        Map<String, Integer> result = new HashMap<>();
        this.layers.forEach((id, entries) -> result.put(id, entries.getFirst().amplifier));
        this.activeSnapshot = Map.copyOf(result);
        return this.activeSnapshot;
    }

    public int remaining(String id) {
        List<Layer> entries = this.layers.get(id);
        return entries == null ? 0 : entries.getFirst().ticks;
    }

    public Map<String, Integer> durations() {
        Map<String, Integer> result = new HashMap<>();
        this.layers.forEach((id, entries) -> result.put(id, entries.getFirst().ticks));
        return Map.copyOf(result);
    }

    public boolean boostNew(Map<String, Integer> before) {
        return boostNew(before, Set.of());
    }

    public boolean boostNew(Map<String, Integer> before, Set<String> excludedIds) {
        boolean changed = false;
        for (Map.Entry<String, List<Layer>> entry : this.layers.entrySet()) {
            String id = entry.getKey();
            if (excludedIds != null && excludedIds.contains(id)) {
                continue;
            }
            List<Layer> entries = entry.getValue();
            Layer active = entries.getFirst();
            int old = before.getOrDefault(id, 0);
            int boosted = HotFoodRules.duration(old, active.ticks);
            if (boosted == active.ticks) {
                continue;
            }
            active.ticks = boosted;
            changed = true;
        }
        return changed;
    }

    boolean limitDuration(String id, int maximum) {
        List<Layer> entries = this.layers.get(id);
        if (entries == null) return false;
        boolean changed = false;
        for (Layer layer : entries) {
            if (layer.ticks > maximum) {
                layer.ticks = maximum;
                changed = true;
            }
        }
        return changed;
    }

    public void remove(String id) {
        List<Layer> removed = this.layers.remove(id);
        if (removed != null) {
            this.layerCount -= removed.size();
            this.activeSnapshot = null;
            this.tickingEntries = null;
        }
    }

    public void clear() {
        this.layers.clear();
        this.layerCount = 0;
        this.activeSnapshot = null;
        this.tickingEntries = null;
    }

    public void spend(String id, int ticks) {
        if (ticks < 0) {
            throw new IllegalArgumentException("Negative effect spend");
        }
        List<Layer> entries = this.layers.get(id);
        if (entries == null) {
            return;
        }
        Layer active = entries.getFirst();
        if (active.ticks > ticks) {
            active.ticks -= ticks;
        } else {
            entries.removeFirst();
            this.layerCount--;
            this.activeSnapshot = null;
            if (entries.isEmpty()) {
                this.layers.remove(id);
                this.tickingEntries = null;
            }
        }
    }

    public boolean isEmpty() {
        return this.layers.isEmpty();
    }

    public void merge(EffectClock other) {
        other.layers.forEach((id, entries) -> entries.forEach(layer -> add(id, layer.ticks, layer.amplifier)));
    }

    public String encode() {
        StringBuilder result = new StringBuilder();
        this.layers.forEach((id, entries) -> entries.forEach(layer -> {
            if (!result.isEmpty()) {
                result.append(';');
            }
            result.append(id).append(',').append(layer.amplifier).append(',').append(layer.ticks);
        }));
        return result.toString();
    }

    public static EffectClock decode(String text) {
        EffectClock clock = new EffectClock();
        if (text == null) {
            return clock;
        }
        String payload = text.startsWith("v2|") ? text.substring(3) : text;
        if (payload.isEmpty()) {
            return clock;
        }
        String[] rows = payload.split(";", -1);
        if (rows.length > 128) {
            throw new IllegalArgumentException("Too many saved effects");
        }
        for (String row : rows) {
            String[] values = row.split(",", -1);
            if (values.length != 3) {
                throw new IllegalArgumentException("Invalid saved effect");
            }
            clock.add(values[0], Integer.parseInt(values[2]), Integer.parseInt(values[1]));
        }
        return clock;
    }

    public static EffectClock decode(String text, int elapsed) {
        EffectClock clock = decode(text);
        clock.advance(elapsed);
        return clock;
    }
}
