package io.github.gaboron.reload;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class VerifyReload implements Replacement.Host {
    private final Path root;
    private final Path artifact;
    private Replacement.Instance running;
    private int installs;
    private int failedStarts;

    private VerifyReload(Path root) throws Exception {
        this.root = root;
        artifact = Files.createDirectory(root.resolve("output")).resolve("demo-2.0.spmod");
        running = new Replacement.Instance(new Object(), root.resolve("demo"), "1", true);
        pack(running.archive(), "old", "");
        Files.writeString(root.resolve("projects.txt"), "demo=" + artifact.getParent() + "\nother=" + root);
        pack(artifact.resolveSibling("demo-1.0.spmod"), "old", "");
    }

    private static void pack(Path path, String marker, String permissions) throws IOException {
        try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
            zip.putNextEntry(new ZipEntry("classes/META-INF/MANIFEST.MF"));
            zip.write(("Manifest-Version: 1.0\nPlugin-Class: Demo\nPlugin-Id: demo\nPlugin-Version: 1\n"
                    + "Plugin-Permissions: " + permissions + "\n\n").getBytes());
            zip.putNextEntry(new ZipEntry("classes/Demo.class"));
            zip.write(marker.getBytes());
        }
    }

    @Override public Replacement.Instance find(String id) { return running; }

    @Override public void update(String id, Path packageFile) throws Exception {
        installs++;
        try (var zip = new ZipFile(packageFile.toFile())) {
            String marker = new String(zip.getInputStream(zip.getEntry("classes/Demo.class")).readAllBytes());
            if (!marker.equals(packageFile.getParent().endsWith("new") ? "new" : "old"))
                throw new AssertionError(marker);
        }
        Files.copy(packageFile, running.archive(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        running = new Replacement.Instance(new Object(), running.directory(), "1", false);
    }

    @Override public void start(String id) throws Exception {
        if (failedStarts > 0) {
            failedStarts--;
            throw new IOException("start failed");
        }
        running = new Replacement.Instance(running.loader(), running.directory(), "1", true);
    }

    private void submit(String expected, boolean stale) throws Exception {
        submit(artifact.getFileName().toString(), expected, stale);
    }

    private void submit(String filename, String expected, boolean stale) throws Exception {
        String token = UUID.randomUUID().toString().replace("-", "");
        var digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(artifact));
        Files.writeString(root.resolve(token + ".request"), "demo\n" + filename + "\n" + HexFormat.of().formatHex(digest));
        if (stale) pack(artifact, "changed", "");
        new Inbox(root).poll((id, candidate, work) -> Replacement.apply(this, id, candidate, work));
        String result = Files.readString(root.resolve(token + ".result"));
        if (!result.contains(expected)) throw new AssertionError(result);
    }

    private void check() throws Exception {
        pack(artifact, "new", "");
        for (String unsafe : new String[]{"../demo.spmod", "..\\demo.spmod", "C:demo.spmod",
                artifact.toString(), "demo.jar"}) {
            submit(unsafe, "Invalid package filename", false);
        }
        submit("missing.spmod", "Expected a regular package", false);
        submit("changed after submission", true);
        pack(artifact, "new", "library-read");
        submit("permissions", false);
        if (installs != 0) throw new AssertionError();
        pack(artifact, "new", "");
        failedStarts = 1;
        submit("Previous package restarted", false);
        Path work = root.resolve("reload-demo");
        if (installs != 2 || !running.started() || Files.exists(work)) throw new AssertionError();
        submit("OK", false);
        if (installs != 3 || !running.started() || Files.exists(work)) throw new AssertionError();
        submit("OK", false);
        if (installs != 4 || !running.started() || Files.exists(work)) throw new AssertionError();
        pack(running.archive(), "old", "");
        installs = 0;
        failedStarts = 2;
        submit("Recovery unconfirmed", false);
        submit("move the recovery directory", false);
        if (installs != 2 || Files.mismatch(work.resolve("demo.spmod"), running.archive()) != -1)
            throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        Path plugin = Path.of(args[0]);
        Replacement.Package.inspect(plugin, Replacement.SELF);
        try (var zip = new ZipFile(plugin.toFile())) {
            var helper = zip.stream().filter(e -> e.getName().startsWith("lib/spw-hook-helper-"))
                    .findFirst().orElseThrow();
            try (var jar = new java.util.zip.ZipInputStream(zip.getInputStream(helper))) {
                var files = new java.util.HashSet<String>();
                for (ZipEntry e; (e = jar.getNextEntry()) != null;) files.add(e.getName());
                if (!files.contains("io/github/gaboron/spwhooks/WorkshopLifecycle.class")
                        || !files.contains("META-INF/spw-hook-helper.kotlin_module")
                        || !files.contains("io/github/gaboron/spwhooks/NOTICE")) throw new AssertionError();
            }
        }
        Path root = Files.createTempDirectory("spw-reload-test-");
        try {
            new VerifyReload(root).check();
        } finally {
            try (var paths = Files.walk(root)) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
