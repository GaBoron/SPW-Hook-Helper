package io.github.gaboron.spwhooks;

import io.github.gaboron.spwhooks.internal.ClassEntryReader;
import io.github.gaboron.spwhooks.internal.ClassMarkers;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/**
 * Verifies HostArchiveScan failure isolation, exception semantics, interruption,
 * archive replacement/corruption handling, and large-archive single-pass performance.
 */
final class ArchiveScanFixture {
    private static final HookPointCache.Codec<String> STRING_CODEC = new HookPointCache.Codec<>() {
        @Override public void encode(String value, Map<String, String> out) { out.put("v", value); }
        @Override public String decode(Map<String, String> in) { return HookPointCache.requireValue(in, "v"); }
    };

    static void check() throws Exception {
        Path root = Files.createTempDirectory("spw-archive-scan-test-");
        try {
            checkOpenCollectorIsolation(root);
            checkReadCachedIsolationAndArchiveErrors(root);
            checkFatalErrorsAndInterruption(root);
            checkResourceRelease(root);
            checkArchiveReplacementAndSameMetadata(root);
            checkCorruptAndInvalidArchives(root);
            checkRetainedClassBytes(root);
            checkClassMarkers(root);
            checkMixedMarkers(root);
            checkLargeArchiveBenchmark(root);
        } finally {
            deleteTree(root);
        }
    }

    private static void checkOpenCollectorIsolation(Path root) throws Exception {
        Path jarPath = writeJar(root.resolve("open-collector.jar"), Map.of(
                "a/Ok.class", "marker.ok.One",
                "b/Bad.class", "marker.bad.Two"));
        Path cacheFile = root.resolve("open-collector-cache").resolve("hook-points.properties");
        var cache = HookPointCache.at(cacheFile);

        var scan = HostArchiveScan.create(jarPath.toFile(), cache);
        var okKey = scan.add(simpleTarget("iso.ok", "marker.ok.One"));
        var throwRuntimeKey = scan.add(collectorTarget("iso.openRuntime", "marker.bad.Two",
                () -> { throw new IllegalStateException("openCollector runtime failure"); }));
        var throwLinkageKey = scan.add(collectorTarget("iso.openLinkage", "marker.bad.Two",
                () -> { throw new NoClassDefFoundError("org/objectweb/asm/ClassReader"); }));
        var nullCollectorKey = scan.add(collectorTarget("iso.openNull", "marker.bad.Two", () -> null));

        var results = scan.execute();
        if (!results.scannedArchive() || results.scannedEntries() != 2) {
            throw new AssertionError("expected 2 scanned entries, got " + results.scannedEntries());
        }
        if (!results.isSuccess(okKey) || !"a/Ok.class".equals(results.getOrThrow(okKey))) {
            throw new AssertionError("sibling target did not survive openCollector failures");
        }
        if (results.isSuccess(throwRuntimeKey) || !(results.failure(throwRuntimeKey) instanceof IllegalStateException)) {
            throw new AssertionError("openCollector RuntimeException was not isolated");
        }
        if (results.isSuccess(throwLinkageKey) || !(results.failure(throwLinkageKey) instanceof NoClassDefFoundError)) {
            throw new AssertionError("openCollector LinkageError was not isolated");
        }
        if (results.isSuccess(nullCollectorKey) || !(results.failure(nullCollectorKey) instanceof NullPointerException)) {
            throw new AssertionError("null collector was not isolated");
        }
        // getOrThrow must rethrow LinkageError as Error, not wrap it.
        try {
            results.getOrThrow(throwLinkageKey);
            throw new AssertionError("expected LinkageError from getOrThrow");
        } catch (NoClassDefFoundError expected) {
            // Expected.
        }
        // Successful target's cache entry must be persisted.
        var reader = HookPointCache.at(cacheFile);
        if (!"a/Ok.class".equals(reader.read(reader.identityOf(jarPath), "iso.ok", STRING_CODEC))) {
            throw new AssertionError("successful sibling cache entry lost after openCollector failure");
        }

        // If every missed target fails in openCollector, archive should not even be scanned.
        var onlyFailing = HostArchiveScan.create(jarPath.toFile(), reader);
        var cachedOk = onlyFailing.add(simpleTarget("iso.ok", "marker.ok.One"));
        var onlyBad = onlyFailing.add(collectorTarget("iso.onlyBad", "marker.bad.Two",
                () -> { throw new IllegalArgumentException("bad config"); }));
        var res2 = onlyFailing.execute();
        if (res2.scannedArchive() || res2.scannedEntries() != 0) {
            throw new AssertionError("archive should not be scanned when only missed target failed in openCollector");
        }
        if (!res2.isSuccess(cachedOk) || !res2.wasCached(cachedOk) || res2.isSuccess(onlyBad)) {
            throw new AssertionError("unexpected outcome when cached sibling coexists with openCollector failure");
        }
    }

