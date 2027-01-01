package io.github.gaboron.spwhooks;

import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.AccessFlag;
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

    private static final String NAVIGATION_POINT = "desktop.navigation.structure";
    private static final String PLAYER_MENU_POINT = "desktop.playerMenu.structure";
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
        var method = Members.method(loader, SpwHooks.NAVIGATION, "AppNavigation", SIGNATURE);
        if (!Modifier.isStatic(method.getModifiers())) throw new NoSuchMethodException("AppNavigation");
        var cache = host.cache();
        var identity = cache.identityOf(method.getDeclaringClass());
        if (identity != null) {
            var cached = cache.read(identity, NAVIGATION_POINT, METHOD_REF_CODEC);
            if (cached != null) {
                try {
                    validate(loader, cached, DesktopHooks::navigation);
                    return new Site(method, loader.loadClass(cached.owner()));
                } catch (Exception | LinkageError ignored) {
                    cache.invalidate(NAVIGATION_POINT);
                }
            }
        }
        var caller = locate(loader, HostSymbols.Role.NAV, DesktopHooks::navigation);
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
                    validate(loader, cached, DesktopHooks::menu);
                    return Members.method(loader, cached.owner(), cached.name(), cached.descriptor());
                } catch (Exception | LinkageError ignored) {
                    cache.invalidate(PLAYER_MENU_POINT);
                }
            }
        }
        var builder = locate(loader, HostSymbols.Role.MENU, DesktopHooks::menu);
        String builderOwner = owner(builder);
        String builderName = builder.methodName().stringValue();
        String builderDesc = builder.methodType().stringValue();
        var resolved = Members.method(loader, builderOwner, builderName, builderDesc);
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

    private static boolean navigation(MethodModel candidate) {
        return !owner(candidate).equals(SpwHooks.NAVIGATION) && calls(candidate).stream()
                .anyMatch(call -> call.opcode() == Opcode.INVOKESTATIC && call.owner().asInternalName().equals(NAV)
                        && call.name().equalsString("AppNavigation") && call.type().equalsString(SIGNATURE));
    }

    private static boolean menu(MethodModel candidate) {
        if (!candidate.flags().has(AccessFlag.STATIC)
                || !candidate.methodType().stringValue().endsWith("L" + SCOPE + ";)Lkotlin/Unit;")) return false;
        var calls = calls(candidate);
        return calls.stream().anyMatch(c -> c.owner().asInternalName().equals("com/xuncorp/voxzen/util/AppConfig")
                && c.name().equalsString("getDesktopLyrics") && c.type().equalsString("()Z"))
                && calls.stream().anyMatch(c -> c.owner().asInternalName().equals(SCOPE)
                && c.name().equalsString("item$default"));
    }

    private static void validate(ClassLoader loader, MethodRef cached, Predicate<MethodModel> test) throws Exception {
        var methods = HostSymbols.methods(loader.loadClass(cached.owner()));
        SpwHooks.unique(methods.toArray(MethodModel[]::new), m -> m.methodName().equalsString(cached.name())
                && m.methodType().equalsString(cached.descriptor()) && test.test(m), cached.owner());
    }

    private static MethodModel locate(ClassLoader loader, HostSymbols.Role role, Predicate<MethodModel> test)
            throws Exception {
        var candidates = HostSymbols.candidates(loader.loadClass(SpwHooks.NAVIGATION), role);
        return SpwHooks.unique(candidates.stream().flatMap(c -> c.methods().stream())
                .toArray(MethodModel[]::new), test, role.name());
    }
}
