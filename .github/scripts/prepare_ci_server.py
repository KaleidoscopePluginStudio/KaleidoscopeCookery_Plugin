#!/usr/bin/env python3
"""Prepare a minimal, self-contained Paper 26.3 + relocated CraftEngine libs directory for CI builds."""
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path

PAPER_URL = "https://fill-data.papermc.io/v1/objects/2279e4e07120679c8847eee24565b37494b8189b7fd9f33767a3757f2f041364/paper-26.3-273.jar"
MAVEN_CENTRAL = "https://repo1.maven.org/maven2"

RELOCATOR_DEPS = [
    ("me/lucko/jar-relocator/1.7/jar-relocator-1.7.jar", "jar-relocator-1.7.jar"),
    ("org/ow2/asm/asm/9.8/asm-9.8.jar", "asm-9.8.jar"),
    ("org/ow2/asm/asm-commons/9.8/asm-commons-9.8.jar", "asm-commons-9.8.jar"),
]

# Exact Maven artifacts CraftEngine 26.11 relocates into plugins/CraftEngine/libs/*-remapped.jar
CE_LIBS = [
    ("net/bytebuddy/byte-buddy/1.18.16/byte-buddy-1.18.16.jar",
     "net/bytebuddy/byte-buddy/1.18.16/byte-buddy-1.18.16-remapped.jar",
     [("net.bytebuddy", "net.momirealms.craftengine.libraries.bytebuddy")]),
    ("net/bytebuddy/byte-buddy-agent/1.18.16/byte-buddy-agent-1.18.16.jar",
     "net/bytebuddy/byte-buddy-agent/1.18.16/byte-buddy-agent-1.18.16-remapped.jar",
     [("net.bytebuddy", "net.momirealms.craftengine.libraries.bytebuddy")]),
    ("org/snakeyaml/snakeyaml-engine/3.1.1/snakeyaml-engine-3.1.1.jar",
     "org/snakeyaml/snakeyaml-engine/3.1.1/snakeyaml-engine-3.1.1-remapped.jar",
     [("org.snakeyaml", "net.momirealms.craftengine.libraries.snakeyaml")]),
    ("net/kyori/adventure-api/5.2.0/adventure-api-5.2.0.jar",
     "net/kyori/adventure-api/5.2.0/adventure-api-5.2.0-remapped.jar",
     [("net.kyori", "net.momirealms.craftengine.libraries")]),
    ("net/kyori/adventure-key/5.2.0/adventure-key-5.2.0.jar",
     "net/kyori/adventure-key/5.2.0/adventure-key-5.2.0-remapped.jar",
     [("net.kyori", "net.momirealms.craftengine.libraries")]),
    ("net/kyori/adventure-nbt/5.2.0/adventure-nbt-5.2.0.jar",
     "net/kyori/adventure-nbt/5.2.0/adventure-nbt-5.2.0-remapped.jar",
     [("net.kyori", "net.momirealms.craftengine.libraries")]),
    ("net/kyori/adventure-text-serializer-commons/5.2.0/adventure-text-serializer-commons-5.2.0.jar",
     "net/kyori/adventure-text-serializer-commons/5.2.0/adventure-text-serializer-commons-5.2.0-remapped.jar",
     [("net.kyori", "net.momirealms.craftengine.libraries")]),
    ("net/kyori/adventure-text-serializer-gson/5.2.0/adventure-text-serializer-gson-5.2.0.jar",
     "net/kyori/adventure-text-serializer-gson/5.2.0/adventure-text-serializer-gson-5.2.0-remapped.jar",
     [("net.kyori", "net.momirealms.craftengine.libraries")]),
    ("net/kyori/adventure-text-serializer-json/5.2.0/adventure-text-serializer-json-5.2.0.jar",
     "net/kyori/adventure-text-serializer-json/5.2.0/adventure-text-serializer-json-5.2.0-remapped.jar",
     [("net.kyori", "net.momirealms.craftengine.libraries")]),
    ("net/kyori/adventure-text-serializer-json-legacy-impl/5.2.0/adventure-text-serializer-json-legacy-impl-5.2.0.jar",
     "net/kyori/adventure-text-serializer-json-legacy-impl/5.2.0/adventure-text-serializer-json-legacy-impl-5.2.0-remapped.jar",
     [("net.kyori", "net.momirealms.craftengine.libraries")]),
    ("net/kyori/adventure-text-serializer-legacy/5.2.0/adventure-text-serializer-legacy-5.2.0.jar",
     "net/kyori/adventure-text-serializer-legacy/5.2.0/adventure-text-serializer-legacy-5.2.0-remapped.jar",
     [("net.kyori", "net.momirealms.craftengine.libraries")]),
    ("net/kyori/option/1.1.0/option-1.1.0.jar",
     "net/kyori/option/1.1.0/option-1.1.0-remapped.jar",
     [("net.kyori", "net.momirealms.craftengine.libraries")]),
]

