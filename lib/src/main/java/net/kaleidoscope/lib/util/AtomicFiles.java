package net.kaleidoscope.lib.util;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Atomic file replacement helpers with cross-filesystem fallback.
 */
public final class AtomicFiles {
    private AtomicFiles() { }

    public static void moveReplace(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static void writeAtomic(Path target, byte[] bytes) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temporary = parent != null
                ? Files.createTempFile(parent, ".kaleidoscope-", ".tmp")
                : Files.createTempFile(".kaleidoscope-", ".tmp");
        try {
            Files.write(temporary, bytes);
            moveReplace(temporary, target);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
