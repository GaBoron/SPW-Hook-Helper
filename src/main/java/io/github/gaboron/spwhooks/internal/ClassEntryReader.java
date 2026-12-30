package io.github.gaboron.spwhooks.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Scan-local scratch space. Only matched entries need an independently owned byte array. */
public final class ClassEntryReader {
    private byte[] buffer = new byte[16 * 1024];
    private int length;

    public String readPool(JarFile jar, JarEntry entry) throws IOException {
        read(jar, entry);
        return pool();
    }

    public String readMatchingPool(JarFile jar, JarEntry entry, ClassMarkers markers) throws IOException {
        return readMatches(jar, entry, markers) ? pool() : null;
    }

    private String pool() {
        return new String(buffer, 0, length, StandardCharsets.ISO_8859_1);
    }

    public boolean readMatches(JarFile jar, JarEntry entry, ClassMarkers markers) throws IOException {
        read(jar, entry);
        return markers.matches(buffer, length);
    }

    private void read(JarFile jar, JarEntry entry) throws IOException {
        length = 0;
        try (var input = jar.getInputStream(entry)) {
            // Read to EOF even if the archive reports an inaccurate uncompressed size.
            while (true) {
                int count = input.read(buffer, length, buffer.length - length);
                if (count < 0) break;
                length += count;
                if (length == buffer.length) {
                    int next = input.read();
                    if (next < 0) break;
                    buffer = Arrays.copyOf(buffer, Math.multiplyExact(length, 2));
                    buffer[length++] = (byte) next;
                }
            }
        }
    }

    public byte[] copyBytes() {
        return Arrays.copyOf(buffer, length);
    }
}
