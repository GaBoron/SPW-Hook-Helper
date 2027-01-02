package io.github.gaboron.reload;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

record Inbox(Path root) {
    interface Handler {
        void apply(String id, Path candidate, Path work) throws Exception;
    }

    void poll(Handler handler) throws IOException {
        if (!Files.isDirectory(root)) return;
        try (var requests = Files.newDirectoryStream(root, "*.request")) {
            for (Path request : requests) {
                String name = request.getFileName().toString();
                if (!name.matches("[a-f0-9]{32}\\.request")) continue;
                String token = name.substring(0, 32);
                Path active = root.resolve(token + ".active");
                try {
                    Files.move(request, active, StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.NoSuchFileException cancelled) {
                    continue;
                }
                String result;
                try {
                    process(active, handler);
                    result = "OK";
                } catch (Exception | LinkageError failure) {
                    result = "ERROR " + failure + (failure.getCause() == null ? "" : " / " + failure.getCause());
                    System.err.println(result);
                }
                Files.writeString(active, result);
                Files.move(active, root.resolve(token + ".result"), StandardCopyOption.ATOMIC_MOVE);
            }
        }
    }

    private void process(Path request, Handler handler) throws Exception {
        if (Files.getLastModifiedTime(request).toInstant().isBefore(Instant.now().minusSeconds(30)))
            throw new IOException("Expired build request");
        var lines = Files.readAllLines(request);
        if (lines.size() != 3 || !lines.getFirst().matches("[a-zA-Z0-9_.-]+"))
            throw new IOException("Invalid request");
        String id = lines.getFirst();
        String prefix = id + "=";
        List<String> paths = Files.readAllLines(root.resolve("projects.txt")).stream()
                .filter(line -> line.startsWith(prefix)).toList();
        if (paths.size() != 1) throw new IOException("Expected one configured path for " + id);
        Path directory = Path.of(paths.getFirst().substring(prefix.length()));
        if (!directory.isAbsolute() || !Files.isDirectory(directory))
            throw new IOException("Expected an absolute build directory for " + id);
        String name = lines.get(1);
        if (!name.endsWith(".spmod") || name.contains("/") || name.contains("\\") || name.contains(":"))
            throw new IOException("Invalid package filename");
        Path source = directory.resolve(name);
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Expected a regular package file: " + source);
        // A crash or unconfirmed rollback reserves this plugin's only recovery slot.
        Path work = root.resolve("reload-" + id);
        try {
            Files.createDirectory(work);
        } catch (java.nio.file.FileAlreadyExistsException pending) {
            throw new IOException("Check the installed plugin and move the recovery directory before retrying: " + work);
        }
        Path candidate = Files.createDirectory(work.resolve("new")).resolve(source.getFileName());
        try {
            try (var input = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS)) {
                Files.copy(input, candidate);
            }
            var digest = MessageDigest.getInstance("SHA-256");
            try (var input = new java.security.DigestInputStream(Files.newInputStream(candidate), digest)) {
                input.transferTo(java.io.OutputStream.nullOutputStream());
            }
            if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(lines.getLast()))
                throw new IOException("Build output changed after submission");
            handler.apply(id, candidate, work);
        } finally {
            Files.deleteIfExists(candidate);
            Files.delete(candidate.getParent());
            try {
                Files.delete(work);
            } catch (java.nio.file.DirectoryNotEmptyException retained) {
                System.err.println("SPW Hot Reload backup: " + work);
            }
        }
    }
}
