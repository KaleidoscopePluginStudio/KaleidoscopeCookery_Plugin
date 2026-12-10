package net.kaleidoscope.lib.util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Append-only tombstone ledger for transient output entities whose rollback failed.
 */
final class EntityRollbackLedger {
    private final Path file;
    private final Set<UUID> ids = ConcurrentHashMap.newKeySet();
    private IOException failed;

    EntityRollbackLedger(Path file) throws IOException {
        this.file = file;
        if (Files.exists(file)) {
            try (Stream<String> lines = Files.lines(file, StandardCharsets.US_ASCII)) {
                for (Iterator<String> iterator = lines.iterator(); iterator.hasNext(); ) {
                    String line = iterator.next();
                    if (line.isEmpty()) {
                        continue;
                    }
                    try {
                        UUID id = UUID.fromString(line);
                        if (!id.toString().equals(line)) {
                            throw new IllegalArgumentException();
                        }
                        this.ids.add(id);
                    } catch (IllegalArgumentException invalid) {
                        throw new IOException("Invalid rollback UUID in " + file + "; original log retained", invalid);
                    }
                }
            }
        }
    }

    boolean contains(UUID id) {
        return this.ids.contains(id);
    }

    boolean isEmpty() {
        return this.ids.isEmpty();
    }

    synchronized void remember(UUID id) throws IOException {
        if (this.failed != null) {
            this.ids.add(id);
            throw new IOException("Rollback log has a failed append; refusing further appends", this.failed);
        }
        if (this.ids.contains(id)) {
            return;
        }
        this.ids.add(id);
        try {
            Files.createDirectories(this.file.toAbsolutePath().getParent());
            try (FileChannel channel = FileChannel.open(
                    this.file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                ByteBuffer bytes = ByteBuffer.wrap((id + "\n").getBytes(StandardCharsets.US_ASCII));
                while (bytes.hasRemaining()) {
                    channel.write(bytes);
                }
                channel.force(true);
            }
        } catch (IOException error) {
            this.failed = error;
            throw error;
        }
    }
}
