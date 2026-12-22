#!/usr/bin/env python3
"""Verify built plugin JARs (Java 21 bytecode + resourcepack presence), build standalone *-resourcepack.zip, and emit SHA256SUMS.txt and release-notes.md."""
import hashlib
import io
import os
import re
import struct
import subprocess
import sys
import zipfile
from pathlib import Path


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def check_jar(jar_path: Path, inner_pack: str, expect_rp: bool) -> tuple[int, int]:
    max_major = 0
    rp_count = 0
    pack_names = [p.strip() for p in inner_pack.split(",") if p.strip()]
    if not pack_names:
        raise SystemExit("ERROR: no embedded pack specified")
    with zipfile.ZipFile(jar_path) as zf:
        for info in zf.infolist():
            if not info.filename.endswith(".class"):
                continue
            # The distribution contract also covers multi-release classes and duplicate entries.
            with zf.open(info) as stream:
                hdr = stream.read(8)
            if len(hdr) != 8 or hdr[:4] != b"\xca\xfe\xba\xbe":
                raise SystemExit(f"ERROR: {jar_path.name}: invalid class header: {info.filename}")
            major = struct.unpack(">H", hdr[6:8])[0]
            if major > 65:
                raise SystemExit(f"ERROR: {jar_path.name}: {info.filename} has class major {major} > 65")
            max_major = max(max_major, major)
        if not max_major:
            raise SystemExit(f"ERROR: {jar_path.name}: no plugin classes")
        for pack_name in pack_names:
            with zipfile.ZipFile(io.BytesIO(zf.read(pack_name))) as pack:
                files = {n for n in pack.namelist() if not n.endswith("/")}
                if "pack.yml" not in files or not any(n.startswith("configuration/") and n.endswith((".yml", ".yaml")) for n in files):
                    raise SystemExit(f"ERROR: {jar_path.name}: missing pack metadata or configuration in {pack_name}")
                if pack_name == "kitchen-base-pack.zip" and not expect_rp:
                    icons = "configuration/font/generated_item_icons.yml"
                    if icons not in files or b"kaleidoscopecookery:icon_" not in pack.read(icons):
                        raise SystemExit(f"ERROR: {jar_path.name}: missing prebuilt item icons")
                count = sum(n.startswith("resourcepack/") for n in files)
                if bool(count) != expect_rp:
                    raise SystemExit(f"ERROR: {jar_path.name}: unexpected resourcepack file count {count} in {pack_name}")
                rp_count += count
    print(f"OK {jar_path.name}: size={jar_path.stat().st_size / (1024*1024):.2f} MiB, maxMajor={max_major}, rp_files={rp_count}")
    return max_major, rp_count


def parse_pack_namespace(pack_yml_bytes: bytes, pack_name: str) -> str:
    text = pack_yml_bytes.decode("utf-8")
    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        m = re.match(r"^namespace\s*:\s*([^\s#]+)", line)
        if m:
            ns = m.group(1).strip().strip("'\"")
            if not re.fullmatch(r"[a-z0-9_.-]+", ns):
                raise SystemExit(f"ERROR: invalid pack namespace {ns!r} in {pack_name}")
            return ns
    raise SystemExit(f"ERROR: missing namespace in {pack_name}/pack.yml")


def resolve_pack_dir(pack_name: str, pack_yml_bytes: bytes) -> str:
    ns = parse_pack_namespace(pack_yml_bytes, pack_name)
    if pack_name == "kitchen-effects-pack.zip":
        return f"{ns}_effects"
    return ns


