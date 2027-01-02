package net.kaleidoscope.lib.util;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Properties;
import net.kaleidoscope.lib.plugin.ContentInstaller;

/**
 * Atomic file replacement and backup-verified migration helpers with cross-filesystem fallback.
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
        writeIfUnchanged(target, bytes, null);
    }

    private static boolean writeIfUnchanged(Path target, byte[] bytes, byte[] expected) throws IOException {
        Path parent = target.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".kaleidoscope-", ".tmp");
        try {
            Files.write(temporary, bytes);
            if (expected != null && (!Files.isRegularFile(target) || !Arrays.equals(Files.readAllBytes(target), expected))) {
                return false;
            }
            moveReplace(temporary, target);
            return true;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Atomically migrates a pack file in place after creating a SHA-256 16-hex sibling backup
     * and verifying the on-disk bytes still match {@code before}, then updates the managed
     * migration hash index via {@link ContentInstaller#recordMigration}.
     *
     * @return the backup path if migrated, or {@code null} if the file changed concurrently.
     */
    public static Path migrateFile(Path packRoot, Path file, byte[] before, byte[] after, String backupTag) throws IOException {
        return migrateFile(packRoot, file, before, after, backupTag, null);
    }

    // Serialize pack migrations in this JVM: even different files can update the same managed index.
    // External editors do not honor this monitor. Recheck the source just before the final move.
    public static synchronized Path migrateFile(Path packRoot, Path file, byte[] before, byte[] after,
                                   String backupTag, Properties stockHashes) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(backupTag, "backupTag");
        if (packRoot != null && !file.toAbsolutePath().normalize().startsWith(packRoot.toAbsolutePath().normalize())) {
            throw new IOException("Cannot migrate a file outside its pack: " + file);
        }
        if (!Files.isRegularFile(file) || !Arrays.equals(Files.readAllBytes(file), before)) return null;
        String sha16 = sha256Prefix(before, 16);
        Path backup = file.resolveSibling(file.getFileName() + "." + backupTag + "." + sha16 + ".bak");
        if (!Files.exists(backup)) {
            writeAtomic(backup, before);
        } else if (!Files.isRegularFile(backup) || !Arrays.equals(Files.readAllBytes(backup), before)) {
            throw new IOException("Backup does not match the original: " + backup);
        }
        if (!writeIfUnchanged(file, after, before)) return null;
        if (packRoot != null) {
            ContentInstaller.recordMigration(packRoot, file, before, after, stockHashes);
        }
        return backup;
    }

    private static String sha256Prefix(byte[] bytes, int hexChars) {
        try {
            String full = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return full.substring(0, Math.min(hexChars, full.length()));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
