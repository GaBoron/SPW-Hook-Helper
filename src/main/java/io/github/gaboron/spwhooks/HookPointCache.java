package io.github.gaboron.spwhooks;

import io.github.gaboron.spwhooks.navigation.HostBytecodeIndex;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Per-plugin persistent cache for expensive bytecode-scanned hook descriptors.
 * Entries are bound to the host archive identity, Helper version, and point ID,
 * written atomically to a single file so old host/Helper entries never accumulate.
 */
public final class HookPointCache {
    private static final System.Logger LOG = System.getLogger(HookPointCache.class.getName());
    private static final String FORMAT = "2";
    private static final long MAX_BYTES = 256 * 1024;
    private static final String KEY_FORMAT = "_format";
    private static final String KEY_HELPER = "_helper";
    private static final String KEY_HOST_SHA256 = "_host.sha256";
    private static final String KEY_HOST_SIZE = "_host.size";
    private static final String KEY_HOST_MODIFIED = "_host.modified";
    private static final String KEY_CHECKSUM = "_checksum";
    private static final String ENTRY_PREFIX = "p.";

    private static final HookPointCache DISABLED = new HookPointCache(null, SpwHooks.VERSION);

    public record HostIdentity(Path path, long size, String modified, String sha256) {
        public static HostIdentity of(Class<?> host) {
            Objects.requireNonNull(host, "host");
            try {
                return of(HostBytecodeIndex.source(host));
            } catch (IOException | RuntimeException ignored) {
                return null;
            }
        }

        public static HostIdentity of(Path source) {
            Objects.requireNonNull(source, "source");
            try {
                Path resolved = source.toRealPath();
                BasicFileAttributes attrs = Files.readAttributes(resolved, BasicFileAttributes.class);
                // Directory timestamps do not reflect changes to nested class files.
                if (!attrs.isRegularFile()) return null;
                String hash = sha256File(resolved);
                return new HostIdentity(resolved, attrs.size(), attrs.lastModifiedTime().toString(), hash);
            } catch (IOException | InterruptedException | RuntimeException ignored) {
                if (ignored instanceof InterruptedException) Thread.currentThread().interrupt();
                return null;
            }
        }

        boolean stillMatchesFile() {
            try {
                BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
                return attrs.isRegularFile()
                        && attrs.size() == size
                        && attrs.lastModifiedTime().toString().equals(modified);
            } catch (IOException | RuntimeException ignored) {
                return false;
            }
        }
    }

    public interface Codec<T> {
        void encode(T value, Map<String, String> out);
        T decode(Map<String, String> in);
    }

    @FunctionalInterface
    public interface Loader<T> {
        T load() throws Exception;
    }

    private record Snapshot(String hostSha256, long hostSize, String hostModified,
                            Map<String, Map<String, String>> entries) {
        boolean matches(HostIdentity host) {
            return host != null
                    && hostSha256.equals(host.sha256())
                    && hostSize == host.size()
                    && hostModified.equals(host.modified());
        }
    }

    private final Path file;
    private final String helperVersion;
    private Snapshot loaded;
    private HostIdentity rememberedHost;

    HookPointCache(Path file, String helperVersion) {
        this.file = file == null ? null : file.toAbsolutePath().normalize();
        this.helperVersion = Objects.requireNonNull(helperVersion, "helperVersion");
    }

    public static HookPointCache at(Path file) {
        return new HookPointCache(Objects.requireNonNull(file, "file"), SpwHooks.VERSION);
    }

    public static HookPointCache forPlugin(String pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        String safe = sanitize(pluginId);
        if (safe.isEmpty()) throw new IllegalArgumentException("Invalid pluginId: " + pluginId);
        Path base = defaultCacheRoot();
        return base == null ? disabled() : at(base.resolve("spw-hook-helper").resolve(safe).resolve("hook-points.properties"));
    }

    public static HookPointCache disabled() {
        return DISABLED;
    }

    public boolean isEnabled() {
        return file != null;
    }

    public Path file() {
        return file;
    }