def build_standalone_resourcepack(
    bundled_jar: Path, inner_pack: str, out_path: Path, expected_rp_count: int
) -> int:
    pack_names = [p.strip() for p in inner_pack.split(",") if p.strip()]
    if not pack_names:
        raise SystemExit("ERROR: no embedded pack specified")

    collected: dict[str, bytes] = {}
    with zipfile.ZipFile(bundled_jar) as zf:
        for pack_name in pack_names:
            with zipfile.ZipFile(io.BytesIO(zf.read(pack_name))) as pack:
                pack_dir = resolve_pack_dir(pack_name, pack.read("pack.yml"))
                for info in pack.infolist():
                    if info.is_dir() or info.filename.endswith("/"):
                        continue
                    rel = info.filename
                    if not rel.startswith("resourcepack/"):
                        continue
                    if ".." in rel.split("/") or rel.startswith("/"):
                        raise SystemExit(f"ERROR: unsafe resourcepack entry {rel!r} in {pack_name}")
                    arcname = f"{pack_dir}/{rel}"
                    if arcname in collected:
                        raise SystemExit(f"ERROR: duplicate resourcepack entry {arcname!r}")
                    collected[arcname] = pack.read(info)

    if len(collected) != expected_rp_count:
        raise SystemExit(
            f"ERROR: {out_path.name}: collected {len(collected)} resourcepack files, expected {expected_rp_count}"
        )

    sorted_names = sorted(collected)
    with zipfile.ZipFile(out_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as out_zip:
        for arcname in sorted_names:
            zi = zipfile.ZipInfo(filename=arcname, date_time=(1980, 1, 1, 0, 0, 0))
            zi.compress_type = zipfile.ZIP_DEFLATED
            zi.create_system = 3
            zi.external_attr = 0o100644 << 16
            out_zip.writestr(zi, collected[arcname])

    with zipfile.ZipFile(out_path, "r") as check_zip:
        infos = check_zip.infolist()
        actual_names = [i.filename for i in infos]
        if any(i.is_dir() or i.filename.endswith("/") for i in infos):
            raise SystemExit(f"ERROR: {out_path.name}: unexpected directory entry")
        if any("/configuration/" in f"/{n}" for n in actual_names):
            raise SystemExit(f"ERROR: {out_path.name}: must not contain configuration/ files")
        if any(not re.fullmatch(r"[^/]+/resourcepack/.+", n) for n in actual_names):
            raise SystemExit(f"ERROR: {out_path.name}: unexpected non-resourcepack entry")
        if actual_names != sorted_names or len(actual_names) != expected_rp_count:
            raise SystemExit(
                f"ERROR: {out_path.name}: entry list mismatch ({len(actual_names)} vs {expected_rp_count})"
            )
        for info in infos:
            if check_zip.read(info) != collected[info.filename]:
                raise SystemExit(f"ERROR: {out_path.name}: byte mismatch for {info.filename}")

    print(f"OK {out_path.name}: size={out_path.stat().st_size / (1024*1024):.2f} MiB, rp_files={len(sorted_names)}")
    return len(sorted_names)


def git_out(*args: str) -> str:
    res = subprocess.run(["git", *args], capture_output=True, text=True, encoding="utf-8", errors="replace")
    return res.stdout.strip() if res.returncode == 0 else ""


def collect_changelog(current_tag: str, repo_slug: str) -> tuple[str, str]:
    tags = [t for t in git_out("tag", "--sort=-v:refname", "--merged", "HEAD").splitlines() if t]
    prev_tag = ""
    for t in tags:
        if t != current_tag:
            prev_tag = t
            break

    if prev_tag:
        rev_range = f"{prev_tag}..HEAD"
        raw = git_out("log", "--no-merges", "--pretty=format:%h\t%s", rev_range)
    else:
        raw = git_out("log", "--no-merges", "-n", "25", "--pretty=format:%h\t%s")

    groups = {
        "feat": [],
        "fix": [],
        "perf": [],
        "build": [],
        "other": [],
    }
    for line in raw.splitlines():
        if "\t" not in line:
            continue
        sha, subj = line.split("\t", 1)
        s_low = subj.lower()
        link = f"[`{sha}`](https://github.com/{repo_slug}/commit/{sha})" if repo_slug else f"`{sha}`"
        entry = f"- {subj} ({link})"
        if re.match(r"^(feat|feature)(\(|:|\s)", s_low):
            groups["feat"].append(entry)
        elif re.match(r"^fix(\(|:|\s)", s_low) or "fix " in s_low or "修复" in subj:
            groups["fix"].append(entry)
        elif re.match(r"^perf(\(|:|\s)", s_low) or "optimiz" in s_low or "性能" in subj:
            groups["perf"].append(entry)
        elif re.match(r"^(build|ci|chore|docs|refactor)(\(|:|\s)", s_low) or "exclude resourcepack" in s_low or "slim " in s_low:
            groups["build"].append(entry)
        else:
            groups["other"].append(entry)

    sections = []
    titles = [
        ("feat", "### Features / 新特性"),
        ("fix", "### Bug Fixes / 问题修复"),
        ("perf", "### Performance / 性能优化"),
        ("build", "### Build, CI & Maintenance / 构建与维护"),
        ("other", "### Other Changes / 其他变更"),
    ]
    for key, title in titles:
        if groups[key]:
            sections.append(title + "\n" + "\n".join(groups[key]))
    if not sections:
        sections.append("- Maintenance release.")

    compare_line = ""
    if prev_tag and repo_slug:
        compare_line = f"**Full Changelog**: https://github.com/{repo_slug}/compare/{prev_tag}...{current_tag}"
    elif repo_slug:
        compare_line = f"**Commits**: https://github.com/{repo_slug}/commits/{current_tag}"
    return "\n\n".join(sections), compare_line


def main() -> None:
    dist_dir = Path(sys.argv[1]).resolve()
    display_name = sys.argv[2]
    version = sys.argv[3]
    inner_pack = sys.argv[4]
    dep_note = sys.argv[5]
    repo_slug = os.environ.get("GITHUB_REPOSITORY", "")
    tag_name = f"v{version}"

    bundled_jars = sorted(p for p in dist_dir.glob("*.jar") if not p.name.endswith("-slim.jar"))
    slim_jars = sorted(dist_dir.glob("*-slim.jar"))
    if len(bundled_jars) != 1 or len(slim_jars) != 1:
        raise SystemExit(f"Expected 1 bundled jar and 1 slim jar in {dist_dir}, got {bundled_jars} / {slim_jars}")

    bundled = bundled_jars[0]
    slim = slim_jars[0]

    _, bundled_rp = check_jar(bundled, inner_pack, expect_rp=True)
    _, _ = check_jar(slim, inner_pack, expect_rp=False)
    rp_zip = dist_dir / f"{bundled.stem}-resourcepack.zip"
    rp_zip_count = build_standalone_resourcepack(bundled, inner_pack, rp_zip, bundled_rp)

    sha_lines = []
    artifact_rows = []
    for artifact, desc in [
        (bundled, f"开箱即用版（内嵌 `{bundled_rp}` 个 `resourcepack/` 资源文件）"),
        (slim, "精简拆包版（不含 `resourcepack/**`，适用于外部自托管/合并资源包）"),
        (
            rp_zip,
            f"独立外置资源包（含 `{rp_zip_count}` 个 `resourcepack/` 资源文件，搭配 `-slim.jar` 解压至 `plugins/CraftEngine/resources/` 或供外部自托管合并）",
        ),
    ]:
        digest = sha256_file(artifact)
        size_mib = artifact.stat().st_size / (1024 * 1024)
        sha_lines.append(f"{digest}  {artifact.name}")
        artifact_rows.append(f"| `{artifact.name}` | {size_mib:.2f} MiB | {desc} | `{digest[:16]}...` |")

    (dist_dir / "SHA256SUMS.txt").write_text("\n".join(sha_lines) + "\n", encoding="utf-8")

    changelog_md, compare_line = collect_changelog(tag_name, repo_slug)
    # Prefer operator-facing notes for a tagged version; keep commit history as a fallback.
    if re.fullmatch(r"v[0-9]+(?:[.][0-9]+){2}", tag_name):
        curated = Path(__file__).resolve().parents[1] / "release-notes" / f"{tag_name}.md"
        if curated.is_file():
            changelog_md = curated.read_text(encoding="utf-8").strip()
    notes = f"""# {display_name} `{tag_name}`

## 变更日志 / Changelog
{changelog_md}

## 运行环境 / Compatibility
- **Minecraft**: `1.21.1 – 26.3`（Paper / Folia，Java 21 字节码 `major 65`）
- **CraftEngine**: `26.12`（稳定编译基线）
- **依赖说明**: {dep_note}

## 发布产物 / Artifacts
| 文件 | 大小 | 说明 | SHA-256 (前 16 位) |
| --- | ---: | --- | --- |
{chr(10).join(artifact_rows)}

完整校验值见附件 `SHA256SUMS.txt`。

{compare_line}
"""
    (dist_dir / "release-notes.md").write_text(notes.strip() + "\n", encoding="utf-8")
    print(f"Generated {dist_dir / 'SHA256SUMS.txt'} and {dist_dir / 'release-notes.md'}")


if __name__ == "__main__":
    main()
