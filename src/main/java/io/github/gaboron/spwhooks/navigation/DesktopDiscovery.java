package io.github.gaboron.spwhooks.navigation;

import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import static io.github.gaboron.spwhooks.navigation.HostBytecodeIndex.*;

/** Resolves insertion points and native state setters by their contracts and call structure. */
public final class DesktopDiscovery {
    private static final String COMPOSE = "(Landroidx/compose/runtime/Composer;I)V";
    private static final String STACK = "Landroidx/navigation3/runtime/NavBackStack;";
    private static final String ITEM = "Lcom/xuncorp/pisces/PiscesMediaItem;";

    public record Site(Method target, String caller) {}
    public record SidebarTargets(Site list, Method layout) {}
    public record UiTargets(Method entryBuilder, SidebarTargets sidebar,
                            Method navigate, Method collapse, Method back,
                            Field playerState, Method playerExpanded,
                            Field stack, List<Field> locals) {}
    public record NativeStateTargets(List<Method> setters, List<Field> states) {}

    public static Site discoverQueueControl(HostBytecodeIndex index) {
        return playbackControl(index, "PlatformPlaybackQueueControl");
    }

    public static Site discoverModeControl(HostBytecodeIndex index) {
        return playbackControl(index, "PlatformPlaybackModeControl");
    }

    private static Site playbackControl(HostBytecodeIndex index, String name) {
        var marker = "com.xuncorp.voxzen.ui.player.mini." + name + " (PlatformPlaybackControls.desktop.kt:";
        var target = marked(index, marker, name).method();
        if (!target.descriptor().equals("(JLandroidx/compose/runtime/Composer;I)V"))
            throw new IllegalStateException("Native playback control signature is unsupported");
        return site(index, target);
    }

    public static List<Site> discoverPlayerMenu(HostBytecodeIndex index) {
        var target = marked(index, "com.xuncorp.voxzen.ui.player.popup.PlayerMoreMenuFlyout (",
            "player file menu").method();
        var signature = target.type();
        if (signature.parameterCount() != 3 || !signature.parameterType(1).descriptorString().equals("Landroidx/compose/runtime/Composer;")
            || !signature.parameterType(2).descriptorString().equals("I"))
            throw new IllegalStateException("Player menu signature is unsupported");
        var callers = index.methods().stream().filter(b -> !b.method().owner().equals(target.owner())
            && b.calls().contains(target)).map(b -> b.method().owner()).distinct().toList();
        if (callers.isEmpty()) throw new IllegalStateException("Player menu call sites are unavailable");
        return callers.stream().map(caller -> new Site(target, caller)).toList();
    }

    public static UiTargets discoverUi(HostBytecodeIndex index) {
        var bodies = index.methods();
        var content = one(bodies.stream().filter(b -> b.method().descriptor().equals(COMPOSE)
            && b.calls().stream().anyMatch(c -> c.owner().startsWith("androidx/navigation3/ui/")
                && c.descriptor().contains("Landroidx/compose/runtime/Composer;"))).toList(), "navigation content");
        var entryBuilder = one(content.calls().stream().filter(c -> c.descriptor().equals(
            "(Landroidx/navigation3/runtime/EntryProviderScope;)V")).distinct().toList(), "desktop navigation entries");
        var stackRead = one(content.calls().stream().filter(c -> c.descriptor().equals("()" + STACK)).distinct().toList(), "navigation stack getter");
        var navType = index.type(stackRead.owner());
        var stack = one(navType.fields().stream().filter(f -> f.descriptor().equals(STACK)).toList(), "navigation stack");
        var operations = bodies.stream().filter(b -> b.method().owner().equals(navType.name())
            && !Modifier.isStatic(b.flags()) && Modifier.isPublic(b.flags()) && !b.method().name().startsWith("<")
            && b.method().type().returnType().descriptorString().equals("V") && b.fields().contains(stack)).toList();
        var back = one(operations.stream().filter(b -> b.method().descriptor().equals("()V")
            && b.calls().stream().anyMatch(c -> c.owner().equals("kotlin/collections/CollectionsKt") && c.name().equals("removeLastOrNull"))
            && b.calls().stream().noneMatch(c -> c.owner().equals("androidx/navigation3/runtime/NavBackStack") && c.name().equals("add")))
            .toList(), "back action");
        var playerState = one(back.fields().stream().filter(f -> f.owner().equals(navType.name()))
            .filter(f -> back.calls().stream().anyMatch(c -> c.descriptor().equals("()Z")
                && f.descriptor().equals("L" + c.owner() + ";"))).distinct().toList(), "player sheet state");
        var playerExpanded = one(back.calls().stream().filter(c -> c.descriptor().equals("()Z")
            && playerState.descriptor().equals("L" + c.owner() + ";")).distinct().toList(), "player sheet expanded state");
        var navigate = one(operations.stream().filter(b -> b.method().type().parameterCount() == 1
            && b.calls().stream().anyMatch(c -> c.owner().equals("kotlin/jvm/internal/Intrinsics") && c.name().equals("areEqual"))
            && b.calls().stream().anyMatch(c -> c.owner().equals("androidx/navigation3/runtime/NavBackStack") && c.name().equals("add")))
            .map(Body::method).toList(), "navigate action");
        var collapse = one(bodies.stream().filter(b -> b.method().owner().equals(navType.name())
            && b.method().descriptor().equals("()V") && Modifier.isPublic(b.flags()) && !Modifier.isStatic(b.flags())
            && !b.fields().contains(stack)
            && b.fields().stream().anyMatch(f -> f.owner().equals(navType.name() + "$PlayerSheetRequest") && f.name().equals("Collapse"))
            && b.calls().stream().anyMatch(c -> c.owner().equals("kotlinx/coroutines/channels/Channel") && c.name().startsWith("trySend")))
            .map(Body::method).toList(), "collapse action");
        var locals = content.fields().stream().filter(f -> f.owner().equals(content.method().owner())
            && f.descriptor().equals("Landroidx/compose/runtime/ProvidableCompositionLocal;")).distinct().toList();
        if (locals.isEmpty()) throw new IllegalStateException("Navigation composition locals are unavailable");
        return new UiTargets(entryBuilder, discoverSidebar(index),
            navigate, collapse, back.method(), playerState, playerExpanded, stack, locals);
    }

