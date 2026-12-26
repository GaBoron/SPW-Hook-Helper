package io.github.gaboron.spwhooks;

import io.github.gaboron.spwhooks.compose.HostPlayerTarget;
import io.github.gaboron.spwhooks.compose.NativePlayerTarget;
import io.github.gaboron.spwhooks.navigation.HostBytecodeIndex;
import io.github.gaboron.spwhooks.navigation.HostPlayerMenuDiscovery;
import io.github.gaboron.spwhooks.navigation.HostUiDiscovery;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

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
            var nativePlayer = new NativePlayerTarget(
                    m, "c/Caller", m, List.of(new NativePlayerTarget.Chrome(m, "c/C")),
                    m, m, m, m, m, m,
                    new NativePlayerTarget.MoreMenu(m, m, m, m, m, m),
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
        } finally {
            deleteTree(root);
        }
    }

    private static void deleteTree(Path root) {
        try (var walk = Files.walk(root)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }
}
