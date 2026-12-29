package io.github.gaboron.spwhooks;

import io.github.gaboron.spwhooks.compose.HostPlayerTarget;
import io.github.gaboron.spwhooks.compose.NativePlayerTarget;
import io.github.gaboron.spwhooks.navigation.HostBytecodeIndex;
import io.github.gaboron.spwhooks.navigation.HostPlayerMenuDiscovery;
import io.github.gaboron.spwhooks.navigation.HostUiDiscovery;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

final class CacheFixture {
    private static final HookPointCache.Codec<String> STRING_CODEC = new HookPointCache.Codec<>() {
        @Override public void encode(String value, Map<String, String> out) { out.put("v", value); }
        @Override public String decode(Map<String, String> in) { return HookPointCache.requireValue(in, "v"); }
    };

    static void check() throws Exception {
        Path root = Files.createTempDirectory("spw-hook-cache-test-");
        try {
            Path hostJar = root.resolve("host.jar");
            Files.writeString(hostJar, "host-build-1", StandardCharsets.UTF_8);
            Path cacheFile = root.resolve("plugin-a").resolve("hook-points.properties");

            // 1. Cold start discovers and writes; warm start reuses without calling loader.
            var loads = new AtomicInteger();
            var cold = HookPointCache.at(cacheFile);
            String first = cold.resolve(hostJar, "test.point", STRING_CODEC, () -> {
                loads.incrementAndGet();
                return "alpha";
            });
            if (!"alpha".equals(first) || loads.get() != 1) throw new AssertionError("cold load failed");

            var warm = HookPointCache.at(cacheFile);
            String second = warm.resolve(hostJar, "test.point", STRING_CODEC, () -> {
                loads.incrementAndGet();
                return "unexpected";
            });
            if (!"alpha".equals(second) || loads.get() != 1) throw new AssertionError("warm cache miss");

            // Verify atomic write left no .tmp files and only one cache file exists.
            try (var files = Files.list(cacheFile.getParent())) {
                var names = files.map(p -> p.getFileName().toString()).toList();
                if (!names.equals(List.of("hook-points.properties"))) {
                    throw new AssertionError("unexpected cache files: " + names);
                }
            }

            // 2. Second point coexists; invalidating one point preserves the other.
            warm.resolve(hostJar, "test.other", STRING_CODEC, () -> "beta");
            warm.invalidate("test.point");
            var afterInvalidate = HookPointCache.at(cacheFile);
            if (!"beta".equals(afterInvalidate.resolve(hostJar, "test.other", STRING_CODEC, () -> {
                throw new AssertionError("other point should stay cached");
            }))) throw new AssertionError("other point lost");
            String reloaded = afterInvalidate.resolve(hostJar, "test.point", STRING_CODEC, () -> {
                loads.incrementAndGet();
                return "alpha-2";
            });
            if (!"alpha-2".equals(reloaded) || loads.get() != 2) throw new AssertionError("invalidate did not trigger reload");

            // 3. Host archive update (same byte length!) invalidates cache via SHA-256.
            var mtime = Files.getLastModifiedTime(hostJar);
            Files.writeString(hostJar, "host-build-2", StandardCharsets.UTF_8);
            Files.setLastModifiedTime(hostJar, mtime);
            var afterHostUpdate = HookPointCache.at(cacheFile);
            String hostUpdated = afterHostUpdate.resolve(hostJar, "test.point", STRING_CODEC, () -> {
                loads.incrementAndGet();
                return "alpha-host-2";
            });
            if (!"alpha-host-2".equals(hostUpdated) || loads.get() != 3) {
                throw new AssertionError("host update with preserved size/mtime was not detected");
            }

            // 4. Helper version change invalidates cache.
            var upgradedHelper = new HookPointCache(cacheFile, SpwHooks.VERSION + "-next");
            String helperUpdated = upgradedHelper.resolve(hostJar, "test.point", STRING_CODEC, () -> {
                loads.incrementAndGet();
                return "alpha-helper-next";
            });
            if (!"alpha-helper-next".equals(helperUpdated) || loads.get() != 4) {
                throw new AssertionError("helper version change was not detected");
            }

            // 5. Corrupted cache file recovers automatically.
            Files.writeString(cacheFile, "corrupted=yes\n_format=1\n", StandardCharsets.UTF_8);
            var afterCorruption = HookPointCache.at(cacheFile);
            String recovered = afterCorruption.resolve(hostJar, "test.point", STRING_CODEC, () -> {
                loads.incrementAndGet();
                return "recovered";
            });
            if (!"recovered".equals(recovered) || loads.get() != 5) {
                throw new AssertionError("corrupted cache did not recover");
            }

            // Tampered value fails checksum and recovers automatically.
            String validContent = Files.readString(cacheFile, StandardCharsets.UTF_8);
            Files.writeString(cacheFile, validContent.replace("recovered", "tampered!"), StandardCharsets.UTF_8);
            var afterTamper = HookPointCache.at(cacheFile);
            String tamperRecovered = afterTamper.resolve(hostJar, "test.point", STRING_CODEC, () -> {
                loads.incrementAndGet();
                return "clean";
            });
            if (!"clean".equals(tamperRecovered) || loads.get() != 6) {
                throw new AssertionError("tampered cache was accepted");
            }

            // 6. Directory source is never persisted to disk.
            if (HookPointCache.HostIdentity.of(root) != null) {
                throw new AssertionError("directory should not produce a cacheable HostIdentity");
            }

            // 7. Descriptor codecs round-trip cleanly.
            var method = new HostBytecodeIndex.Method("a/B", "m", "()V");
            var field = new HostBytecodeIndex.Field("a/B", "f", "I");
            var uiTargets = new HostUiDiscovery.Targets(
                    new HostUiDiscovery.Site(method, "c/D"),
                    new HostUiDiscovery.Site(method, "c/E"),
                    method, method, method, method, method, field, method,
                    List.of(method), field, List.of(field));
            var menuTargets = new HostPlayerMenuDiscovery.Targets(method, 3);
            var hostPlayer = new HostPlayerTarget(
                    new HostPlayerTarget.Member("a/S", "s", "()V"),
                    "c/Caller",
                    new HostPlayerTarget.Member("a/L", "l", "()Ljava/lang/Object;"),
                    new HostPlayerTarget.Member("a/E", "e", "()Z"));
            var m = new NativePlayerTarget.Member("a/N", "n", "()V");
            var menuBuilder = new NativePlayerTarget.Member("a/M", "b",
                    "(Lcom/xuncorp/voxzen/data/entity/Track;Lcom/xuncorp/pisces/PiscesMediaItem;"
                            + "Lcom/xuncorp/voxzen/ui/navigation/Navigator;"
                            + "Lcom/xuncorp/voxzen/service/PlaybackLyricsContent;Z"
                            + "Landroidx/compose/runtime/State;Lkotlin/jvm/functions/Function1;"
                            + "Lcom/moriafly/salt/ui/popup/PopupMenuScope;)Lkotlin/Unit;");
            var nativePlayer = new NativePlayerTarget(
                    m, "c/Caller", m, List.of(new NativePlayerTarget.Chrome(m, "c/C")),
                    m, m, m, m, m, m,
                    new NativePlayerTarget.MoreMenu(menuBuilder, m, m, m, m, m, m, m),
                    new NativePlayerTarget.PointerSetting(m, Set.of(m)),
                    new NativePlayerTarget.WindowPlayerMount(m, m),
                    List.of(m),
                    new NativePlayerTarget.FullscreenCaption(m, m));

            var codecCache = HookPointCache.at(root.resolve("plugin-b").resolve("hook-points.properties"));
            var identity = HookPointCache.HostIdentity.of(hostJar);
            codecCache.write(identity, HostUiDiscovery.POINT_ID, HostUiDiscovery.CACHE_CODEC, uiTargets);
            codecCache.write(identity, HostPlayerMenuDiscovery.POINT_ID, HostPlayerMenuDiscovery.CACHE_CODEC, menuTargets);
            codecCache.write(identity, HostPlayerTarget.POINT_ID, HostPlayerTarget.CACHE_CODEC, hostPlayer);
            codecCache.write(identity, NativePlayerTarget.POINT_ID, NativePlayerTarget.CACHE_CODEC, nativePlayer);

            var codecReader = HookPointCache.at(root.resolve("plugin-b").resolve("hook-points.properties"));
            if (!uiTargets.equals(codecReader.read(identity, HostUiDiscovery.POINT_ID, HostUiDiscovery.CACHE_CODEC)))
                throw new AssertionError("HostUiDiscovery codec mismatch");
            if (!menuTargets.equals(codecReader.read(identity, HostPlayerMenuDiscovery.POINT_ID, HostPlayerMenuDiscovery.CACHE_CODEC)))
                throw new AssertionError("HostPlayerMenuDiscovery codec mismatch");
            if (!hostPlayer.equals(codecReader.read(identity, HostPlayerTarget.POINT_ID, HostPlayerTarget.CACHE_CODEC)))
                throw new AssertionError("HostPlayerTarget codec mismatch");
            if (!nativePlayer.equals(codecReader.read(identity, NativePlayerTarget.POINT_ID, NativePlayerTarget.CACHE_CODEC)))
                throw new AssertionError("NativePlayerTarget codec mismatch");

            // 8. Concurrent reads and writes remain consistent and leave no temp files.
            var concurrentCache = HookPointCache.at(root.resolve("plugin-c").resolve("hook-points.properties"));
            var pool = Executors.newFixedThreadPool(4);
            try {
                var tasks = List.of("p1", "p2", "p3", "p4").stream()
                        .map(id -> pool.submit(() -> {
                            for (int i = 0; i < 10; i++) {
                                String val = concurrentCache.resolve(hostJar, id, STRING_CODEC, () -> id + "-val");
                                if (!(id + "-val").equals(val)) throw new AssertionError("bad concurrent value: " + val);
                            }
                            return null;
                        })).toList();
                for (Future<?> task : tasks) task.get();
            } finally {
                pool.shutdownNow();
            }
            try (var files = Files.list(root.resolve("plugin-c"))) {
                var names = files.map(p -> p.getFileName().toString()).toList();
                if (!names.equals(List.of("hook-points.properties"))) {
                    throw new AssertionError("leftover files after concurrent writes: " + names);
                }
            }

            // 9. HostArchiveScan single-pass batching, cache reuse, and failure isolation.
            checkArchiveScan(root);
        } finally {
            deleteTree(root);
        }
    }

