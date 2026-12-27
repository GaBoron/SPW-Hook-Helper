package io.github.gaboron.spwhooks;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Coordinates single-pass scanning of a host JAR archive across multiple hook targets.
 *
 * <p>Each registered {@link Target} checks {@link HookPointCache} independently before any full
 * scan begins. When one or more targets miss the cache, the archive is opened and traversed once,
 * delivering only marker-matched class entries to the missed targets. Failures in one target are
 * isolated and never prevent sibling targets from resolving or persisting their cache entries.
 */
public final class HostArchiveScan {
    @FunctionalInterface
    public interface JarAccess {
        JarFile open() throws IOException;
    }

    public interface Target<T> {
        /** Cache point ID used by this target, or {@code null} if uncached. */
        String pointId();

        /** Substrings matched against each class file's ISO-8859-1 byte pool. */
        List<String> markers();

        /**
         * Coarse prefilter substrings checked before {@link #markers()}.
         * Every string in {@link #markers()} must contain at least one prefilter.
         */
        default List<String> prefilters() {
            return markers();
        }

        /**
         * Attempts to resolve from persistent cache, returning {@code null} on miss or invalid cache.
         * Implementations may lazily open the archive via {@code jar.open()} when verification
         * against specific class entries is required.
         */
        T readCached(JarAccess jar, HookPointCache cache, HookPointCache.HostIdentity identity) throws Exception;

        /** Creates a fresh collector for a single archive scan pass. */
        Collector<T> openCollector();
    }

    public interface Collector<T> {
        /** Receives a class entry whose ISO-8859-1 pool matched at least one target marker. */
        void accept(String entryName, byte[] classBytes, String latin1Pool) throws Exception;

        /** Completes validation, resolves the final target, and writes persistent cache if applicable. */
        T finish(JarFile jar, HookPointCache cache, HookPointCache.HostIdentity identity) throws Exception;
    }

    public static final class Key<T> {
        private final Target<T> target;

        private Key(Target<T> target) {
            this.target = target;
        }
    }

    private record Outcome<T>(T value, Throwable failure, boolean cached) {}

    public static final class Results {
        private final Map<Key<?>, Outcome<?>> outcomes;
        private final boolean scannedArchive;
        private final int scannedEntries;

        private Results(Map<Key<?>, Outcome<?>> outcomes, boolean scannedArchive, int scannedEntries) {
            this.outcomes = outcomes;
            this.scannedArchive = scannedArchive;
            this.scannedEntries = scannedEntries;
        }

        @SuppressWarnings("unchecked")
        public <T> T getOrThrow(Key<T> key) throws Exception {
            Outcome<T> outcome = (Outcome<T>) requireOutcome(key);
            if (outcome.failure() != null) {
                rethrow(outcome.failure());
            }
            return outcome.value();
        }

        @SuppressWarnings("unchecked")
        public <T> T getOrNull(Key<T> key) {
            Outcome<T> outcome = (Outcome<T>) requireOutcome(key);
            return outcome.failure() == null ? outcome.value() : null;
        }

        public Throwable failure(Key<?> key) {
            return requireOutcome(key).failure();
        }

        public boolean isSuccess(Key<?> key) {
            return requireOutcome(key).failure() == null;
        }

        public boolean wasCached(Key<?> key) {
            return requireOutcome(key).cached();
        }

        public boolean scannedArchive() {
            return scannedArchive;
        }

        public int scannedEntries() {
            return scannedEntries;
        }

        private Outcome<?> requireOutcome(Key<?> key) {
            Objects.requireNonNull(key, "key");
            Outcome<?> outcome = outcomes.get(key);
            if (outcome == null) {
                throw new IllegalArgumentException("Unknown scan key");
            }
            return outcome;
        }
    }

    private record ArchiveRevision(long size, FileTime modified, Object fileKey) {}

    private static final class Pending<T> {
        final Key<T> key;
        final Target<T> target;
        final String[] prefilters;
        final String[] markers;
        final Collector<T> collector;
        Throwable failure;

        Pending(Key<T> key, Target<T> target) {
            this.key = key;
            this.target = target;
            this.prefilters = target.prefilters().toArray(String[]::new);
            this.markers = target.markers().toArray(String[]::new);
            this.collector = target.openCollector();
        }
    }

    private final File archive;
    private final HookPointCache cache;
    private final List<Key<?>> keys = new ArrayList<>();

    private HostArchiveScan(File archive, HookPointCache cache) {
        this.archive = Objects.requireNonNull(archive, "archive");
        this.cache = Objects.requireNonNull(cache, "cache");
    }

    public static HostArchiveScan create(File archive) {
        return create(archive, HookPointCache.disabled());
    }

    public static HostArchiveScan create(File archive, HookPointCache cache) {
        return new HostArchiveScan(archive, cache);
    }

    public static <T> T resolve(File archive, HookPointCache cache, Target<T> target) throws Exception {
        HostArchiveScan scan = create(archive, cache);
        Key<T> key = scan.add(target);
        return scan.execute().getOrThrow(key);
    }

