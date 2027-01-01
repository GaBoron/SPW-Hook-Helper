package io.github.gaboron.spwhooks;

import io.github.gaboron.spwhooks.internal.ClassEntryReader;
import io.github.gaboron.spwhooks.internal.ClassMarkers;
import io.github.gaboron.spwhooks.navigation.HostBytecodeIndex;
import java.io.*;
import java.lang.classfile.*;
import java.lang.classfile.instruction.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.jar.JarFile;
import java.util.function.Predicate;

/** Retain only candidate paths. ClassValue follows the host loader's lifetime. */
public final class HostSymbols {
    private HostSymbols() {}

    public enum Role {
        TRACK("Lcom/xuncorp/voxzen/data/repo/TrackRepo;"),
        PLAYLIST("Lcom/xuncorp/voxzen/data/repo/PlaylistRepo;"),
        DECODER("com/moriafly/bass/BASS"),
        BASS("Lcom/xuncorp/pisces/BassPiscesPlayer;"),
        SEARCH("ScreenSearchBar ("),
        SELECTION("MultipleTrackPopupMenu ("),
        ROW("SidebarRouteItem ("),
        LAYOUT("SidebarItemLayout ("),
        SCREEN("BasicScreenBox ("),
        ITEMS("androidx.compose.foundation.lazy.items."),
        NAV(SpwHooks.NAVIGATION.replace('.', '/')),
        MENU("com/moriafly/salt/ui/popup/PopupMenuScope"),
        UI("com.xuncorp.voxzen.ui."),
        MAIN("com.xuncorp.voxzen.ui.main."),
        MINI("com.xuncorp.voxzen.ui.player.mini."),
        POPUP("com.xuncorp.voxzen.ui.player.popup."),
        QUEUE("com.xuncorp.voxzen.ui.player.queue."),
        SCREENS("com.xuncorp.voxzen.ui.screen.");

        final String marker;
        Role(String marker) { this.marker = marker; }
    }

    private static final ClassMarkers CANDIDATES = new ClassMarkers(Arrays.stream(Role.values())
            .map(role -> role.marker)
            .filter(marker -> marker.equals(Role.UI.marker) || !marker.startsWith(Role.UI.marker))
            .toArray(String[]::new));

    private static final ClassValue<Map<Role, List<String>>> INDEX = new ClassValue<>() {
        @Override protected Map<Role, List<String>> computeValue(Class<?> anchor) {
            var entries = new EnumMap<Role, List<String>>(Role.class);
            for (var role : Role.values()) entries.put(role, new ArrayList<>());
            try (var jar = new JarFile(HostBytecodeIndex.source(anchor).toFile())) {
                var iterator = jar.entries();
                var reader = new ClassEntryReader();
                while (iterator.hasMoreElements()) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Host scan cancelled");
                    var entry = iterator.nextElement();
                    var path = entry.getName();
                    if (!path.endsWith(".class") || path.startsWith("META-INF/")) continue;
                    var pool = reader.readMatchingPool(jar, entry, CANDIDATES);
                    if (pool == null) continue;
                    entries.forEach((role, paths) -> {
                        if (pool.contains(role.marker)) paths.add(path);
                    });
                }
                return entries;
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }
    };

    private static Class<?> anchor(Class<?> host) {
        try {
            var api = host.getClassLoader().loadClass("com.xuncorp.spw.workshop.api.WorkshopApi");
            if (HostBytecodeIndex.source(host).equals(HostBytecodeIndex.source(api))) return api;
        } catch (ClassNotFoundException | LinkageError | IOException unavailable) {
            // A separate API archive cannot identify this host.
        }
        return host;
    }

    public static List<String> uiEntries(Class<?> host, String prefix) {
        var section = Arrays.stream(Role.values()).filter(r -> prefix.startsWith(r.marker))
                .max(Comparator.comparingInt(r -> r.marker.length())).orElseThrow();
        return List.copyOf(INDEX.get(anchor(host)).get(section));
    }

    static List<ClassModel> candidates(Class<?> host, Role role) throws IOException {
        var result = new ArrayList<ClassModel>();
        try (var jar = new JarFile(HostBytecodeIndex.source(host).toFile())) {
            for (var path : INDEX.get(anchor(host)).get(role)) {
                try (var input = jar.getInputStream(jar.getJarEntry(path))) {
                    var model = ClassFile.of().parse(input.readAllBytes());
                    if (!path.equals(model.thisClass().asInternalName() + ".class")) throw new IOException(path);
                    result.add(model);
                }
            }
        }
        return result;
    }

