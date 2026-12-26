package io.github.gaboron.spwhooks.audio;

import java.lang.reflect.*;
import java.nio.file.Path;
import java.util.Map;

public abstract class NebulaAccess {
    protected final Method readLibraryEntry;
    protected final Method entryFields;
    protected final Method entryAudio;
    protected final Method sampleRate;
    protected final Method bitsPerSample;
    protected final Method bitrate;
    protected final Field channels;
    protected final Field codec;
    protected final Object legacyEncoding;
    protected final Method legacyDecode;

    protected NebulaAccess(ClassLoader loader) throws ReflectiveOperationException {
        loader.loadClass("com.xuncorp.voxzen.tag.DesktopNebulaKt").getMethod("getDesktopNebula").invoke(null);
        readLibraryEntry = loader.loadClass("com.xuncorp.nebula.Nebula").getMethod("\u0529", String.class);
        var entryType = readLibraryEntry.getReturnType();
        entryFields = entryType.getMethod("\u037f");
        entryAudio = entryType.getMethod("\u0528");
        var audioType = entryAudio.getReturnType();
        sampleRate = audioType.getMethod("\u037f");
        bitsPerSample = audioType.getMethod("\u0528");
        bitrate = audioType.getMethod("\u052a");
        channels = audioType.getDeclaredField("\u0528");
        codec = audioType.getDeclaredField("\u052d");
        if (!channels.trySetAccessible() || !codec.trySetAccessible()) {
            throw new IllegalAccessException("Nebula AudioInfo fields");
        }
        Object decoder = null;
        Method decode = null;
        try {
            var legacyType = loader.loadClass("com.xuncorp.voxzen.tag.reader.LegacyTagEncoding");
            decoder = legacyType.getField("INSTANCE").get(null);
            decode = legacyType.getMethod("decode", Path.class, Map.class);
        } catch (ReflectiveOperationException ignored) {
            // Legacy charset decoding is optional.
        }
        legacyEncoding = decoder;
        legacyDecode = decode;
    }
}