    private static void checkArchiveScan(Path root) throws Exception {
        Path jarPath = root.resolve("synthetic-host.jar");
        try (var out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            writeEntry(out, "a/Alpha.class", "prefix.alpha.MarkerOne");
            writeEntry(out, "b/Beta.class", "prefix.beta.MarkerTwo");
            writeEntry(out, "c/Other.class", "unrelated.library.Class");
            writeEntry(out, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n");
        }
        File jarFile = jarPath.toFile();
        Path cacheFile = root.resolve("scan-plugin").resolve("hook-points.properties");
        var cache = HookPointCache.at(cacheFile);

        var alphaScans = new AtomicInteger();
        var betaScans = new AtomicInteger();
        var alphaTarget = syntheticTarget("scan.alpha", "prefix.", "prefix.alpha.MarkerOne", alphaScans);
        var betaTarget = syntheticTarget("scan.beta", "prefix.", "prefix.beta.MarkerTwo", betaScans);

        // Cold batch: both miss cache, JAR is traversed exactly once (3 .class entries).
        var coldScan = HostArchiveScan.create(jarFile, cache);
        var kAlpha = coldScan.add(alphaTarget);
        var kBeta = coldScan.add(betaTarget);
        var cold = coldScan.execute();
        if (!cold.scannedArchive() || cold.scannedEntries() != 3) {
            throw new AssertionError("expected single 3-class scan, got scanned=" + cold.scannedArchive() + " entries=" + cold.scannedEntries());
        }
        if (cold.wasCached(kAlpha) || cold.wasCached(kBeta)) throw new AssertionError("cold scan marked cached");
        if (!"a/Alpha.class".equals(cold.getOrThrow(kAlpha)) || !"b/Beta.class".equals(cold.getOrThrow(kBeta))) {
            throw new AssertionError("unexpected cold results");
        }
        if (alphaScans.get() != 1 || betaScans.get() != 1) throw new AssertionError("unexpected collector hit counts");

        // Warm batch: fresh cache instance hits both without scanning JAR.
        var warmCache = HookPointCache.at(cacheFile);
        var warmScan = HostArchiveScan.create(jarFile, warmCache);
        var wAlpha = warmScan.add(alphaTarget);
        var wBeta = warmScan.add(betaTarget);
        var warm = warmScan.execute();
        if (warm.scannedArchive() || warm.scannedEntries() != 0) {
            throw new AssertionError("warm batch should not scan archive");
        }
        if (!warm.wasCached(wAlpha) || !warm.wasCached(wBeta)) throw new AssertionError("warm batch should report cached");
        if (!"a/Alpha.class".equals(warm.getOrThrow(wAlpha)) || !"b/Beta.class".equals(warm.getOrThrow(wBeta))) {
            throw new AssertionError("unexpected warm results");
        }
        if (alphaScans.get() != 1 || betaScans.get() != 1) throw new AssertionError("warm batch invoked collectors");

        // Partial miss: invalidating only beta scans only beta while alpha stays cached.
        warmCache.invalidate("scan.beta");
        var partialScan = HostArchiveScan.create(jarFile, warmCache);
        var pAlpha = partialScan.add(alphaTarget);
        var pBeta = partialScan.add(betaTarget);
        var partial = partialScan.execute();
        if (!partial.scannedArchive() || !partial.wasCached(pAlpha) || partial.wasCached(pBeta)) {
            throw new AssertionError("partial miss state mismatch");
        }
        if (alphaScans.get() != 1 || betaScans.get() != 2) throw new AssertionError("partial miss collector count mismatch");

        // Failure isolation: a failing target in accept() or finish() must not affect sibling targets.
        var isolatedCache = HookPointCache.at(root.resolve("isolated").resolve("hook-points.properties"));
        var isoScan = HostArchiveScan.create(jarFile, isolatedCache);
        var okKey = isoScan.add(syntheticTarget("scan.ok", "prefix.", "prefix.alpha.MarkerOne", new AtomicInteger()));
        var failAcceptKey = isoScan.add(failingTarget("scan.failAccept", "prefix.beta.MarkerTwo", true));
        var failFinishKey = isoScan.add(failingTarget("scan.failFinish", "prefix.beta.MarkerTwo", false));
        var iso = isoScan.execute();
        if (!iso.isSuccess(okKey) || !"a/Alpha.class".equals(iso.getOrThrow(okKey))) {
            throw new AssertionError("sibling target failed when another target threw");
        }
        if (iso.isSuccess(failAcceptKey) || iso.failure(failAcceptKey) == null) {
            throw new AssertionError("accept failure was not captured");
        }
        if (iso.isSuccess(failFinishKey) || iso.failure(failFinishKey) == null) {
            throw new AssertionError("finish failure was not captured");
        }
        if (!"a/Alpha.class".equals(isolatedCache.read(isolatedCache.identityOf(jarPath), "scan.ok", STRING_CODEC))) {
            throw new AssertionError("successful sibling target did not persist cache");
        }

        // Prefilter validation: prefilters must cover all markers.
        try {
            HostArchiveScan.create(jarFile).add(new HostArchiveScan.Target<String>() {
                @Override public String pointId() { return null; }
                @Override public List<String> markers() { return List.of("com.example.Foo"); }
                @Override public List<String> prefilters() { return List.of("org.other."); }
                @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache c, HookPointCache.HostIdentity id) { return null; }
                @Override public HostArchiveScan.Collector<String> openCollector() { throw new AssertionError(); }
            });
            throw new AssertionError("uncovered marker prefilter was accepted");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    private static HostArchiveScan.Target<String> syntheticTarget(
            String pointId, String prefilter, String marker, AtomicInteger hits) {
        return new HostArchiveScan.Target<>() {
            @Override public String pointId() { return pointId; }
            @Override public List<String> markers() { return List.of(marker); }
            @Override public List<String> prefilters() { return List.of(prefilter); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache cache, HookPointCache.HostIdentity id) {
                return cache.read(id, pointId, STRING_CODEC);
            }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                return new HostArchiveScan.Collector<>() {
                    final List<String> matched = new ArrayList<>();
                    @Override public void accept(String entryName, byte[] classBytes, String latin1Pool) {
                        hits.incrementAndGet();
                        matched.add(entryName);
                    }
                    @Override public String finish(JarFile jar, HookPointCache cache, HookPointCache.HostIdentity id) {
                        if (matched.size() != 1) throw new IllegalStateException("expected 1 match, got " + matched);
                        String value = matched.getFirst();
                        if (id != null) cache.write(id, pointId, STRING_CODEC, value);
                        return value;
                    }
                };
            }
        };
    }

    private static HostArchiveScan.Target<String> failingTarget(String pointId, String marker, boolean failInAccept) {
        return new HostArchiveScan.Target<>() {
            @Override public String pointId() { return pointId; }
            @Override public List<String> markers() { return List.of(marker); }
            @Override public String readCached(HostArchiveScan.JarAccess jar, HookPointCache cache, HookPointCache.HostIdentity id) {
                return null;
            }
            @Override public HostArchiveScan.Collector<String> openCollector() {
                return new HostArchiveScan.Collector<>() {
                    @Override public void accept(String entryName, byte[] classBytes, String latin1Pool) {
                        if (failInAccept) throw new IllegalStateException("boom in accept");
                    }
                    @Override public String finish(JarFile jar, HookPointCache cache, HookPointCache.HostIdentity id) {
                        throw new IllegalStateException("boom in finish");
                    }
                };
            }
        };
    }

    private static void writeEntry(JarOutputStream out, String name, String content) throws Exception {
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