    public synchronized <T> T read(HostIdentity host, String pointId, Codec<T> codec) {
        if (!isEnabled() || host == null) return null;
        validatePointId(pointId);
        Objects.requireNonNull(codec, "codec");
        Snapshot snapshot = currentSnapshot(host);
        if (snapshot == null) return null;
        Map<String, String> raw = snapshot.entries().get(pointId);
        if (raw == null || raw.isEmpty()) return null;
        try {
            return Objects.requireNonNull(codec.decode(Collections.unmodifiableMap(raw)));
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.DEBUG, "Discarding invalid cached hook point " + pointId, failure);
            invalidate(pointId);
            return null;
        }
    }

    public synchronized <T> void write(HostIdentity host, String pointId, Codec<T> codec, T value) {
        if (!isEnabled() || host == null || value == null) return;
        validatePointId(pointId);
        Objects.requireNonNull(codec, "codec");
        Map<String, String> encoded = new LinkedHashMap<>();
        codec.encode(value, encoded);
        if (encoded.isEmpty()) return;
        Snapshot snapshot = currentSnapshot(host);
        Map<String, Map<String, String>> next = new LinkedHashMap<>();
        if (snapshot != null) {
            for (var entry : snapshot.entries().entrySet()) {
                next.put(entry.getKey(), new LinkedHashMap<>(entry.getValue()));
            }
        }
        next.put(pointId, encoded);
        Snapshot updated = new Snapshot(host.sha256(), host.size(), host.modified(), next);
        loaded = updated;
        persist(updated);
    }

    public synchronized void invalidate(String pointId) {
        if (!isEnabled()) return;
        validatePointId(pointId);
        if (loaded == null) loaded = readFromDisk();
        if (loaded == null) {
            clear();
            return;
        }
        Map<String, Map<String, String>> next = new LinkedHashMap<>();
        for (var entry : loaded.entries().entrySet()) {
            if (!entry.getKey().equals(pointId)) {
                next.put(entry.getKey(), new LinkedHashMap<>(entry.getValue()));
            }
        }
        Snapshot updated = new Snapshot(loaded.hostSha256(), loaded.hostSize(), loaded.hostModified(), next);
        loaded = updated;
        persist(updated);
    }

    public synchronized void clear() {
        if (!isEnabled()) return;
        loaded = null;
        rememberedHost = null;
        Snapshot empty = new Snapshot("", 0L, "", Map.of());
        persist(empty);
    }

    public synchronized HostIdentity identityOf(Class<?> host) {
        if (!isEnabled()) return null;
        try {
            return identityOf(HostBytecodeIndex.source(host));
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    public synchronized HostIdentity identityOf(Path archive) {
        if (!isEnabled()) return null;
        try {
            Path resolved = archive.toRealPath();
            HostIdentity existing = rememberedHost;
            if (existing != null && existing.path().equals(resolved) && existing.stillMatchesFile()) {
                return existing;
            }
            HostIdentity fresh = HostIdentity.of(resolved);
            rememberedHost = fresh;
            return fresh;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    public <T> T resolve(Class<?> host, String pointId, Codec<T> codec, Loader<T> loader) throws Exception {
        HostIdentity identity = identityOf(host);
        return resolve(identity, pointId, codec, loader);
    }

    public <T> T resolve(Path archive, String pointId, Codec<T> codec, Loader<T> loader) throws Exception {
        HostIdentity identity = identityOf(archive);
        return resolve(identity, pointId, codec, loader);
    }

    public <T> T resolve(HostIdentity host, String pointId, Codec<T> codec, Loader<T> loader) throws Exception {
        Objects.requireNonNull(loader, "loader");
        if (isEnabled() && host != null) {
            T cached = read(host, pointId, codec);
            if (cached != null) return cached;
        }
        T resolved = Objects.requireNonNull(loader.load());
        if (isEnabled() && host != null && host.stillMatchesFile()) {
            write(host, pointId, codec, resolved);
        }
        return resolved;
    }

    private Snapshot currentSnapshot(HostIdentity host) {
        if (loaded != null && loaded.matches(host)) return loaded;
        Snapshot disk = readFromDisk();
        if (disk != null && disk.matches(host)) {
            loaded = disk;
            return disk;
        }
        return null;
    }

    private Snapshot readFromDisk() {
        if (file == null) return null;
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) return null;
            Properties props = new Properties();
            String content = Files.readString(file, StandardCharsets.UTF_8);
            props.load(new StringReader(content));
            if (!FORMAT.equals(props.getProperty(KEY_FORMAT))
                    || !helperVersion.equals(props.getProperty(KEY_HELPER))) {
                return null;
            }
            String sha256 = props.getProperty(KEY_HOST_SHA256);
            String sizeText = props.getProperty(KEY_HOST_SIZE);
            String modified = props.getProperty(KEY_HOST_MODIFIED);
            String expectedChecksum = props.getProperty(KEY_CHECKSUM);
            if (sha256 == null || sha256.isEmpty() || sizeText == null || modified == null || expectedChecksum == null) {
                return null;
            }
            long size = Long.parseLong(sizeText);
            if (!expectedChecksum.equals(computeChecksum(props))) return null;

            Map<String, Map<String, String>> entries = new LinkedHashMap<>();
            for (String key : props.stringPropertyNames()) {
                if (!key.startsWith(ENTRY_PREFIX)) continue;
                String rest = key.substring(ENTRY_PREFIX.length());
                int sep = rest.indexOf(':');
                if (sep <= 0 || sep == rest.length() - 1) return null;
                String pointId = rest.substring(0, sep);
                String field = rest.substring(sep + 1);
                entries.computeIfAbsent(pointId, ignored -> new LinkedHashMap<>())
                        .put(field, props.getProperty(key));
            }
            return new Snapshot(sha256, size, modified, entries);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private void persist(Snapshot snapshot) {
        if (file == null) return;
        Path temp = null;
        try {
            Path parent = file.getParent();
            if (parent != null) Files.createDirectories(parent);
            Properties props = new Properties();
            props.setProperty(KEY_FORMAT, FORMAT);
            props.setProperty(KEY_HELPER, helperVersion);
            props.setProperty(KEY_HOST_SHA256, snapshot.hostSha256());
            props.setProperty(KEY_HOST_SIZE, Long.toString(snapshot.hostSize()));
            props.setProperty(KEY_HOST_MODIFIED, snapshot.hostModified());
            for (var point : snapshot.entries().entrySet()) {
                String prefix = ENTRY_PREFIX + point.getKey() + ":";
                for (var field : point.getValue().entrySet()) {
                    if (field.getKey() != null && field.getValue() != null) {
                        props.setProperty(prefix + field.getKey(), field.getValue());
                    }
                }
            }
            props.setProperty(KEY_CHECKSUM, computeChecksum(props));

            Path dir = parent != null ? parent : Path.of(".");
            temp = Files.createTempFile(dir, file.getFileName().toString() + ".", ".tmp");
            try (var writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                props.store(writer, "SPW Hook Helper point cache");
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            temp = null;
        } catch (IOException | RuntimeException failure) {
            LOG.log(System.Logger.Level.DEBUG, "Failed to persist hook point cache " + file, failure);
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (IOException ignored) {}
            }
        }
    }

    private static String computeChecksum(Properties props) {
        var sorted = new TreeMap<String, String>();
        for (String name : props.stringPropertyNames()) {
            if (!KEY_CHECKSUM.equals(name)) sorted.put(name, props.getProperty(name));
        }
        MessageDigest digest = sha256();
        for (var entry : sorted.entrySet()) {
            digest.update(entry.getKey().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '=');
            digest.update(entry.getValue().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '\n');
        }
        return toHex(digest.digest());
    }

    private static String sha256File(Path path) throws IOException, InterruptedException {
        MessageDigest digest = sha256();
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Host hash interrupted");
                if (read > 0) digest.update(buffer, 0, read);
            }
        }
        return toHex(digest.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String toHex(byte[] bytes) {
        var sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static void validatePointId(String pointId) {
        if (pointId == null || pointId.isEmpty() || pointId.indexOf(':') >= 0 || pointId.length() > 128) {
            throw new IllegalArgumentException("Invalid pointId: " + pointId);
        }
    }

    private static String sanitize(String pluginId) {
        var sb = new StringBuilder(pluginId.length());
        for (int i = 0; i < pluginId.length(); i++) {
            char c = pluginId.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '-' || c == '_') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.toString().replace("..", "_");
    }

    private static Path defaultCacheRoot() {
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.startsWith("windows")) {
                String local = System.getenv("LOCALAPPDATA");
                if (local != null && !local.isBlank()) return Path.of(local);
                return Path.of(System.getProperty("user.home"), "AppData", "Local");
            }
            String xdg = System.getenv("XDG_CACHE_HOME");
            if (xdg != null && !xdg.isBlank()) return Path.of(xdg);
            return Path.of(System.getProperty("user.home"), ".cache");
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    // Shared codec helpers for descriptor serialization.
    public static String requireValue(Map<String, String> in, String key) {
        String value = in.get(key);
        if (value == null || value.isBlank() || value.length() > 4096) {
            throw new IllegalArgumentException("Missing or invalid cached field: " + key);
        }
        return value;
    }

    public static void putStringList(Map<String, String> out, String key, List<String> values) {
        out.put(key + ".count", Integer.toString(values.size()));
        for (int i = 0; i < values.size(); i++) {
            out.put(key + "." + i, Objects.requireNonNull(values.get(i)));
        }
    }

    public static List<String> readStringList(Map<String, String> in, String key, int min, int max) {
        int count = Integer.parseInt(requireValue(in, key + ".count"));
        if (count < min || count > max) {
            throw new IllegalArgumentException("Invalid list size for " + key + ": " + count);
        }
        var result = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) {
            result.add(requireValue(in, key + "." + i));
        }
        return List.copyOf(result);
    }
}
