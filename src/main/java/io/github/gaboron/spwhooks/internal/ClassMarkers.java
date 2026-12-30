package io.github.gaboron.spwhooks.internal;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Immutable multi-pattern search for fixed ASCII markers in raw class files. */
public final class ClassMarkers {
    private final byte[][] markers;
    private final int width;
    private final int[] shifts = new int[256];

    public ClassMarkers(String... patterns) {
        if (patterns.length == 0) throw new IllegalArgumentException("No class markers");
        markers = new byte[patterns.length][];
        int shortest = Integer.MAX_VALUE;
        for (int i = 0; i < patterns.length; i++) {
            String pattern = patterns[i];
            if (pattern.isEmpty() || !StandardCharsets.US_ASCII.newEncoder().canEncode(pattern)) {
                throw new IllegalArgumentException("Expected a non-empty ASCII class marker");
            }
            markers[i] = pattern.getBytes(StandardCharsets.US_ASCII);
            shortest = Math.min(shortest, pattern.length());
        }
        width = shortest;
        // Align the rightmost occurrence across all equal-width prefixes. A zero shift
        // means the window could start a marker, so verify the complete bytes below.
        Arrays.fill(shifts, width);
        for (byte[] marker : markers) {
            for (int i = 0; i < width; i++) {
                int value = marker[i] & 0xff;
                shifts[value] = Math.min(shifts[value], width - 1 - i);
            }
        }
    }

    public boolean matches(byte[] bytes) {
        return matches(bytes, bytes.length);
    }

    boolean matches(byte[] bytes, int length) {
        int offset = 0;
        while (offset <= length - width) {
            int shift = shifts[bytes[offset + width - 1] & 0xff];
            if (shift != 0) {
                offset += shift;
                continue;
            }
            for (byte[] marker : markers) {
                if (marker.length <= length - offset &&
                        Arrays.equals(bytes, offset, offset + marker.length, marker, 0, marker.length)) {
                    return true;
                }
            }
            offset++;
        }
        return false;
    }
}