    private static SidebarTargets discoverSidebar(HostBytecodeIndex index) {
        var success = marked(index, "com.xuncorp.voxzen.ui.main.sidebar.Success (");
        var list = one(success.calls().stream().filter(call ->
            call.owner().equals("androidx/compose/foundation/lazy/LazyDslKt") && call.name().equals("LazyColumn"))
            .distinct().toList(), "sidebar lazy list");
        var calls = index.methods().stream().filter(body -> body.method().owner().equals(success.method().owner()))
            .flatMap(body -> body.calls().stream()).filter(list::equals).count();
        if (calls != 1) throw new IllegalStateException("Sidebar lazy list call site is ambiguous");
        var layout = marked(index, "com.xuncorp.voxzen.ui.main.sidebar.SidebarItemLayout (").method();
        var signature = layout.type();
        if (signature.parameterCount() != 11 || !signature.parameterType(0).descriptorString().equals("Ljava/lang/String;") ||
            !signature.parameterType(7).descriptorString().equals("Lkotlin/jvm/functions/Function3;"))
            throw new IllegalStateException("Sidebar item layout signature is unsupported");
        return new SidebarTargets(new Site(list, success.method().owner()), layout);
    }

    private static Body marked(HostBytecodeIndex index, String marker) {
        return marked(index, marker, marker);
    }

    private static Body marked(HostBytecodeIndex index, String marker, String role) {
        return one(index.methods().stream().filter(body -> {
            var strings = body.strings();
            for (int i = 0; i < strings.size(); i++) {
                if (strings.get(i).startsWith(marker)) return true;
            }
            return false;
        }).toList(), role);
    }

    // The concrete Pisces state and progress names are obfuscated. The monitor's
    // StateFlow signatures identify the exact types used by this host build.
    private static String setter(Class<?> monitor, String getter) throws NoSuchMethodException {
        var result = monitor.getMethod(getter).getGenericReturnType();
        if (!(result instanceof ParameterizedType flow) || flow.getActualTypeArguments().length != 1
                || !(flow.getActualTypeArguments()[0] instanceof Class<?> value)) {
            throw new IllegalStateException("Unsupported playback monitor signature: " + getter);
        }
        return "(" + value.descriptorString() + ")V";
    }

    public static NativeStateTargets discoverState(HostBytecodeIndex index, ClassLoader loader)
            throws ReflectiveOperationException {
        var monitor = Class.forName("com.xuncorp.voxzen.service.PlaybackMonitor", false, loader);
        var state = setter(monitor, "getPlayerState");
        var progress = setter(monitor, "getProgress");
        // Collect candidates first so setters declared before the item setter are included.
        var candidates = new LinkedHashMap<String, List<Body>>();
        for (var body : index.methods()) {
            if (Modifier.isStatic(body.flags()) && body.method().descriptor().equals("(" + ITEM + ")V")) {
                candidates.computeIfAbsent(body.method().owner(), ignored -> new ArrayList<>());
            }
        }
        for (var body : index.methods()) {
            if (!Modifier.isStatic(body.flags())) continue;
            var methods = candidates.get(body.method().owner());
            if (methods != null) methods.add(body);
        }
        var owners = candidates.entrySet().stream().filter(entry -> hasSetter(entry.getValue(), state)
                && hasSetter(entry.getValue(), progress) && hasSetter(entry.getValue(), "(Z)V"))
            .map(entry -> entry.getKey())
            .toList();
        var owner = one(owners, "native playback state store");
        var methods = candidates.get(owner);
        var setters = List.of("(" + ITEM + ")V", state, progress, "(Z)V", "([B)V")
            .stream().map(descriptor -> one(methods.stream().filter(b -> b.method().descriptor().equals(descriptor))
                .toList(), "native setter " + descriptor))
            .toList();
        var fields = setters.stream().map(b -> one(b.fields().stream().filter(f -> f.owner().equals(owner)
            && f.descriptor().equals("Lkotlinx/coroutines/flow/MutableStateFlow;")).distinct().toList(), "native flow"))
            .toList();
        return new NativeStateTargets(setters.stream().map(Body::method).toList(), fields);
    }

    private static boolean hasSetter(List<Body> methods, String descriptor) {
        return methods.stream().filter(b -> b.method().descriptor().equals(descriptor)).count() == 1;
    }

    private static Site site(HostBytecodeIndex index, Method target) {
        var callers = index.methods().stream().filter(b -> !b.method().owner().equals(target.owner())
            && b.method().descriptor().contains("Landroidx/compose/runtime/Composer;") && b.calls().contains(target))
            .map(b -> b.method().owner()).distinct().toList();
        var caller = one(callers, "UI caller");
        var count = index.methods().stream().filter(b -> b.method().owner().equals(caller))
            .flatMap(b -> b.calls().stream()).filter(target::equals).count();
        if (count != 1) throw new IllegalStateException("UI call site is ambiguous");
        return new Site(target, caller);
    }

    private static <T> T one(List<T> matches, String role) {
        if (matches.size() != 1) throw new IllegalStateException(role + ": expected one match, found " + matches.size());
        return matches.getFirst();
    }
}
