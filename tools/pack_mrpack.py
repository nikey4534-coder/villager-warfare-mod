#!/usr/bin/env python3
"""Package Villager Warfare into a Modrinth (.mrpack) modpack archive.

Usage:
    python tools/pack_mrpack.py              # Build fresh JAR via Gradle, then pack .mrpack
    python tools/pack_mrpack.py --skip-build # Reuse existing build/libs/<mod>-<version>.jar
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import subprocess
import sys
import zipfile
from pathlib import Path


def parse_gradle_properties(path: Path) -> dict[str, str]:
    props: dict[str, str] = {}
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        props[key.strip()] = value.strip()
    return props


def run_gradle_jar(project_root: Path) -> None:
    env = os.environ.copy()
    if os.name == "nt":
        if not env.get("JAVA_HOME"):
            default_jdk = Path(env.get("LOCALAPPDATA", "")) / "Programs" / "Microsoft" / "jdk-21.0.9.10-hotspot"
            if (default_jdk / "bin" / "java.exe").is_file():
                env["JAVA_HOME"] = str(default_jdk)
        cmd = [str(project_root / "gradlew.bat"), "jar", "--no-daemon"]
    else:
        cmd = [str(project_root / "gradlew"), "jar", "--no-daemon"]

    print(f"[build] Running: {' '.join(cmd)}")
    subprocess.run(cmd, cwd=project_root, env=env, check=True)


def verify_mod_jar(jar_path: Path) -> dict[str, object]:
    if not jar_path.is_file():
        raise FileNotFoundError(f"Mod JAR not found: {jar_path}")

    with zipfile.ZipFile(jar_path, "r") as zf:
        names = zf.namelist()
        has_mods_toml = "META-INF/neoforge.mods.toml" in names
        jarjar_entries = [n for n in names if n.startswith("META-INF/jarjar/") and n.endswith(".jar")]
        devtest_entries = [n for n in names if "devtest" in n]

    if not has_mods_toml:
        raise RuntimeError(f"Invalid NeoForge mod JAR (missing META-INF/neoforge.mods.toml): {jar_path}")
    if devtest_entries:
        raise RuntimeError(f"Production JAR unexpectedly contains devtest classes: {devtest_entries[:5]}")

    return {
        "entries": len(names),
        "jarjar": jarjar_entries,
    }


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def build_mrpack(project_root: Path, skip_build: bool = False, output: Path | None = None) -> Path:
    props = parse_gradle_properties(project_root / "gradle.properties")
    mod_id = props["mod_id"]
    mod_name = props["mod_name"]
    mod_version = props["mod_version"]
    mod_description = props.get("mod_description", "")
    mc_version = props["minecraft_version"]
    neo_version = props["neo_version"]

    if not skip_build:
        run_gradle_jar(project_root)

    jar_name = f"{mod_id}-{mod_version}.jar"
    jar_path = project_root / "build" / "libs" / jar_name
    jar_info = verify_mod_jar(jar_path)

    out_path = output or (project_root / "build" / "distributions" / f"{mod_id}-{mod_version}.mrpack")
    out_path.parent.mkdir(parents=True, exist_ok=True)

    index_payload = {
        "formatVersion": 1,
        "game": "minecraft",
        "versionId": mod_version,
        "name": f"村民重装军武 ({mod_name})",
        "summary": mod_description,
        "files": [],
        "dependencies": {
            "minecraft": mc_version,
            "neoforge": neo_version,
        },
    }

    with zipfile.ZipFile(out_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        zf.writestr(
            "modrinth.index.json",
            json.dumps(index_payload, ensure_ascii=False, indent=2) + "\n",
        )
        zf.write(jar_path, arcname=f"overrides/mods/{jar_name}")

    print(f"[ok] Created: {out_path}")
    print(f"[ok] Size: {out_path.stat().st_size:,} bytes")
    print(f"[ok] SHA256: {sha256_file(out_path)}")
    print(f"[ok] Bundled JAR: overrides/mods/{jar_name} ({jar_info['entries']} entries)")
    if jar_info["jarjar"]:
        print(f"[ok] Jar-in-Jar dependencies: {', '.join(jar_info['jarjar'])}")
    return out_path


def main() -> int:
    parser = argparse.ArgumentParser(description="Package Villager Warfare as a .mrpack modpack.")
    parser.add_argument("--skip-build", action="store_true", help="Skip Gradle jar build and use existing JAR.")
    parser.add_argument("-o", "--output", type=Path, default=None, help="Custom output .mrpack path.")
    args = parser.parse_args()

    project_root = Path(__file__).resolve().parent.parent
    build_mrpack(project_root, skip_build=args.skip_build, output=args.output)
    return 0


if __name__ == "__main__":
    sys.exit(main())
