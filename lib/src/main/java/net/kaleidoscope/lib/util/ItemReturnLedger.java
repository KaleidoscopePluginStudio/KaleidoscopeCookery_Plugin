package net.kaleidoscope.lib.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Durable ledger of serialized item bytes awaiting confirmed delivery to players.
 */
public final class ItemReturnLedger {
    public record Entry(UUID ticket, UUID player, byte[] item) {
        public Entry {
            item = item.clone();
            if (item.length == 0 || item.length > 2_097_152) {
                throw new IllegalArgumentException("Invalid saved item size");
            }
        }

        @Override
        public byte[] item() {
            return this.item.clone();
        }
    }

    private final Path file;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private final Set<UUID> owners = new HashSet<>();

    public ItemReturnLedger(Path file) throws IOException {
        this.file = file;
        if (!Files.exists(file)) {
            return;
        }
        if (Files.size(file) > 67_108_864) {
            throw new IOException("Item returns file is too large; retained unchanged");
        }
        List<String> lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
        try {
            if (lines.isEmpty() || !"v1".equals(lines.getFirst())) {
                throw new IllegalArgumentException("Unknown item return version");
            }
            for (String line : lines.subList(1, lines.size())) {
                String[] fields = line.split("\\|", -1);
                if (fields.length != 3 || fields[2].length() > 2_796_204) {
                    throw new IllegalArgumentException("Invalid item return record");
                }
                Entry entry = new Entry(
                        UUID.fromString(fields[0]),
                        UUID.fromString(fields[1]),
                        Base64.getDecoder().decode(fields[2]));
                if (!entry.ticket().toString().equals(fields[0])
                        || !entry.player().toString().equals(fields[1])
                        || this.entries.putIfAbsent(entry.ticket(), entry) != null) {
                    throw new IllegalArgumentException("Duplicate or noncanonical item return");
                }
                this.owners.add(entry.player());
            }
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid item return file; original retained", invalid);
        }
    }

    public synchronized Entry first(UUID player) {
        if (!this.owners.contains(player)) {
            return null;
        }
        for (Entry entry : this.entries.values()) {
            if (entry.player().equals(player)) {
                return entry;
            }
        }
        return null;
    }

    public synchronized List<Entry> entries(UUID player) {
        if (!this.owners.contains(player)) {
            return List.of();
        }
        return this.entries.values().stream()
                .filter(entry -> entry.player().equals(player))
                .toList();
    }

    public synchronized boolean contains(Entry entry) {
        return this.entries.get(entry.ticket()) == entry;
    }

    public synchronized void remember(UUID ticket, UUID player, byte[] item) throws IOException {
        Entry entry = new Entry(ticket, player, item);
        Entry old = this.entries.putIfAbsent(ticket, entry);
        if (old != null) {
            if (!old.player().equals(player) || !Arrays.equals(old.item, item)) {
                throw new IllegalArgumentException("Return ticket changed contents");
            }
            return;
        }
        this.owners.add(player);
        save();
    }

    public synchronized boolean acknowledge(Entry entry) throws IOException {
        return acknowledgeAll(List.of(entry));
    }

    public synchronized boolean acknowledgeAll(List<Entry> delivered) throws IOException {
        for (Entry entry : delivered) {
            if (!contains(entry)) {
                return false;
            }
        }
        for (Entry entry : delivered) {
            this.entries.remove(entry.ticket());
        }
        try {
            save();
            Set<UUID> retained = new HashSet<>();
            for (Entry entry : this.entries.values()) {
                retained.add(entry.player());
            }
            this.owners.retainAll(retained);
            return true;
        } catch (IOException error) {
            for (Entry entry : delivered) {
                this.entries.put(entry.ticket(), entry);
            }
            throw error;
        }
    }

    private void save() throws IOException {
        Files.createDirectories(this.file.toAbsolutePath().getParent());
        StringBuilder text = new StringBuilder("v1\n");
        for (Entry entry : this.entries.values()) {
            text.append(entry.ticket())
                    .append('|')
                    .append(entry.player())
                    .append('|')
                    .append(Base64.getEncoder().encodeToString(entry.item))
                    .append('\n');
        }
        Path temporary = this.file.resolveSibling(this.file.getFileName() + ".tmp");
        Files.writeString(temporary, text, StandardCharsets.US_ASCII);
        try {
            Files.move(temporary, this.file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, this.file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
