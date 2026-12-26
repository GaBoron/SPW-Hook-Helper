package io.github.gaboron.spwhooks;

import java.lang.classfile.*;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.AccessFlag;
import java.net.JarURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;

import static io.github.gaboron.spwhooks.SpwHooks.Point;

/** Resolve targets without initializing Compose or registering hooks. */
public final class DesktopHooks {
    private DesktopHooks() {}

    public record Site(Method target, Class<?> caller) {}
    private static final String NAV = SpwHooks.NAVIGATION.replace('.', '/');
    private static final String SIGNATURE = "(Landroidx/compose/runtime/Composer;I)V";
    private static final String SCOPE = "com/moriafly/salt/ui/popup/PopupMenuScope";

    private static final String NAVIGATION_POINT = "desktop.navigation";
    private static final String PLAYER_MENU_POINT = "desktop.playerMenu";
    private record MethodRef(String owner, String name, String descriptor) {}
    private static final HookPointCache.Codec<MethodRef> METHOD_REF_CODEC = new HookPointCache.Codec<>() {
        @Override
        public void encode(MethodRef value, Map<String, String> out) {
            out.put("owner", value.owner());
            out.put("name", value.name());
            out.put("descriptor", value.descriptor());
        }

        @Override
        public MethodRef decode(Map<String, String> in) {
            return new MethodRef(
                    HookPointCache.requireValue(in, "owner"),
                    HookPointCache.requireValue(in, "name"),
                    HookPointCache.requireValue(in, "descriptor"));
        }
    };

    public static final Point<Site> NAVIGATION = new Point<>("desktop.navigation", host -> {
        var loader = host.loader();
        var method = method(loader, SpwHooks.NAVIGATION, "AppNavigation", SIGNATURE);
        var cache = host.cache();
        var identity = cache.identityOf(method.getDeclaringClass());
        if (identity != null) {
            var cached = cache.read(identity, NAVIGATION_POINT, METHOD_REF_CODEC);
            if (cached != null) {
                try {
                    return new Site(method, loader.loadClass(cached.owner()));
                } catch (ClassNotFoundException | LinkageError ignored) {
                    cache.invalidate(NAVIGATION_POINT);
                }
            }
        }
        var caller = locate(loader, "\u090e", NAV, candidate -> calls(candidate).stream()
                .anyMatch(call -> call.opcode() == Opcode.INVOKESTATIC && call.owner().asInternalName().equals(NAV)
                        && call.name().equalsString("AppNavigation") && call.type().equalsString(SIGNATURE)));
        String callerOwner = owner(caller);
        if (identity != null) {
            cache.write(identity, NAVIGATION_POINT, METHOD_REF_CODEC,
                    new MethodRef(callerOwner, caller.methodName().stringValue(), caller.methodType().stringValue()));
        }
        return new Site(method, loader.loadClass(callerOwner));
    });

    public static final Point<Method> PLAYER_MENU = new Point<>("desktop.playerMenu", host -> {
        var loader = host.loader();
        var cache = host.cache();
        var identity = hostIdentity(loader, cache);
        if (identity != null) {
            var cached = cache.read(identity, PLAYER_MENU_POINT, METHOD_REF_CODEC);
            if (cached != null) {
                try {
                    return method(loader, cached.owner(), cached.name(), cached.descriptor());
                } catch (Exception | LinkageError ignored) {
                    cache.invalidate(PLAYER_MENU_POINT);
                }
            }
        }
        var builder = locate(loader, "\u0169", SCOPE, candidate -> {
            if (!candidate.flags().has(AccessFlag.STATIC)
                    || !candidate.methodType().stringValue().endsWith("L" + SCOPE + ";)Lkotlin/Unit;")) return false;
            var calls = calls(candidate);
            return calls.stream().anyMatch(c -> c.owner().asInternalName().equals("com/xuncorp/voxzen/util/AppConfig")
                    && c.name().equalsString("getDesktopLyrics") && c.type().equalsString("()Z"))
                    && calls.stream().anyMatch(c -> c.owner().asInternalName().equals(SCOPE)
                    && c.name().equalsString("item$default"));
        });
        String builderOwner = owner(builder);
        String builderName = builder.methodName().stringValue();
        String builderDesc = builder.methodType().stringValue();
        var resolved = method(loader, builderOwner, builderName, builderDesc);
        if (identity != null) {
            cache.write(identity, PLAYER_MENU_POINT, METHOD_REF_CODEC, new MethodRef(builderOwner, builderName, builderDesc));
        }
        return resolved;
    });

    private static HookPointCache.HostIdentity hostIdentity(ClassLoader loader, HookPointCache cache) {
        if (!cache.isEnabled()) return null;
        try {
            return cache.identityOf(loader.loadClass(SpwHooks.NAVIGATION));
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    private static List<InvokeInstruction> calls(MethodModel method) {
        return method.code().stream().flatMap(code -> code.elementList().stream())
                .filter(InvokeInstruction.class::isInstance).map(InvokeInstruction.class::cast).toList();
    }

    private static String owner(MethodModel method) {
        return method.parent().orElseThrow().thisClass().asInternalName().replace('/', '.');
    }

    private static Method method(ClassLoader loader, String owner, String name, String descriptor) throws Exception {
        var signature = MethodType.fromMethodDescriptorString(descriptor, loader);
        var method = loader.loadClass(owner).getDeclaredMethod(name, signature.parameterArray());
        if (method.getReturnType() != signature.returnType() || !method.trySetAccessible())
            throw new NoSuchMethodException(owner + "." + name + descriptor);
        return method;
    }

    // Validate the known owner first. On relocation scan only top-level desktop classes, never load candidates.
    static MethodModel locate(ClassLoader loader, String hint, String marker, Predicate<MethodModel> test)
            throws Exception {
        String prefix = "androidx/compose/ui/";
        var parser = ClassFile.of();
        try (var stream = loader.getResourceAsStream(prefix + hint + ".class")) {
            if (stream != null) {
                var hits = parser.parse(stream.readAllBytes()).methods().stream().filter(test).toList();
                if (hits.size() == 1) return hits.getFirst();
            }
        }
        var resource = Objects.requireNonNull(loader.getResource(NAV + ".class"));
        var connection = (JarURLConnection) resource.openConnection();
        connection.setUseCaches(false);
        var hits = new ArrayList<MethodModel>();
        try (var jar = connection.getJarFile()) {
            for (var entry : Collections.list(jar.entries())) {
                String path = entry.getName();
                if (!path.startsWith(prefix) || path.lastIndexOf('/') != prefix.length() - 1
                        || path.contains("$") || !path.endsWith(".class")) continue;
                try (var stream = jar.getInputStream(entry)) {
                    var bytes = stream.readAllBytes();
                    if (new String(bytes, StandardCharsets.ISO_8859_1).contains(marker))
                        parser.parse(bytes).methods().stream().filter(test).forEach(hits::add);
                }
            }
        }
        if (hits.size() != 1) throw new NoSuchMethodException(marker + " matches: " + hits.size());
        return hits.getFirst();
    }
}
