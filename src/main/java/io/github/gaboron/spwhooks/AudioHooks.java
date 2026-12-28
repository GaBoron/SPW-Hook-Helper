package io.github.gaboron.spwhooks;

import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.reflect.*;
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

    private static boolean decoder(MethodModel method, Method factory) {
        var owner = factory.getDeclaringClass().getName().replace('.', '/');
        return method.code().isPresent() && HostSymbols.code(method).stream()
                .anyMatch(op -> op instanceof InvokeInstruction call && call.opcode() == Opcode.INVOKESTATIC
                        && call.owner().asInternalName().equals(owner) && call.name().equalsString(factory.getName())
                        && call.type().equalsString(Members.descriptor(factory)));
    }

    public static final Point<String> FILE_DECODER = new Point<>("bass.decoder", host -> {
        var factory = host.resolve(FILE_STREAM);
        var cache = host.cache();
        var identity = cache.identityOf(factory.getDeclaringClass());
        if (identity != null) {
            var cached = cache.read(identity, FILE_DECODER_POINT, STRING_CODEC);
            if (cached != null) {
                try {
                    var methods = HostSymbols.methods(host.loader().loadClass(cached));
                    if (methods.stream().filter(m -> decoder(m, factory)).count() != 1)
                        throw new NoSuchMethodException(cached);
                    return cached;
                } catch (Exception | LinkageError ignored) {
                    cache.invalidate(FILE_DECODER_POINT);
                }
            }
        }
        var candidates = HostSymbols.candidates(factory.getDeclaringClass(), HostSymbols.Role.DECODER);
        var body = unique(candidates.stream().flatMap(model -> model.methods().stream()).toArray(MethodModel[]::new),
                m -> decoder(m, factory), "BASS decoder");
        var resolved = body.parent().orElseThrow().thisClass().asInternalName().replace('/', '.');
        host.loader().loadClass(resolved);
        if (identity != null) cache.write(identity, FILE_DECODER_POINT, STRING_CODEC, resolved);
        return resolved;
    });

    public record Source(Method player, Field active, Field decoded, Method handle, Method track, Method media) {}

    public static final Point<Source> SOURCE = new Point<>("bass.activeSource", host -> {
        var player = host.resolve(SERVICE_FIELD).getType().getMethod("getPlayer");
        var bass = HostSymbols.original(host.loader(), HostSymbols.Role.BASS).asSubclass(player.getReturnType());
        var active = channel(bass, "FileTempoStream");
        var decoded = channel(active.getType(), "FileStream");
        var channels = new ArrayList<Class<?>>();
        for (Class<?> type = decoded.getType(); type != null; type = type.getSuperclass()) channels.add(type);
        var channel = unique(channels.toArray(Class<?>[]::new),
                type -> HostSymbols.hasType(type, "Lcom/xuncorp/pisces/bass/channel/Channel;"), "BASS channel");
        var handles = ModelFields.constructorFields(channel, "I");
        if (handles.size() != 1) throw new NoSuchFieldException("stream handles: " + handles.size());
        var handle = ModelFields.getter(handles.getFirst());
        var track = unique(active.getType().getMethods(), m -> !Modifier.isStatic(m.getModifiers())
                && m.getParameterCount() == 0 && HostSymbols.hasType(m.getReturnType(),
                "Lcom/xuncorp/pisces/PiscesPlaybackSource;"), "playback source");
        var item = host.loader().loadClass(MEDIA);
        var media = unique(track.getReturnType().getMethods(), m -> !Modifier.isStatic(m.getModifiers())
                && m.getParameterCount() == 0 && m.getReturnType() == item, "source media");
        return new Source(player, active, decoded, handle, track, media);
    });

    private static Field channel(Class<?> type, String role) throws ReflectiveOperationException {
        var field = unique(type.getDeclaredFields(), f -> !Modifier.isStatic(f.getModifiers())
                && HostSymbols.hasType(f.getType(), "Lcom/xuncorp/pisces/bass/channel/" + role + ";"), role);
        if (!field.trySetAccessible()) throw new IllegalAccessException(field.toString());
        return field;
    }
}