    public static boolean sameArchive(File first, File second) {
        if (first == null || second == null) return false;
        Path p1 = first.toPath();
        Path p2 = second.toPath();
        try {
            if (Files.exists(p1) && Files.exists(p2)) {
                return Files.isSameFile(p1, p2);
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall through to normalized path comparison.
        }
        return p1.toAbsolutePath().normalize().equals(p2.toAbsolutePath().normalize());
    }

    public <T> Key<T> add(Target<T> target) {
        Objects.requireNonNull(target, "target");
        List<String> markers = target.markers();
        List<String> prefilters = target.prefilters();
        if (markers == null || markers.isEmpty()) {
            throw new IllegalArgumentException("Target must declare at least one marker");
        }
        if (prefilters == null || prefilters.isEmpty()) {
            throw new IllegalArgumentException("Target must declare at least one prefilter");
        }
        for (String marker : markers) {
            if (marker == null || marker.isEmpty()) {
                throw new IllegalArgumentException("Marker must be non-empty");
            }
            boolean covered = false;
            for (String prefilter : prefilters) {
                if (prefilter != null && !prefilter.isEmpty() && marker.contains(prefilter)) {
                    covered = true;
                    break;
                }
            }
            if (!covered) {
                throw new IllegalArgumentException("Prefilters do not cover marker: " + marker);
            }
        }
        Key<T> key = new Key<>(target);
        keys.add(key);
        return key;
    }

    public Results execute() throws IOException, InterruptedException {
        if (!archive.isFile()) {
            throw new IllegalArgumentException("宿主代码不是可读取的 JAR：" + archive);
        }
        if (keys.isEmpty()) {
            return new Results(Map.of(), false, 0);
        }

        Path path = archive.toPath();
        ArchiveRevision before = revision(path);
        HookPointCache.HostIdentity identity = cache.identityOf(path);

        Map<Key<?>, Outcome<?>> outcomes = new LinkedHashMap<>();
        List<Pending<?>> missed = new ArrayList<>();

        JarFile[] openedJar = new JarFile[1];
        JarAccess jarAccess = () -> {
            if (openedJar[0] == null) {
                openedJar[0] = new JarFile(archive);
            }
            return openedJar[0];
        };

        boolean scanned = false;
        int scannedEntries = 0;

        try {
            if (identity != null) {
                for (Key<?> key : keys) {
                    Object cached = tryReadCached(key.target, jarAccess, identity);
                    if (cached != null) {
                        outcomes.put(key, new Outcome<>(cached, null, true));
                    } else {
                        missed.add(openPending(key));
                    }
                }
            } else {
                for (Key<?> key : keys) {
                    missed.add(openPending(key));
                }
            }

            if (!missed.isEmpty()) {
                scanned = true;
                JarFile jar = jarAccess.open();
                var entries = jar.entries();
                while (entries.hasMoreElements()) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException("Host archive scan interrupted");
                    }
                    JarEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (!name.endsWith(".class")) continue;
                    scannedEntries++;

                    byte[] bytes;
                    try (var input = jar.getInputStream(entry)) {
                        bytes = input.readAllBytes();
                    }
                    String pool = new String(bytes, StandardCharsets.ISO_8859_1);

                    for (Pending<?> pending : missed) {
                        if (pending.failure != null) continue;
                        if (matches(pool, pending.prefilters) && matches(pool, pending.markers)) {
                            try {
                                pending.collector.accept(name, bytes, pool);
                            } catch (Throwable failure) {
                                rethrowFatal(failure);
                                pending.failure = failure;
                            }
                        }
                    }
                }

                ensureRevisionUnchanged(path, before);

                for (Pending<?> pending : missed) {
                    if (pending.failure != null) {
                        outcomes.put(pending.key, new Outcome<>(null, pending.failure, false));
                        continue;
                    }
                    try {
                        Object resolved = Objects.requireNonNull(
                                pending.collector.finish(jar, cache, identity),
                                "Target resolved to null");
                        outcomes.put(pending.key, new Outcome<>(resolved, null, false));
                    } catch (Throwable failure) {
                        rethrowFatal(failure);
                        outcomes.put(pending.key, new Outcome<>(null, failure, false));
                    }
                }
            }

            ensureRevisionUnchanged(path, before);
            return new Results(Collections.unmodifiableMap(outcomes), scanned, scannedEntries);
        } finally {
            if (openedJar[0] != null) {
                openedJar[0].close();
            }
        }
    }

    private Object tryReadCached(Target<?> target, JarAccess jarAccess, HookPointCache.HostIdentity identity)
            throws InterruptedException {
        try {
            return target.readCached(jarAccess, cache, identity);
        } catch (Throwable failure) {
            rethrowFatal(failure);
            String pointId = target.pointId();
            if (pointId != null) {
                cache.invalidate(pointId);
            }
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Pending<T> openPending(Key<?> key) {
        Key<T> typed = (Key<T>) key;
        return new Pending<>(typed, typed.target);
    }

    private static boolean matches(String pool, String[] patterns) {
        for (String pattern : patterns) {
            if (pool.indexOf(pattern) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static ArchiveRevision revision(Path path) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
        return new ArchiveRevision(attrs.size(), attrs.lastModifiedTime(), attrs.fileKey());
    }

    private static void ensureRevisionUnchanged(Path path, ArchiveRevision before) throws IOException {
        if (!revision(path).equals(before)) {
            throw new IllegalStateException("宿主代码在定位期间发生变化，请重新启用插件");
        }
    }

    private static void rethrowFatal(Throwable failure) throws InterruptedException {
        if (failure instanceof VirtualMachineError error) throw error;
        if (failure instanceof InterruptedException interrupted) throw interrupted;
    }

    private static void rethrow(Throwable failure) throws Exception {
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Exception exception) throw exception;
        throw new RuntimeException(failure);
    }
}
