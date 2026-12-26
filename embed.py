"""Embed a private, offline copy of the Java bindings in a JVM plugin."""
import argparse
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "src/main/java/io/github/gaboron/spwhooks"
HEADER = "// Generated from https://github.com/GaBoron/SPW-Hook-Helper by embed.py"
PLUGINS = {
    "AMLL into SPW": "io.github.gaboron.amllspw",
    "Salt Enhancement": "dev.gaboron.enhancement",
    "SPW Echo": "dev.gaboron.echo",
    "SPW island": "io.github.gaboron.spwisland",
    "SPW Lyrics": "dev.gaboron.spwlyrics",
    "SPW Track Mix": "dev.gaboron.spwtrackmix",
}


def plan(plugin, package, audio):
    if not (plugin / "src/main").is_dir() or not re.fullmatch(r"[a-z]\w*(\.[a-z]\w*)*", package):
        raise ValueError(f"Invalid plugin path or package: {plugin}, {package}")
    target = plugin / "src/main/java" / package.replace(".", "/") / "spwhooks"
    if not target.resolve().is_relative_to(plugin.resolve()):
        raise ValueError(target)
    for source in sorted(SOURCE.glob("*.java")):
        if source.name == "AudioHooks.java" and not audio and package not in {
            PLUGINS["AMLL into SPW"], PLUGINS["Salt Enhancement"], PLUGINS["SPW Track Mix"]
        }:
            continue
        output = target / source.name
        if output.is_symlink():
            raise ValueError(output)
        content = source.read_text(encoding="utf8").replace("io.github.gaboron.spwhooks", package + ".spwhooks")
        content = HEADER + "\n" + content
        if output.exists():
            old = output.read_text(encoding="utf8")
            if not old.startswith(HEADER + "\n"):
                raise ValueError(f"Refusing to overwrite {output}")
            if old == content:
                continue
        yield output, content


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--audio", action="store_true", help="Include the optional BASS bindings")
    parser.add_argument("--all", action="store_true", help="Update the six public sibling projects")
    parser.add_argument("plugin", type=Path, nargs="?")
    parser.add_argument("package", nargs="?")
    args = parser.parse_args()
    if args.all and not args.plugin:
        projects = [(ROOT.parent / name, package) for name, package in PLUGINS.items()]
    elif args.plugin and args.package and not args.all:
        projects = [(args.plugin, args.package)]
    else:
        parser.error("Specify --all or <plugin> <package>")
    changes = [change for project in projects for change in plan(*project, args.audio)]
    for output, content in changes:
        print(output)
        if not args.check:
            output.parent.mkdir(parents=True, exist_ok=True)
            output.write_text(content, encoding="utf8", newline="\n")
    if args.check and changes:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
