"""Read-only source boundary and embedded binary check. Run after building each plugin."""
import argparse
import re
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
NOTICES = {"io/github/gaboron/spwhooks/" + name: (ROOT / name).read_bytes()
           for name in ("LICENSE", "NOTICE")}
PUBLIC = ("AMLL into SPW", "Salt Enhancement", "SPW Echo", "SPW island", "SPW Lyrics", "SPW Track Mix")
HOST = re.compile(r"xuncorp[./](?:voxzen|pisces|nebula)|\\u0[3579b]\w\w|\.marked\(\"|\.spwhooks\.(?:SpwHooks|QueueLayout)\b(?!\.)")
REFLECTION = re.compile(r"\.get(?:Declared)?(?:Field|Method|Constructor)s?\(|\.declared(?:Fields|Methods|Constructors)|\.loadClass\(|Class\.forName|\.classfile\.|\.methods\b")
# Non-SPW reflection. Only the reviewed number of occurrences is allowed.
EXCEPTIONS = {
    ("Salt Enhancement", "PluginRemovalListener.kt"): 1,  # PF4J
    ("SPW Echo", "AudioFileFacts.java"): 14,  # jaudiotagger
    ("SPW Echo", "QuietTagReader.java"): 6,  # jaudiotagger logging
    ("SPW island", "HostPlayerVisibility.kt"): 2,  # plugin's own bridge
    ("SPW island", "WindowsGpuTextureImport.kt"): 7,  # Skiko
}


def check_sources(project):
    failures = []
    sources = [p for p in (project / "src/main").rglob("*") if p.suffix in (".java", ".kt")]
    if not sources:
        raise ValueError(f"No sources under {project}")
    for path in sources:
        lines = path.read_text(encoding="utf-8").splitlines()
        reflection = []
        for n, line in enumerate(lines, 1):
            if HOST.search(line) and "io.github.gaboron.spwhooks" not in line:
                failures.append(f"{path}:{n} host symbol")
            if REFLECTION.search(line):
                reflection.append(n)
        if len(reflection) != EXCEPTIONS.get((project.name, path.name), 0):
            failures.append(f"{path} review reflection at {reflection}")
    if failures:
        raise ValueError("\n".join(failures))


def verify_package(artifact, expected):
    with zipfile.ZipFile(artifact) as package:
        paths = package.namelist()
        manifest = package.read("classes/META-INF/MANIFEST.MF").replace(b"\r\n ", b"").decode()
        version = re.search(r"Plugin-Version: (\S+)", manifest).group(1)
        if version not in artifact.name:
            raise ValueError(f"Unexpected plugin version {version} in {artifact}")
        embedded = [p for p in paths if "/spwhooks/" in p and p.endswith(".class")
                    or p.endswith("spw-hook-helper.kotlin_module") or p.removeprefix("classes/") in NOTICES]
        if len(embedded) != len(expected) or set(embedded) != expected.keys():
            raise ValueError(f"{artifact} duplicate, obsolete or missing bindings: {set(embedded) ^ expected.keys()}")
        for path, data in expected.items():
            if package.read(path) != data:
                raise ValueError(f"{artifact} stale {path}")
        print(f"{artifact}: {len(embedded)} matching files")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("projects", nargs="*", type=Path)
    parser.add_argument("--jar", type=Path, help="compare the most recently built package with this Helper JAR")
    args = parser.parse_args()
    if args.jar:
        with zipfile.ZipFile(args.jar) as jar:
            for name, contents in NOTICES.items():
                if jar.read(name) != contents:
                    raise ValueError(f"Incorrect Helper notice: {name}")
            expected = {"classes/" + name: jar.read(name) for name in jar.namelist()
                        if name.endswith((".class", ".kotlin_module")) or name in NOTICES}
        if "classes/io/github/gaboron/spwhooks/SpwHooks.class" not in expected:
            raise ValueError("Not a Helper JAR")
    for project in args.projects or [ROOT.parent / name for name in PUBLIC]:
        check_sources(project)
        print(f"{project.name}: source check passed")
        if args.jar:
            artifact = max((project / "build/libs").glob("*.spmod"), key=lambda p: p.stat().st_mtime)
            verify_package(artifact, expected)


if __name__ == "__main__":
    main()
