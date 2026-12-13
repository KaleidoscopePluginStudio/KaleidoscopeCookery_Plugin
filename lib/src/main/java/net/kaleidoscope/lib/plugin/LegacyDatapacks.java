package net.kaleidoscope.lib.plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** First-install helper for servers without DATAPACK_DISCOVERY. Never replaces an existing world file. */
final class LegacyDatapacks {
    private LegacyDatapacks() { }

    static Path install(Path world, String name, Path prepared) throws IOException {
        if (!name.matches("[a-z0-9_.-]+")) throw new IOException("Invalid datapack name: " + name);
        Path packs = world.resolve("datapacks");
        if (Files.isSymbolicLink(packs)) throw new IOException("Refusing linked datapack directory " + packs);
        Files.createDirectories(packs);
        Path target = packs.resolve(name + ".zip");
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            return Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && Files.mismatch(target, prepared) == -1
                    ? target : null;
        }
        if (Files.exists(packs.resolve(prepared.getFileName()), LinkOption.NOFOLLOW_LINKS)) return null;
        Path pending = Files.createTempFile(packs, ".pending-", ".tmp");
        try {
            Files.copy(prepared, pending, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return Files.move(pending, target); // No REPLACE_EXISTING, even if a concurrent installer won.
        } finally {
            Files.deleteIfExists(pending);
        }
    }
}
