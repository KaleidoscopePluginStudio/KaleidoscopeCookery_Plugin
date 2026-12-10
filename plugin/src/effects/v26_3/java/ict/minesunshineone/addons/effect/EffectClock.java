package ict.minesunshineone.addons.effect;

import java.util.*;

/** Remaining game ticks, including weaker effects hidden under a stronger dose. */
public final class EffectClock {
    // Match native signed-int effect duration storage.
    public static final int MAX_TICKS = Integer.MAX_VALUE;
    private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private final Map<String, List<Layer>> layers = new TreeMap<>();
    private int layerCount;
    private Map<String,Integer> activeSnapshot;
    private List<Map.Entry<String,List<Layer>>> tickingEntries;

    private static final class Layer {
        final int amplifier;
        int ticks;
        Layer(int amplifier, int ticks) { this.amplifier = amplifier; this.ticks = ticks; }
    }

    public void add(String id, int ticks, int amplifier) {
        if (id == null || !ID.matcher(id).matches() || ticks < 1 || amplifier < 0 || amplifier > 255) {
            throw new IllegalArgumentException("Invalid custom effect: " + id);
        }
        List<Layer> entries = layers.get(id);
        if (entries != null) for (Layer entry : entries) {
            if (entry.amplifier == amplifier) { entry.ticks = Math.max(entry.ticks, ticks); return; }
        }
        if (layerCount >= 128) throw new IllegalArgumentException("Too many effect layers");
        if (entries == null) { entries = new ArrayList<>(); layers.put(id, entries); tickingEntries = null; }
        int index = 0;
        while (index < entries.size() && entries.get(index).amplifier > amplifier) index++;
        entries.add(index, new Layer(amplifier, ticks)); layerCount++;
        if (index == 0) activeSnapshot = null;
    }

    public Set<String> tick() {
        return advance(1);
    }

    /** Restore a saved tick offset in one bounded pass, without replaying gameplay callbacks. */
    public Set<String> advance(int ticks) {
        if (ticks < 0) throw new IllegalArgumentException("Negative effect tick offset");
        if (ticks == 0) return Set.of();
        Set<String> expired = null;
        if (tickingEntries == null) {
            tickingEntries = new ArrayList<>(layers.size());
            // Copy key/list pairs: TreeMap may repurpose its own entry nodes during removal.
            layers.forEach((id, entries) -> tickingEntries.add(Map.entry(id, entries)));
        }
        var current = tickingEntries;
        for (int group = 0; group < current.size(); group++) {
            Map.Entry<String, List<Layer>> entry = current.get(group);
            List<Layer> entries = entry.getValue(); int previous = entries.getFirst().amplifier;
            for (int index = entries.size()-1; index >= 0; index--) {
                Layer layer = entries.get(index);
                if (layer.ticks <= ticks) { entries.remove(index); layerCount--; }
                else layer.ticks -= ticks;
            }
            if (entries.isEmpty()) {
                if (expired == null) expired = new HashSet<>();
                expired.add(entry.getKey()); layers.remove(entry.getKey()); activeSnapshot = null; tickingEntries = null;
            } else if (entries.getFirst().amplifier != previous) activeSnapshot = null;
        }
        return expired == null ? Set.of() : expired;
    }

    public Map<String, Integer> active() {
        if (activeSnapshot != null) return activeSnapshot;
        Map<String, Integer> result = new HashMap<>();
        layers.forEach((id, entries) -> result.put(id, entries.getFirst().amplifier));
        return activeSnapshot = Map.copyOf(result);
    }
    public int remaining(String id) { var entries = layers.get(id); return entries == null ? 0 : entries.getFirst().ticks; }
    public Map<String, Integer> durations() {
        Map<String, Integer> result = new HashMap<>();
        layers.forEach((id, entries) -> result.put(id, entries.getFirst().ticks));
        return Map.copyOf(result);
    }
    public void boostNew(Map<String, Integer> before) {
        layers.forEach((id, entries) -> {
            Layer active = entries.getFirst();
            int old = before.getOrDefault(id, 0);
            if (active.ticks <= old) return;
            active.ticks = (int) Math.clamp(old + (active.ticks - (long) old) * 2, 1, Integer.MAX_VALUE);
            layerCount -= entries.size()-1; entries.clear(); entries.add(active);
        });
    }

    public void remove(String id) { var removed = layers.remove(id); if (removed != null) { layerCount -= removed.size(); activeSnapshot = null; tickingEntries = null; } }
    public void spend(String id, int ticks) {
        if (ticks < 0) throw new IllegalArgumentException("Negative effect spend");
        List<Layer> entries = layers.get(id);
        if (entries == null) return;
        Layer active = entries.getFirst();
        if (active.ticks > ticks) active.ticks -= ticks;
        else {
            entries.removeFirst(); layerCount--; activeSnapshot = null;
            if (entries.isEmpty()) { layers.remove(id); tickingEntries = null; }
        }
    }
    public boolean isEmpty() { return layers.isEmpty(); }
    public void merge(EffectClock other) {
        other.layers.forEach((id, entries) -> entries.forEach(layer -> add(id, layer.ticks, layer.amplifier)));
    }

    public String encode() {
        StringBuilder result = new StringBuilder();
        layers.forEach((id, entries) -> entries.forEach(layer -> {
            if (!result.isEmpty()) result.append(';');
            result.append(id).append(',').append(layer.amplifier).append(',').append(layer.ticks);
        }));
        return result.toString();
    }

    public static EffectClock decode(String text) {
        EffectClock clock = new EffectClock();
        if (text.startsWith("v2|")) text = text.substring(3);
        if (text.isEmpty()) return clock;
        String[] rows = text.split(";", -1);
        if (rows.length > 128) throw new IllegalArgumentException("Too many saved effects");
        for (String row : rows) {
            String[] values = row.split(",", -1);
            if (values.length != 3) throw new IllegalArgumentException("Invalid saved effect");
            clock.add(values[0], Integer.parseInt(values[2]), Integer.parseInt(values[1]));
        }
        return clock;
    }
    public static EffectClock decode(String text, int elapsed) {
        EffectClock clock = decode(text); clock.advance(elapsed); return clock;
    }
}
