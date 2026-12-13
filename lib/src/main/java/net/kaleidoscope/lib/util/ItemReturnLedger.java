package net.kaleidoscope.lib.util;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Durable ledger of serialized item bytes awaiting confirmed delivery to players.
 * One live writer owns each manifest and its adjacent payload directory.
 */
public final class ItemReturnLedger implements AutoCloseable {
    private static final int MAX_ITEM_BYTES = 2_097_152;
    private static final int MAX_BASE64_CHARS = (MAX_ITEM_BYTES + 2) / 3 * 4;
    private static final int VALUE_OFFSET = 74; // Two canonical UUIDs and their separators.
    private static final int SHA256_CHARS = 64;
    private static final long ASYNC_FLUSH_DELAY_MS = 150L;
    private static final System.Logger LOGGER = System.getLogger(ItemReturnLedger.class.getName());
    private static final ScheduledExecutorService ASYNC_IO = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Kaleidoscope-ItemReturnLedger-IO");
        thread.setDaemon(true);
        return thread;
    });

    public record Entry(UUID ticket, UUID player, byte[] item) {
        public Entry {
            Objects.requireNonNull(ticket);
            Objects.requireNonNull(player);
            if (item.length == 0 || item.length > MAX_ITEM_BYTES) {
                throw new IllegalArgumentException("Invalid saved item size");
            }
            item = item.clone();
        }

        @Override
        public byte[] item() {
            return this.item.clone();
        }
    }

    // v1 is read in place. On the next mutation, immutable item payloads are written first;
    // replacing the small v2 manifest is the only commit point, even for a multi-ticket claim.
    private final Path file;
    private final Path payloads;
    private final Object ioLock = new Object();
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    // Only the membership check is lock-free. Queue contents are guarded by the ledger monitor.
    private final Map<UUID, LinkedHashMap<UUID, Entry>> byPlayer = new ConcurrentHashMap<>();
    // Cache complete lines for committed payloads only, not for a partially written migration.
    private final Map<UUID, String> manifestLines = new HashMap<>();
    private final Set<UUID> pendingPayloadDeletes = new HashSet<>();
    private final AtomicBoolean flushScheduled = new AtomicBoolean();
    private boolean dirty;
    private boolean persistedFileExists;
    private long mutationVersion;
    private long persistedVersion;

    public ItemReturnLedger(Path file) throws IOException {
        this.file = file.toAbsolutePath();
        this.payloads = this.file.resolveSibling(this.file.getFileName() + ".items");
        if (Files.isSymbolicLink(payloads)) throw new IOException("Invalid return payload directory");
        if (Files.notExists(this.file)) return;
        this.persistedFileExists = true;
        boolean legacy;
        try (BufferedReader in = Files.newBufferedReader(this.file, StandardCharsets.US_ASCII)) {
            String version = readLine(in, 2);
            legacy = "v1".equals(version);
            if (!legacy && !"v2".equals(version)) throw new IOException("Unknown item return version");
            String line;
            while ((line = readLine(in, VALUE_OFFSET + (legacy ? MAX_BASE64_CHARS : SHA256_CHARS))) != null) {
                if (line.length() <= VALUE_OFFSET || line.charAt(36) != '|' || line.charAt(73) != '|') {
                    throw new IllegalArgumentException("Invalid item return record");
                }
                UUID ticket = UUID.fromString(line.substring(0, 36));
                UUID player = UUID.fromString(line.substring(37, 73));
                if (!line.startsWith(ticket + "|" + player + "|") || entries.containsKey(ticket)) {
                    throw new IllegalArgumentException("Duplicate or noncanonical item return");
                }
                String value = line.substring(VALUE_OFFSET);
                byte[] bytes;
                if (legacy) {
                    bytes = Base64.getDecoder().decode(value);
                } else {
                    Path path = payload(ticket);
                    BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class,
                            LinkOption.NOFOLLOW_LINKS);
                    if (value.length() != SHA256_CHARS || !attrs.isRegularFile()
                            || attrs.size() == 0 || attrs.size() > MAX_ITEM_BYTES) {
                        throw new IOException("Invalid return payload: " + ticket);
                    }
                    bytes = Files.readAllBytes(path);
                    if (!digest(bytes).equals(value)) throw new IOException("Damaged return payload: " + ticket);
                    manifestLines.put(ticket, line);
                }
                add(new Entry(ticket, player, bytes));
            }
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid item return file; original retained", invalid);
        }
        if (!legacy) cleanOrphans();
    }

    // Bound a single malformed record without limiting the total number of valid returns.
    private static String readLine(BufferedReader in, int limit) throws IOException {
        StringBuilder line = new StringBuilder(Math.min(limit, VALUE_OFFSET + SHA256_CHARS));
        for (;;) {
            int ch = in.read();
            if (ch == -1) {
                // A torn header alone must not authorize cleanup of every payload. A committed empty
                // manifest ends in a newline; legacy files and complete final records may omit it.
                if ("v2".contentEquals(line)) throw new IOException("Truncated item return header");
                return line.isEmpty() ? null : line.toString();
            }
            if (ch == '\n') return line.toString();
            if (ch == '\r') {
                if (in.read() != '\n') throw new IOException("Invalid item return line ending");
                return line.toString();
            }
            if (line.length() >= limit) throw new IOException("Oversized item return record");
            line.append((char) ch);
        }
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private Path payload(UUID ticket) {
        return payloads.resolve(ticket + ".bin");
    }

    // Only a fully validated v2 manifest is authoritative. Never infer pending tickets from files.
    private void cleanOrphans() {
        if (!Files.isDirectory(payloads, LinkOption.NOFOLLOW_LINKS)) return;
        try (var files = Files.newDirectoryStream(payloads, "*.bin")) {
            for (Path path : files) {
                String name = path.getFileName().toString();
                if (name.length() != 40) continue;
                UUID ticket;
                try {
                    ticket = UUID.fromString(name.substring(0, 36));
                } catch (IllegalArgumentException unrelated) {
                    continue;
                }
                if (!entries.containsKey(ticket) && name.equals(ticket + ".bin")
                        && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    deleteQuietly(path);
                }
            }
        } catch (IOException | DirectoryIteratorException | SecurityException failure) {
            LOGGER.log(System.Logger.Level.WARNING, "Cannot check for unused return payloads", failure);
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException | RuntimeException failure) {
            // Cleanup must neither mask a failed save nor turn a committed claim into a rollback.
            LOGGER.log(System.Logger.Level.WARNING, "Cannot remove unused return file " + path.getFileName(), failure);
        }
    }

    private void add(Entry entry) {
        entries.put(entry.ticket(), entry);
        byPlayer.computeIfAbsent(entry.player(), ignored -> new LinkedHashMap<>()).put(entry.ticket(), entry);
    }

    /** Scheduling hint only; prepareDelivery takes the actual snapshot under the ledger lock. */
    public boolean hasPending(UUID player) {
        return player != null && byPlayer.containsKey(player);
    }

    public synchronized Entry first(UUID player) {
        var queue = player == null ? null : byPlayer.get(player);
        return queue == null ? null : queue.firstEntry().getValue();
    }

    public synchronized List<Entry> entries(UUID player) {
        var queue = player == null ? null : byPlayer.get(player);
        return queue == null ? List.of() : List.copyOf(queue.values());
    }

    /** In-memory snapshot without triggering synchronous disk I/O (for async-persisted callers). */
    public synchronized List<Entry> entriesSnapshot(UUID player) {
        return entries(player);
    }

    /** Retry a failed remember before preparing any inventory changes, not after delivery. */
    public synchronized List<Entry> prepareDelivery(UUID player) throws IOException {
        if (dirty && hasPending(player)) save(Set.of());
        return entries(player);
    }

    public synchronized boolean contains(Entry entry) {
        return entries.get(entry.ticket()) == entry;
    }

    synchronized boolean containsAll(List<Entry> batch) {
        for (Entry entry : batch) {
            if (entries.get(entry.ticket()) != entry) return false;
        }
        return true;
    }

    public synchronized void remember(UUID ticket, UUID player, byte[] item) throws IOException {
        Entry old = entries.get(ticket);
        if (old == null) {
            add(new Entry(ticket, player, item));
            dirty = true;
            mutationVersion++;
        } else if (!old.player().equals(player) || !Arrays.equals(old.item, item)) {
            throw new IllegalArgumentException("Return ticket changed contents");
        }
        if (dirty) save(Set.of()); // A repeated ticket retries a failed write.
    }

    /**
     * Records a ticket in memory immediately with zero region-thread disk I/O and schedules
     * coalesced background persistence on a dedicated single-thread executor.
     */
    public void rememberAsync(UUID ticket, UUID player, byte[] item) {
        boolean schedule = false;
        synchronized (this) {
            Entry old = entries.get(ticket);
            if (old == null) {
                add(new Entry(ticket, player, item));
                dirty = true;
                mutationVersion++;
                schedule = true;
            } else if (!old.player().equals(player) || !Arrays.equals(old.item, item)) {
                throw new IllegalArgumentException("Return ticket changed contents");
            } else if (dirty) {
                schedule = true;
            }
        }
        if (schedule) {
            scheduleAsyncFlush();
        }
    }

    public synchronized boolean acknowledge(Entry entry) throws IOException {
        return acknowledgeAll(List.of(entry));
    }

    public synchronized boolean acknowledgeAll(List<Entry> delivered) throws IOException {
        if (delivered.isEmpty()) return true;
        Set<UUID> claimed = new HashSet<>();
        for (Entry entry : delivered) {
            if (entries.get(entry.ticket()) != entry || !claimed.add(entry.ticket())) return false;
        }
        save(claimed); // If this fails, the original in-memory order and file are still intact.
        // Never consult the caller's potentially mutable list after the commit point.
        for (UUID ticket : claimed) {
            Entry entry = entries.remove(ticket);
            var queue = byPlayer.get(entry.player());
            queue.remove(ticket);
            if (queue.isEmpty()) byPlayer.remove(entry.player());
            if (manifestLines.remove(ticket) != null) deleteQuietly(payload(ticket));
        }
        mutationVersion++;
        persistedVersion = mutationVersion;
        return true;
    }

    /**
     * Acknowledges delivery immediately in memory with zero region-thread disk I/O and schedules
     * coalesced background persistence if any disk state needs updating.
     */
    public boolean acknowledgeAllAsync(List<Entry> delivered) {
        if (delivered.isEmpty()) return true;
        boolean schedule = false;
        synchronized (this) {
            Set<UUID> claimed = new HashSet<>();
            for (Entry entry : delivered) {
                if (entries.get(entry.ticket()) != entry || !claimed.add(entry.ticket())) return false;
            }
            boolean touchedPersisted = false;
            for (UUID ticket : claimed) {
                Entry entry = entries.remove(ticket);
                var queue = byPlayer.get(entry.player());
                queue.remove(ticket);
                if (queue.isEmpty()) byPlayer.remove(entry.player());
                if (manifestLines.remove(ticket) != null) {
                    pendingPayloadDeletes.add(ticket);
                    touchedPersisted = true;
                }
            }
            if (touchedPersisted || !entries.isEmpty() || persistedFileExists) {
                dirty = true;
                mutationVersion++;
                schedule = true;
            } else {
                dirty = false;
                mutationVersion++;
                persistedVersion = mutationVersion;
            }
        }
        if (schedule) {
            scheduleAsyncFlush();
        }
        return true;
    }

    private void scheduleAsyncFlush() {
        if (this.flushScheduled.compareAndSet(false, true)) {
            ASYNC_IO.schedule(this::runAsyncFlush, ASYNC_FLUSH_DELAY_MS, TimeUnit.MILLISECONDS);
        }
    }

    private void runAsyncFlush() {
        this.flushScheduled.set(false);
        try {
            flushToDisk();
        } catch (IOException | RuntimeException failure) {
            LOGGER.log(System.Logger.Level.WARNING, "Async item return ledger flush failed for " + file, failure);
        }
    }

    /** Synchronously flushes any pending in-memory ledger mutations to disk (for shutdown/disable). */
    public void flushSync() throws IOException {
        for (;;) {
            flushToDisk();
            synchronized (this) {
                if (!this.dirty && this.pendingPayloadDeletes.isEmpty()) {
                    return;
                }
            }
        }
    }

    @Override
    public void close() throws IOException {
        flushSync();
    }

    private void flushToDisk() throws IOException {
        synchronized (this.ioLock) {
            List<Entry> snapshot;
            Map<UUID, String> existingLines;
            Set<UUID> toDelete;
            long version;
            synchronized (this) {
                if (!this.dirty && this.pendingPayloadDeletes.isEmpty()) {
                    return;
                }
                if (this.entries.isEmpty() && this.manifestLines.isEmpty() && !this.persistedFileExists) {
                    this.dirty = false;
                    this.persistedVersion = this.mutationVersion;
                    toDelete = this.pendingPayloadDeletes.isEmpty() ? Set.of() : new HashSet<>(this.pendingPayloadDeletes);
                    this.pendingPayloadDeletes.clear();
                    snapshot = null;
                    existingLines = null;
                    version = this.mutationVersion;
                } else {
                    snapshot = new ArrayList<>(this.entries.values());
                    existingLines = new HashMap<>(this.manifestLines);
                    toDelete = Set.of();
                    version = this.mutationVersion;
                }
            }
            if (snapshot == null) {
                for (UUID ticket : toDelete) {
                    deleteQuietly(payload(ticket));
                }
                return;
            }
            Files.createDirectories(file.getParent());
            Map<UUID, String> staged = new HashMap<>();
            Path temporary = Files.createTempFile(file.getParent(), ".returns-", ".tmp");
            try {
                try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.US_ASCII)) {
                    writer.write("v2\n");
                    for (Entry entry : snapshot) {
                        String line = existingLines.get(entry.ticket());
                        if (line == null) {
                            line = entry.ticket() + "|" + entry.player() + "|" + digest(entry.item);
                            AtomicFiles.writeAtomic(payload(entry.ticket()), entry.item);
                            staged.put(entry.ticket(), line);
                        }
                        writer.write(line);
                        writer.write('\n');
                    }
                }
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException failure) {
                deleteQuietly(temporary);
                for (UUID ticket : staged.keySet()) deleteQuietly(payload(ticket));
                throw failure;
            }
            Set<UUID> obsolete = new HashSet<>();
            boolean needsAnotherFlush;
            synchronized (this) {
                this.persistedFileExists = true;
                for (Map.Entry<UUID, String> stagedEntry : staged.entrySet()) {
                    if (this.entries.containsKey(stagedEntry.getKey())) {
                        this.manifestLines.put(stagedEntry.getKey(), stagedEntry.getValue());
                    } else {
                        obsolete.add(stagedEntry.getKey());
                    }
                }
                obsolete.addAll(this.pendingPayloadDeletes);
                this.pendingPayloadDeletes.clear();
                if (this.mutationVersion == version) {
                    this.dirty = false;
                    this.persistedVersion = version;
                    needsAnotherFlush = false;
                } else {
                    needsAnotherFlush = true;
                }
            }
            for (UUID ticket : obsolete) {
                deleteQuietly(payload(ticket));
            }
            if (needsAnotherFlush) {
                scheduleAsyncFlush();
            }
        }
    }

    private void save(Set<UUID> claimed) throws IOException {
        synchronized (this.ioLock) {
            Files.createDirectories(file.getParent());
            Map<UUID, String> staged = new HashMap<>();
            Path temporary = Files.createTempFile(file.getParent(), ".returns-", ".tmp");
            try {
                try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.US_ASCII)) {
                    writer.write("v2\n");
                    for (Entry entry : entries.values()) {
                        if (claimed.contains(entry.ticket())) continue;
                        String line = manifestLines.get(entry.ticket());
                        if (line == null) {
                            line = entry.ticket() + "|" + entry.player() + "|" + digest(entry.item);
                            AtomicFiles.writeAtomic(payload(entry.ticket()), entry.item);
                            staged.put(entry.ticket(), line);
                        }
                        writer.write(line);
                        writer.write('\n');
                    }
                }
                // Unlike an unreferenced payload, the live manifest must never use a non-atomic fallback.
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException failure) {
                deleteQuietly(temporary);
                for (UUID ticket : staged.keySet()) deleteQuietly(payload(ticket));
                throw failure;
            }
            manifestLines.putAll(staged);
            persistedFileExists = true;
            dirty = false;
            persistedVersion = mutationVersion;
        }
    }
}
