package io.github.gaboron.spwhooks.audio;

import java.lang.reflect.*;
import io.github.gaboron.spwhooks.*;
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
        var nebula = loader.loadClass("com.xuncorp.nebula.Nebula");
        readLibraryEntry = SpwHooks.unique(nebula.getDeclaredMethods(), m ->
                Modifier.isPublic(m.getModifiers()) && Modifier.isStatic(m.getModifiers())
                && m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class
                && HostSymbols.hasType(m.getReturnType(), "Lcom/xuncorp/nebula/LibraryEntry;"), "library entry");
        var entryType = readLibraryEntry.getReturnType();
        entryFields = ModelFields.getter(entryType, "fields", Map.class);
        entryAudio = SpwHooks.unique(entryType.getMethods(), m -> !Modifier.isStatic(m.getModifiers())
                && m.getParameterCount() == 0 && HostSymbols.hasType(m.getReturnType(),
                "Lcom/xuncorp/nebula/AudioInfo;"), "audio info");
        var audioType = entryAudio.getReturnType();
        sampleRate = ModelFields.getter(audioType, "sampleRate", int.class);
        bitsPerSample = ModelFields.getter(audioType, "bitsPerSample", int.class);
        bitrate = ModelFields.getter(audioType, "bitrate", long.class);
        channels = ModelFields.field(audioType, "channels", int.class);
        codec = ModelFields.field(audioType, "codec", String.class);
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
