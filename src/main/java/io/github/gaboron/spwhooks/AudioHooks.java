package io.github.gaboron.spwhooks;

import java.lang.classfile.ClassFile;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.reflect.*;
import java.net.JarURLConnection;
import java.util.*;

import static io.github.gaboron.spwhooks.SpwHooks.*;

/** File streams are shared by playback, import and analysis. Only the playback caller owns the live decoder. */
public final class AudioHooks {
    private AudioHooks() {}

    public static final Point<Method> FILE_STREAM = new Point<>("bass.fileStream", host -> {
        var bass = host.loader().loadClass("com.moriafly.bass.BASS");
        var parameters = new Class<?>[]{String.class, long.class, long.class, int.class};
        return unique(bass.getDeclaredMethods(), method -> Modifier.isStatic(method.getModifiers())
                && Modifier.isPublic(method.getModifiers()) && method.getReturnType() == int.class
                && Arrays.equals(method.getParameterTypes(), parameters), "BASS file factory");
    });

    private static final String FILE_DECODER_POINT = "audio.fileDecoder";
    private static final HookPointCache.Codec<String> STRING_CODEC = new HookPointCache.Codec<>() {
        @Override public void encode(String value, Map<String, String> out) { out.put("value", value); }
        @Override public String decode(Map<String, String> in) { return HookPointCache.requireValue(in, "value"); }
    };

    public static final Point<String> FILE_DECODER = new Point<>("bass.decoder", host -> {
        var factory = host.resolve(FILE_STREAM);
        var cache = host.cache();
        var identity = cache.identityOf(factory.getDeclaringClass());
        if (identity != null) {
            var cached = cache.read(identity, FILE_DECODER_POINT, STRING_CODEC);
            if (cached != null) {
                try {
                    host.loader().loadClass(cached);
                    return cached;
                } catch (ClassNotFoundException | LinkageError ignored) {
                    cache.invalidate(FILE_DECODER_POINT);
                }
            }
        }
        var owner = factory.getDeclaringClass().getName().replace('.', '/');
        var resource = Objects.requireNonNull(host.loader().getResource(owner + ".class"));
        var connection = (JarURLConnection) resource.openConnection();
        connection.setUseCaches(false);
        var matches = new ArrayList<String>();
        try (var jar = connection.getJarFile()) {
            for (var entry : Collections.list(jar.entries())) {
                var path = entry.getName();
                if (!path.startsWith("com/xuncorp/pisces/bass/impl/") || !path.endsWith(".class")) continue;
                try (var stream = jar.getInputStream(entry)) {
                    var model = ClassFile.of().parse(stream.readAllBytes());
                    boolean callsFactory = model.methods().stream().flatMap(m -> m.code().stream())
                            .flatMap(code -> code.elementList().stream())
                            .anyMatch(op -> op instanceof InvokeInstruction call && call.opcode() == Opcode.INVOKESTATIC
                                    && call.owner().asInternalName().equals(owner)
                                    && call.name().equalsString(factory.getName())
                                    && call.type().equalsString("(Ljava/lang/String;JJI)I"));
                    if (callsFactory) matches.add(model.thisClass().asInternalName().replace('/', '.'));
                }
            }
        }
        if (matches.size() != 1) throw new NoSuchMethodException("BASS decoder matches: " + matches.size());
        var resolved = matches.getFirst();
        if (identity != null) cache.write(identity, FILE_DECODER_POINT, STRING_CODEC, resolved);
        return resolved;
    });

    public record Source(Method player, Field active, Field decoded, Method handle, Method track, Method media) {}

    // The active and decoded channels can have the same type. Keep the verified mapping for this build.
    public static final Point<Source> SOURCE = new Point<>("bass.activeSource", host -> {
        var player = host.resolve(SERVICE_FIELD).getType().getMethod("getPlayer");
        var bass = host.loader().loadClass("com.xuncorp.pisces.\u0529").asSubclass(player.getReturnType());
        var active = field(bass, "\u052f");
        var decoded = field(active.getType(), "\u052e");
        var handle = decoded.getType().getMethod("\u037f");
        var track = active.getType().getMethod("\u058f");
        var media = track.getReturnType().getMethod("\u037f");
        if (handle.getReturnType() != int.class || media.getReturnType() != host.loader().loadClass(MEDIA))
            throw new NoSuchMethodException("Incompatible playback source");
        return new Source(player, active, decoded, handle, track, media);
    });

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        var field = type.getDeclaredField(name);
        if (Modifier.isStatic(field.getModifiers()) || !field.trySetAccessible())
            throw new IllegalAccessException(field.toString());
        return field;
    }
}