    private static void checkReadCachedIsolationAndArchiveErrors(Path root) throws Exception {
        Path jarPath = writeJar(root.resolve("read-cached.jar"), Map.of(
                "a/One.class", "rc.One",
                "b/Two.class", "rc.Two"));
        Path cacheFile = root.resolve("read-cached-cache").resolve("hook-points.properties");
        var cache = HookPointCache.at(cacheFile);

        // Prime cache for both points.
        var prime = HostArchiveScan.create(jarPath.toFile(), cache);
        var p1 = prime.add(simpleTarget("rc.one", "rc.One"));
        var p2 = prime.add(simpleTarget("rc.two", "rc.Two"));
        prime.execute();

        // Target 2 throws in readCached (with invalid pointId too!) -> must not break target 1's cache hit.
        var scan = HostArchiveScan.create(jarPath.toFile(), HookPointCache.at(cacheFile));
        var k1 = scan.add(simpleTarget("rc.one", "rc.One"));
        var k2 = scan.add(new HostArchiveScan.Target<String>() {
            @Override public String pointId() { return "invalid:point:id"; }
            @Override public List<String> markers() { return List.of("rc.Two"); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) {
                throw new IllegalStateException("corrupted cached descriptor");
            }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                return simpleCollector("rc.two");
            }
        });
        var results = scan.execute();
        if (!results.isSuccess(k1) || !results.wasCached(k1) || !"a/One.class".equals(results.getOrThrow(k1))) {
            throw new AssertionError("healthy cached sibling disrupted by failing readCached");
        }
        if (!results.isSuccess(k2) || results.wasCached(k2) || !"b/Two.class".equals(results.getOrThrow(k2))) {
            throw new AssertionError("failed readCached did not fall back to scan");
        }
    }

    private static void checkFatalErrorsAndInterruption(Path root) throws Exception {
        Path jarPath = writeJar(root.resolve("fatal.jar"), Map.of("a/A.class", "fatal.Marker"));

        // 1. VirtualMachineError in openCollector must propagate immediately.
        var oomOpen = HostArchiveScan.create(jarPath.toFile());
        oomOpen.add(collectorTarget("f.oomOpen", "fatal.Marker",
                () -> { throw new OutOfMemoryError("simulated OOM in openCollector"); }));
        expectThrown(OutOfMemoryError.class, oomOpen::execute, "OOM in openCollector");

        // 2. VirtualMachineError in accept must propagate immediately.
        var oomAccept = HostArchiveScan.create(jarPath.toFile());
        oomAccept.add(new HostArchiveScan.Target<String>() {
            @Override public String pointId() { return null; }
            @Override public List<String> markers() { return List.of("fatal.Marker"); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) { return null; }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                return new HostArchiveScan.Collector<>() {
                    @Override public void accept(String e, byte[] b, String p) { throw new OutOfMemoryError("simulated OOM in accept"); }
                    @Override public String finish(JarFile jar, HookPointCache c, HookPointCache.HostIdentity id) { return "x"; }
                };
            }
        });
        expectThrown(OutOfMemoryError.class, oomAccept::execute, "OOM in accept");

        // 3. InterruptedException in accept must propagate immediately.
        var intrAccept = HostArchiveScan.create(jarPath.toFile());
        intrAccept.add(new HostArchiveScan.Target<String>() {
            @Override public String pointId() { return null; }
            @Override public List<String> markers() { return List.of("fatal.Marker"); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) { return null; }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                return new HostArchiveScan.Collector<>() {
                    @Override public void accept(String e, byte[] b, String p) throws Exception {
                        throw new InterruptedException("simulated interrupt in accept");
                    }
                    @Override public String finish(JarFile jar, HookPointCache c, HookPointCache.HostIdentity id) { return "x"; }
                };
            }
        });
        expectThrown(InterruptedException.class, intrAccept::execute, "InterruptedException in accept");

        // 4. Pre-interrupted thread must fail before scanning.
        var preInterrupted = HostArchiveScan.create(jarPath.toFile());
        preInterrupted.add(simpleTarget("f.intr", "fatal.Marker"));
        Thread.currentThread().interrupt();
        try {
            expectThrown(InterruptedException.class, preInterrupted::execute, "pre-interrupted scan");
        } finally {
            Thread.interrupted();
        }
    }

    private static void checkResourceRelease(Path root) throws Exception {
        Path jarPath = writeJar(root.resolve("closeable.jar"), Map.of("a/A.class", "res.Marker"));
        var closed = new AtomicBoolean();
        var scan = HostArchiveScan.create(jarPath.toFile());
        var key = scan.add(new HostArchiveScan.Target<String>() {
            @Override public String pointId() { return null; }
            @Override public List<String> markers() { return List.of("res.Marker"); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) { return null; }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                class CloseableCollector implements HostArchiveScan.Collector<String>, AutoCloseable {
                    @Override public void accept(String e, byte[] b, String p) { throw new IllegalStateException("fail"); }
                    @Override public String finish(JarFile jar, HookPointCache c, HookPointCache.HostIdentity id) { return "x"; }
                    @Override public void close() { closed.set(true); }
                }
                return new CloseableCollector();
            }
        });
        var results = scan.execute();
        if (results.isSuccess(key) || !closed.get()) {
            throw new AssertionError("AutoCloseable collector was not closed after failure");
        }
    }

    private static void checkArchiveReplacementAndSameMetadata(Path root) throws Exception {
        Path jarPath = writeJar(root.resolve("replace.jar"), Map.of("a/A.class", "rep.Marker.V1"));
        Path cacheFile = root.resolve("replace-cache").resolve("hook-points.properties");

        // 1. Concurrent replacement during finish() must fail safely with IllegalStateException.
        var scanDuringReplace = HostArchiveScan.create(jarPath.toFile(), HookPointCache.at(cacheFile));
        scanDuringReplace.add(new HostArchiveScan.Target<String>() {
            @Override public String pointId() { return "rep.one"; }
            @Override public List<String> markers() { return List.of("rep.Marker"); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) { return null; }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                return new HostArchiveScan.Collector<>() {
                    @Override public void accept(String e, byte[] b, String p) {}
                    @Override public String finish(JarFile jar, HookPointCache c, HookPointCache.HostIdentity id) throws Exception {
                        // Simulate external update by bumping mtime (works even while JarFile is open on Windows).
                        FileTime next = FileTime.fromMillis(Files.getLastModifiedTime(jarPath).toMillis() + 5_000L);
                        Files.setLastModifiedTime(jarPath, next);
                        return "stale";
                    }
                };
            }
        });
        expectThrown(IllegalStateException.class, scanDuringReplace::execute, "concurrent archive mutation");

        // 2. Same size + same mtime content change with fresh HookPointCache must miss cache and rescan.
        Path stableJar = writeJar(root.resolve("same-meta.jar"), Map.of("a/A.class", "same.Marker.1"));
        Path metaCacheFile = root.resolve("same-meta-cache").resolve("hook-points.properties");
        var firstScan = HostArchiveScan.create(stableJar.toFile(), HookPointCache.at(metaCacheFile));
        var fk = firstScan.add(simpleTarget("same.point", "same.Marker"));
        if (!"a/A.class".equals(firstScan.execute().getOrThrow(fk))) throw new AssertionError();

        long sizeBefore = Files.size(stableJar);
        FileTime mtimeBefore = Files.getLastModifiedTime(stableJar);
        writeJar(stableJar, Map.of("a/B.class", "same.Marker.2"));
        Files.setLastModifiedTime(stableJar, mtimeBefore);
        if (Files.size(stableJar) != sizeBefore) {
            throw new AssertionError("expected equal archive sizes for same-size test");
        }
        var secondScan = HostArchiveScan.create(stableJar.toFile(), HookPointCache.at(metaCacheFile));
        var sk = secondScan.add(simpleTarget("same.point", "same.Marker"));
        var second = secondScan.execute();
        if (second.wasCached(sk) || !second.scannedArchive() || !"a/B.class".equals(second.getOrThrow(sk))) {
            throw new AssertionError("same-size/same-mtime archive replacement was not detected");
        }
    }

    private static void checkCorruptAndInvalidArchives(Path root) throws Exception {
        // Directory archive rejected.
        expectThrown(IllegalArgumentException.class,
                () -> HostArchiveScan.create(root.toFile()).execute(),
                "directory archive");

        // Missing archive rejected.
        expectThrown(IllegalArgumentException.class,
                () -> HostArchiveScan.create(root.resolve("missing.jar").toFile()).execute(),
                "missing archive");

        // Corrupt ZIP bytes fail with IOException without corrupting an existing valid cache.
        Path corruptJar = root.resolve("corrupt.jar");
        Files.writeString(corruptJar, "not-a-valid-zip-archive", StandardCharsets.UTF_8);
        Path cacheFile = root.resolve("corrupt-cache").resolve("hook-points.properties");
        var cache = HookPointCache.at(cacheFile);
        var identity = cache.identityOf(corruptJar);
        cache.write(identity, "corrupt.point", STRING_CODEC, "preserved");

        var scan = HostArchiveScan.create(corruptJar.toFile(), HookPointCache.at(cacheFile));
        scan.add(new HostArchiveScan.Target<String>() {
            @Override public String pointId() { return "corrupt.point"; }
            @Override public List<String> markers() { return List.of("any"); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) throws Exception {
                jar.open();
                return c.read(id, "corrupt.point", STRING_CODEC);
            }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                return simpleCollector("corrupt.point");
            }
        });
        expectThrown(IOException.class, scan::execute, "corrupt archive IOException");

        // Cache entry must remain intact because the failure was archive-level I/O, not cache invalidation.
        var verifyCache = HookPointCache.at(cacheFile);
        if (!"preserved".equals(verifyCache.read(verifyCache.identityOf(corruptJar), "corrupt.point", STRING_CODEC))) {
            throw new AssertionError("archive-level IOException erroneously invalidated cache entry");
        }
    }

    private static void checkClassMarkers(Path root) throws IOException {
        var patterns = List.of("ababaX", "ababY", "babb", "baaaZ");
        var markers = new ClassMarkers(patterns.toArray(String[]::new));
        for (int offset = 0; offset < 32; offset++) {
            for (String pattern : patterns) {
                for (int length = 0; length <= pattern.length(); length++) {
                    String pool = "\u00ff".repeat(offset) + "aba" + pattern.substring(0, length);
                    boolean expected = patterns.stream().anyMatch(pool::contains);
                    if (markers.matches(pool.getBytes(StandardCharsets.ISO_8859_1)) != expected) {
                        throw new AssertionError("Marker mismatch at " + offset + " for " + pool);
                    }
                }
            }
        }
        // The short entry must not complete its prefix using bytes left over from the large entry.
        var path = writeJar(root.resolve("markers.jar"), Map.of(
                "large.class", "baaaZ" + ".".repeat(20_000),
                "short.class", "baaa"));
        try (var jar = new JarFile(path.toFile())) {
            var reader = new ClassEntryReader();
            if (!reader.readMatches(jar, jar.getJarEntry("large.class"), markers)
                    || reader.readMatches(jar, jar.getJarEntry("short.class"), markers)) {
                throw new AssertionError("Marker search crossed an entry boundary");
            }
        }
    }

    private static void checkMixedMarkers(Path root) throws Exception {
        var path = writeJar(root.resolve("mixed-markers.jar"), Map.of(
                "Ascii.class", "plain.Marker",
                "Latin.class", "extension.\u00ff",
                "Noise.class", "extension.?"));
        var scan = HostArchiveScan.create(path.toFile());
        var plain = scan.add(simpleTarget("plain", "plain.Marker"));
        var latin = scan.add(simpleTarget("latin", "extension.\u00ff"));
        var unicode = scan.add(simpleTarget("unicode", "extension.\u0100"));
        var result = scan.execute();
        if (!"Ascii.class".equals(result.getOrThrow(plain))
                || !"Latin.class".equals(result.getOrThrow(latin))
                || result.isSuccess(unicode)) {
            throw new AssertionError("Mixed markers must preserve Latin-1 substring matching");
        }
    }

    private static void checkRetainedClassBytes(Path root) throws Exception {
        var path = root.resolve("retained.jar");
        var large = "x".repeat(65_535) + "\u00ffkeep";
        var small = "keep\u0000";
        try (var out = new JarOutputStream(Files.newOutputStream(path))) {
            writeEntry(out, "Large.class", large);
            writeEntry(out, "Empty.class", "");
            writeEntry(out, "Small.class", small);
            writeEntry(out, "Noise.class", "unrelated");
        }
        var target = collectorTarget("retained", "keep", () -> new HostArchiveScan.Collector<>() {
            final List<byte[]> retained = new ArrayList<>();

            @Override public void accept(String name, byte[] bytes, String pool) {
                if (!pool.equals(new String(bytes, StandardCharsets.ISO_8859_1))) throw new AssertionError(name);
                retained.add(bytes);
            }

            @Override public String finish(JarFile jar, HookPointCache cache, HookPointCache.HostIdentity id) {
                var actual = retained.stream().map(bytes -> new String(bytes, StandardCharsets.ISO_8859_1)).toList();
                if (!actual.equals(List.of(large, small))) throw new AssertionError("Class bytes overwritten or truncated");
                return "ok";
            }
        });
        HostArchiveScan.resolve(path.toFile(), HookPointCache.disabled(), target);
    }

    private static void checkLargeArchiveBenchmark(Path root) throws Exception {
        int noiseCount = 1_500;
        Path jarPath = root.resolve("large-synthetic-host.jar");
        try (var out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            for (int i = 0; i < noiseCount; i++) {
                writeEntry(out, "noise/pkg" + (i / 100) + "/Noise" + i + ".class",
                        "unrelated/noise/Class" + i + " payload_" + i);
            }
            writeEntry(out, "host/TargetAlpha.class", "bench.prefix.AlphaMarker");
            writeEntry(out, "host/TargetBeta.class", "bench.prefix.BetaMarker");
            writeEntry(out, "host/TargetGamma.class", "bench.prefix.GammaMarker");
        }
        int totalClasses = noiseCount + 3;
        Path cacheFile = root.resolve("bench-cache").resolve("hook-points.properties");

        var tAlpha = simpleTarget("bench.alpha", "bench.prefix.AlphaMarker");
        var tBeta = simpleTarget("bench.beta", "bench.prefix.BetaMarker");
        var tGamma = simpleTarget("bench.gamma", "bench.prefix.GammaMarker");

        long coldStart = System.nanoTime();
        var coldScan = HostArchiveScan.create(jarPath.toFile(), HookPointCache.at(cacheFile));
        var kA = coldScan.add(tAlpha);
        var kB = coldScan.add(tBeta);
        var kC = coldScan.add(tGamma);
        var cold = coldScan.execute();
        long coldMs = (System.nanoTime() - coldStart) / 1_000_000L;

        if (!cold.scannedArchive() || cold.scannedEntries() != totalClasses) {
            throw new AssertionError("expected single pass over " + totalClasses + " classes, got " + cold.scannedEntries());
        }
        if (!"host/TargetAlpha.class".equals(cold.getOrThrow(kA))
                || !"host/TargetBeta.class".equals(cold.getOrThrow(kB))
                || !"host/TargetGamma.class".equals(cold.getOrThrow(kC))) {
            throw new AssertionError("unexpected large-archive cold results");
        }

        long warmStart = System.nanoTime();
        var warmCache = HookPointCache.at(cacheFile);
        var warmScan = HostArchiveScan.create(jarPath.toFile(), warmCache);
        var wA = warmScan.add(tAlpha);
        var wB = warmScan.add(tBeta);
        var wC = warmScan.add(tGamma);
        var warm = warmScan.execute();
        long warmMs = (System.nanoTime() - warmStart) / 1_000_000L;

        if (warm.scannedArchive() || warm.scannedEntries() != 0
                || !warm.wasCached(wA) || !warm.wasCached(wB) || !warm.wasCached(wC)) {
            throw new AssertionError("warm start unexpectedly scanned large archive");
        }
        System.out.println("ArchiveScan benchmark (" + totalClasses + " classes, 3 targets): cold="
                + coldMs + "ms (1 pass), warm=" + warmMs + "ms (0 scans)");
    }

    private static HostArchiveScan.Target<String> simpleTarget(String pointId, String marker) {
        return new HostArchiveScan.Target<>() {
            @Override public String pointId() { return pointId; }
            @Override public List<String> markers() { return List.of(marker); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache cache, HookPointCache.HostIdentity id) {
                return cache.read(id, pointId, STRING_CODEC);
            }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                return simpleCollector(pointId);
            }
        };
    }

    private static HostArchiveScan.Collector<String> simpleCollector(String pointId) {
        return new HostArchiveScan.Collector<>() {
            final List<String> matched = new ArrayList<>();
            @Override public void accept(String entryName, byte[] classBytes, String latin1Pool) {
                matched.add(entryName);
            }
            @Override public String finish(JarFile jar, HookPointCache cache, HookPointCache.HostIdentity id) {
                if (matched.size() != 1) throw new IllegalStateException("expected 1 match, got " + matched);
                String value = matched.getFirst();
                if (id != null && pointId != null) cache.write(id, pointId, STRING_CODEC, value);
                return value;
            }
        };
    }

    private static HostArchiveScan.Target<String> collectorTarget(
            String pointId, String marker, java.util.function.Supplier<HostArchiveScan.Collector<String>> supplier) {
        return new HostArchiveScan.Target<>() {
            @Override public String pointId() { return pointId; }
            @Override public List<String> markers() { return List.of(marker); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) { return null; }
            @Override public HostArchiveScan.Collector<String> openCollector() { return supplier.get(); }
        };
    }

    @FunctionalInterface
    private interface Action {
        void run() throws Throwable;
    }

    private static void expectThrown(Class<? extends Throwable> expected, Action action, String label) {
        try {
            action.run();
        } catch (Throwable actual) {
            if (expected.isInstance(actual)) return;
            throw new AssertionError(label + ": expected " + expected.getName() + ", got " + actual, actual);
        }
        throw new AssertionError(label + ": expected " + expected.getName() + " to be thrown");
    }

    private static Path writeJar(Path jarPath, Map<String, String> entries) throws IOException {
        try (var out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            for (var entry : entries.entrySet()) {
                writeEntry(out, entry.getKey(), entry.getValue());
            }
        }
        return jarPath;
    }

    private static void writeEntry(JarOutputStream out, String name, String content) throws IOException {
        out.putNextEntry(new JarEntry(name));
        out.write(content.getBytes(StandardCharsets.ISO_8859_1));
        out.closeEntry();
    }

    private static void deleteTree(Path root) {
        try (var walk = Files.walk(root)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }
}