RELOCATE_JAVA = r"""
import me.lucko.jarrelocator.JarRelocator;
import me.lucko.jarrelocator.Relocation;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class RelocateTool {
    public static void main(String[] args) throws Exception {
        File in = new File(args[0]);
        File out = new File(args[1]);
        out.getParentFile().mkdirs();
        List<Relocation> rules = new ArrayList<>();
        for (int i = 2; i + 1 < args.length; i += 2) {
            rules.add(new Relocation(args[i], args[i + 1]));
        }
        new JarRelocator(in, out, rules).run();
    }
}
"""


def download(url: str, dest: Path) -> None:
    if dest.is_file() and dest.stat().st_size > 0:
        return
    dest.parent.mkdir(parents=True, exist_ok=True)
    req = urllib.request.Request(url, headers={"User-Agent": "Kaleidoscope-CI/1.0"})
    with urllib.request.urlopen(req, timeout=120) as resp, open(dest, "wb") as out:
        shutil.copyfileobj(resp, out)


def main() -> None:
    target = Path(sys.argv[1]).resolve()
    marker = target / ".ci-server-ready-v1"
    if marker.is_file():
        print(f"CI server cache hit: {target}")
        return

    target.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="kaleido-ci-") as tmp:
        tmp_path = Path(tmp)

        # 1. Download and patch official Paper 26.3 via Paperclip's built-in patchonly mode
        paper_bundler = tmp_path / "paper-26.3-bundler.jar"
        print("Downloading official Paper 26.3...")
        download(PAPER_URL, paper_bundler)

        javac = shutil.which("javac") or os.path.join(os.environ.get("JAVA_HOME", ""), "bin", "javac")
        java = shutil.which("java") or os.path.join(os.environ.get("JAVA_HOME", ""), "bin", "java")

        print("Running Paperclip patchonly to materialize versions/26.3/paper-26.3.jar & libraries/...")
        subprocess.run(
            [java, "-Dpaperclip.patchonly=true", "-jar", str(paper_bundler)],
            cwd=str(target),
            check=True,
        )
        # Prune Paperclip cache/bundler junk not needed for compilation
        cache_dir = target / "cache"
        if cache_dir.is_dir():
            shutil.rmtree(cache_dir, ignore_errors=True)
        # Keep only the libraries Gradle compatCompileOnly needs (keeps actions/cache tiny!)
        libs_dir = target / "libraries"
        if libs_dir.is_dir():
            keep_roots = {"io", "it", "com"}
            for child in list(libs_dir.iterdir()):
                if child.name not in keep_roots:
                    shutil.rmtree(child, ignore_errors=True)

        # 2. Download jar-relocator + ASM and compile tiny RelocateTool
        tool_jars = []
        for rel_path, name in RELOCATOR_DEPS:
            jar_dest = tmp_path / "tools" / name
            download(f"{MAVEN_CENTRAL}/{rel_path}", jar_dest)
            tool_jars.append(str(jar_dest))
        java_src = tmp_path / "RelocateTool.java"
        java_src.write_text(RELOCATE_JAVA, encoding="utf-8")
        cp = os.pathsep.join(tool_jars)
        subprocess.run([javac, "-cp", cp, str(java_src)], check=True)

        # 3. Download and relocate CraftEngine runtime libs
        ce_libs_root = target / "plugins" / "CraftEngine" / "libs"
        run_cp = os.pathsep.join([str(tmp_path), *tool_jars])
        for maven_rel, out_rel, rules in CE_LIBS:
            raw_jar = tmp_path / "raw" / Path(maven_rel).name
            out_jar = ce_libs_root / out_rel
            download(f"{MAVEN_CENTRAL}/{maven_rel}", raw_jar)
            cmd = [java, "-cp", run_cp, "RelocateTool", str(raw_jar), str(out_jar)]
            for src_pkg, dst_pkg in rules:
                cmd.extend([src_pkg, dst_pkg])
            subprocess.run(cmd, check=True)
        print(f"Relocated {len(CE_LIBS)} CraftEngine libraries into {ce_libs_root}")

    marker.write_text("paper-26.3-273+ce-26.11\n", encoding="utf-8")
    print(f"CI server ready at {target}")


if __name__ == "__main__":
    main()