    // Use a host class from the same capability when the API is distributed separately.
    private static Class<?> source(ClassLoader loader, Role role) throws ClassNotFoundException {
        return loader.loadClass(switch (role) {
            case TRACK -> "com.xuncorp.voxzen.data.entity.Track";
            case PLAYLIST -> "com.xuncorp.voxzen.data.entity.Playlist";
            case BASS -> "com.xuncorp.pisces.PiscesPlayer";
            case ROW, ITEMS, SCREEN, LAYOUT -> "com.xuncorp.voxzen.ui.navigation.ScreenRoute";
            default -> SpwHooks.CONTROLLER;
        });
    }

    public static Class<?> original(ClassLoader loader, Role role) throws ReflectiveOperationException {
        try {
            var types = candidates(source(loader, role), role);
            var model = SpwHooks.unique(types.toArray(ClassModel[]::new),
                    c -> original(c).equals(role.marker), role.name());
            var type = loader.loadClass(model.thisClass().asInternalName().replace('/', '.'));
            if (!hasType(type, role.marker)) throw new ClassNotFoundException(role.marker);
            return type;
        } catch (IOException | UncheckedIOException e) {
            throw new ReflectiveOperationException(role.name(), e);
        }
    }

    private static String original(ClassModel model) {
        var names = model.findAttribute(Attributes.runtimeVisibleAnnotations()).stream()
                .flatMap(a -> a.annotations().stream()).filter(a -> a.className().equalsString("Lkotlin/Metadata;"))
                .flatMap(a -> a.elements().stream()).filter(e -> e.name().equalsString("d2"))
                .map(e -> (AnnotationValue.OfArray) e.value()).filter(a -> !a.values().isEmpty())
                .map(a -> ((AnnotationValue.OfString) a.values().getFirst()).stringValue())
                .toList();
        if (names.size() > 1) throw new IllegalArgumentException("Duplicate Kotlin metadata");
        return names.isEmpty() ? "" : names.getFirst();
    }

    private static final ClassValue<String> ORIGINAL = new ClassValue<>() {
        @Override protected String computeValue(Class<?> type) {
            var path = "/" + type.getName().replace('.', '/') + ".class";
            try (var input = type.getResourceAsStream(path)) {
                if (input == null) throw new FileNotFoundException(path);
                return original(ClassFile.of().parse(input.readAllBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    };

    public static boolean hasType(Class<?> type, String descriptor) {
        return !type.isPrimitive() && !type.isArray() && type.getClassLoader() != null
                && !descriptor.isEmpty() && ORIGINAL.get(type).equals(descriptor);
    }

    static List<MethodModel> methods(Class<?> type) throws IOException {
        String path = "/" + type.getName().replace('.', '/') + ".class";
        try (var input = type.getResourceAsStream(path)) {
            if (input == null) throw new FileNotFoundException(path);
            return ClassFile.of().parse(input.readAllBytes()).methods();
        }
    }

    public static List<Instruction> code(MethodModel method) {
        return method.code().orElseThrow().elementList().stream().filter(Instruction.class::isInstance)
                .map(Instruction.class::cast).filter(i -> i.opcode() != Opcode.NOP).toList();
    }

    public static boolean marked(MethodModel method, Role role) {
        return method.code().isPresent() && code(method).stream().anyMatch(op ->
                op instanceof ConstantInstruction c && c.constantValue() instanceof String s
                        && s.contains("." + role.marker) && s.startsWith("com.xuncorp.voxzen.ui."));
    }

    public static MethodModel uniqueBody(ClassLoader loader, Role role, Predicate<MethodModel> test)
            throws ReflectiveOperationException {
        try {
            var models = candidates(source(loader, role), role);
            return SpwHooks.unique(models.stream().flatMap(c -> c.methods().stream())
                    .filter(m -> m.code().isPresent()).toArray(MethodModel[]::new), test, role.name());
        } catch (IOException | UncheckedIOException e) {
            throw new ReflectiveOperationException(role.name(), e);
        }
    }

    public static Method resolve(ClassLoader loader, MethodModel body) throws ReflectiveOperationException {
        var owner = body.parent().orElseThrow().thisClass().asInternalName();
        var method = Members.method(loader, owner, body.methodName().stringValue(), body.methodType().stringValue());
        if (Modifier.isStatic(method.getModifiers()) != Modifier.isStatic(body.flags().flagsMask()))
            throw new NoSuchMethodException(method.toString());
        return method;
    }
}
