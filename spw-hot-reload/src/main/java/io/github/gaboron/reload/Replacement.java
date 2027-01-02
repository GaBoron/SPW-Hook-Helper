package io.github.gaboron.reload;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.jar.Manifest;
import java.util.zip.ZipFile;

final class Replacement {
    static final String SELF = "spw-hot-reload";

    interface Host {
        Instance find(String id) throws Exception;
        void update(String id, Path archive) throws Exception;
        void start(String id) throws Exception;
    }

    record Instance(Object loader, Path directory, String version, boolean started) {
        Path archive() {
            return directory.resolveSibling(directory.getFileName() + ".spmod");
        }
    }

    record Package(String version, String provider, String permissions, String dependencies) {
        static Package inspect(Path path, String id) throws IOException {
            try (var zip = new ZipFile(path.toFile())) {
                var names = new HashSet<String>();
                for (var entry : zip.stream().toList()) {
                    String name = entry.getName();
                    if (name.contains("\\") || name.contains(":") || name.startsWith("/")
                            || !Path.of(name).normalize().equals(Path.of(name))
                            || Path.of(name).startsWith("..") || !names.add(name.toLowerCase(Locale.ROOT)))
                        throw new IOException("Unsafe archive entry: " + name);
                    var crc = new java.util.zip.CRC32();
                    try (var input = new java.util.zip.CheckedInputStream(zip.getInputStream(entry), crc)) {
                        if (input.transferTo(java.io.OutputStream.nullOutputStream()) != entry.getSize()
                                || crc.getValue() != entry.getCrc())
                            throw new IOException("Corrupt archive entry: " + name);
                    }
                }
                var manifest = zip.getEntry("classes/META-INF/MANIFEST.MF");
                if (manifest == null) throw new IOException("Missing plugin manifest");
                var attrs = new Manifest(zip.getInputStream(manifest)).getMainAttributes();
                String version = attrs.getValue("Plugin-Version");
                String entry = attrs.getValue("Plugin-Class");
                if (!id.equals(attrs.getValue("Plugin-Id")) || version == null || version.isBlank()
                        || entry == null || zip.getEntry("classes/" + entry.replace('.', '/') + ".class") == null)
                    throw new IOException("Invalid plugin identity or entry class for " + id);
                return new Package(version, attrs.getValue("Plugin-Provider"),
                        attrs.getValue("Plugin-Permissions"), attrs.getValue("Plugin-Dependencies"));
            }
        }

        boolean compatible(Package other) {
            return Objects.equals(provider, other.provider) && Objects.equals(permissions, other.permissions)
                    && Objects.equals(dependencies, other.dependencies);
        }
    }

    static void apply(Host host, String id, Path candidate, Path work) throws Exception {
        if (SELF.equalsIgnoreCase(id)) throw new IOException("Cannot reload the development plugin");
        var next = Package.inspect(candidate, id);
        var old = host.find(id);
        if (old == null || !old.started) throw new IOException("Expected a running local plugin: " + id);
        Path source = old.archive();
        Path backup = work.resolve(source.getFileName());
        var previous = Package.inspect(source, id);
        if (!previous.version.equals(old.version) || !previous.compatible(next))
            throw new IOException("Installed package mismatch or provider, permissions or dependencies changed");
        Path destination = source.resolveSibling(candidate.getFileName());
        if (Files.exists(destination) && !Files.isSameFile(source, destination))
            throw new IOException("Another installed package owns " + destination);

        // The host transaction rolls back install failures. Startup can still fail after it commits.
        Files.copy(source, backup);
        try {
            host.update(id, candidate);
        } catch (Exception failure) {
            var current = host.find(id);
            if (current != null && current.started && current.loader == old.loader
                    && Files.mismatch(source, backup) == -1) {
                Files.delete(backup);
                throw new IOException("Host rejected update. Original instance still running", failure);
            }
            throw new IOException("Host rejected update. Verify plugin status. Backup: " + backup, failure);
        }
        try {
            activate(host, id, next.version, old.loader, candidate);
        } catch (Exception failure) {
            try {
                host.update(id, backup);
                activate(host, id, previous.version, null, backup);
            } catch (Exception recovery) {
                failure.addSuppressed(recovery);
                throw new IOException("Recovery unconfirmed. Restart SPW and restore " + backup
                        + " if needed. Recovery error: " + recovery, failure);
            }
            Files.delete(backup);
            throw new IOException("Startup failed. Previous package restarted", failure);
        }
        Files.delete(backup);
    }

    private static void activate(Host host, String id, String version, Object previous, Path expected) throws Exception {
        var current = host.find(id);
        if (current == null || current.loader == previous || !version.equals(current.version))
            throw new IOException("Expected a new plugin instance at version " + version);
        if (Files.mismatch(current.archive(), expected) != -1)
            throw new IOException("The installed package differs from " + expected.getFileName());
        if (!current.started) host.start(id);
        var running = host.find(id);
        if (running == null || !running.started || running.loader != current.loader)
            throw new IOException("Plugin did not reach STARTED");
    }
}
