package net.kaleidoscope.lib.plugin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class LegacyDatapackContracts {
    public static void main(String[] args) throws Exception {
        Path world = Files.createTempDirectory("legacy-packs");
        try {
            Path source = Files.writeString(world.resolve("source-data.zip"), "first");
            Path first = LegacyDatapacks.install(world, "alpha", source);
            if (!first.equals(LegacyDatapacks.install(world, "alpha", source))) throw new AssertionError("restart");
            Files.writeString(first, "custom");
            if (LegacyDatapacks.install(world, "alpha", source) != null || !Files.readString(first).equals("custom"))
                throw new AssertionError("custom pack overwritten");
            if (LegacyDatapacks.install(world, "beta", source) == null) throw new AssertionError("name collision");
            Files.copy(source, world.resolve("datapacks/source-data.zip"));
            if (LegacyDatapacks.install(world, "gamma", source) != null) throw new AssertionError("manual duplicate");
        } finally {
            try (var files = Files.walk(world)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }
}
