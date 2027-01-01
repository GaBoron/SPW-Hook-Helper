package io.github.gaboron.spwhooks;

import java.lang.classfile.*;
import java.lang.classfile.instruction.*;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.reflect.*;
import static io.github.gaboron.spwhooks.HostSymbols.*;

/** Command and mutation entry points. Enum identities survive JVM symbol changes. */
public enum HostEvent {
    play("com.xuncorp.voxzen.service.PlaybackService", "play", "()V"),
    pause("com.xuncorp.voxzen.service.PlaybackService", "pause", "()V"),
    next("com.xuncorp.voxzen.service.PlaybackService", "next", "()V"),
    previous("com.xuncorp.voxzen.service.PlaybackService", "previous", "()V"),
    prepare("com.xuncorp.voxzen.service.PlaybackService", "prepare", "()V"),
    clearPlaybackQueue("com.xuncorp.voxzen.service.PlaybackService", "clearPlaybackQueue", "()V"),
    playMusicAt("com.xuncorp.voxzen.service.PlaybackService", "playMusicAt", "(IZ)V"),
    moveMediaItem("com.xuncorp.voxzen.service.PlaybackService", "moveMediaItem", "(II)V"),
    setPlaybackQueue("com.xuncorp.voxzen.service.PlaybackService", "setPlaybackQueue", "(Ljava/util/List;I)V"),
    addToPlay("com.xuncorp.voxzen.service.PlaybackService", "addToPlay", "(Lcom/xuncorp/pisces/PiscesMediaItem;)V"),
    removeMediaItems("com.xuncorp.voxzen.service.PlaybackService", "removeMediaItems", "([Lcom/xuncorp/pisces/PiscesMediaItem;)V"),
    addToPlayNext(SpwHooks.SERVICE, "addToPlayNext", null),
    selectQueueEntry("com.xuncorp.voxzen.service.PlaybackService", "selectQueueEntry", "(Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    moveQueueEntryBefore("com.xuncorp.voxzen.service.PlaybackService", "moveQueueEntryBefore", "(Ljava/lang/String;Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    changePlaybackMode("com.xuncorp.voxzen.service.PlaybackController", "changePlaybackMode", "()V"),
    releaseAudioEngine("com.xuncorp.voxzen.service.PlaybackController", "releaseAudioEngine", "()V"),
    stop("com.xuncorp.voxzen.service.PlaybackController", "stop", "()V"),
    changeVolume("com.xuncorp.voxzen.service.PlaybackController", "changeVolume", "(F)V"),
    changeSpeed("com.xuncorp.voxzen.service.PlaybackController", "changeSpeed", "(F)V"),
    changeGain("com.xuncorp.voxzen.service.PlaybackController", "changeGain", "(F)V"),
    changeAutoMixEnabled("com.xuncorp.voxzen.service.PlaybackController", "changeAutoMixEnabled", "(Z)V"),
    changeSingingEnabled("com.xuncorp.voxzen.service.PlaybackController", "changeSingingEnabled", "(Z)V"),
    changeDevice("com.xuncorp.voxzen.service.PlaybackController", "changeDevice", "(Ljava/lang/String;)V"),
    updatePlaybackScreenLyricsVisible("com.xuncorp.voxzen.util.AppConfig", "updatePlaybackScreenLyricsVisible", "(Z)V"),
    setDesktopLyrics("com.xuncorp.voxzen.util.AppConfig", "setDesktopLyrics", "(Z)V"),
    updateMainWindowVisible("com.xuncorp.voxzen.util.AppConfig", "updateMainWindowVisible", "(Z)V"),
    navigate("com.xuncorp.voxzen.ui.navigation.Navigator", "navigate", "(Lcom/xuncorp/voxzen/ui/navigation/ScreenRoute;)V"),
    replace("com.xuncorp.voxzen.ui.navigation.Navigator", "replace", "(Lcom/xuncorp/voxzen/ui/navigation/ScreenRoute;)V"),
    back("com.xuncorp.voxzen.ui.navigation.Navigator", "back", "()V"),
    forward("com.xuncorp.voxzen.ui.navigation.Navigator", "forward", "()V"),
    expandPlayer("com.xuncorp.voxzen.ui.navigation.Navigator", "expandPlayer", "()V"),
    collapsePlayer("com.xuncorp.voxzen.ui.navigation.Navigator", "collapsePlayer", "()V"),
    playSelection(Role.SELECTION, "(Ljava/util/Set;)Lkotlin/Unit;"),
    openSearch(Role.SEARCH, "(Landroidx/compose/runtime/MutableState;)Lkotlin/Unit;"),
    closeSearch(Role.SEARCH, "(Landroidx/compose/foundation/text/input/TextFieldState;Landroidx/compose/runtime/MutableState;)Lkotlin/Unit;"),
    upsertTracks(Role.TRACK, "([Lcom/xuncorp/voxzen/data/entity/Track;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    removeTracks(Role.TRACK, "(Ljava/util/List;Lcom/xuncorp/voxzen/data/AppDatabase;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    searchTracks(Role.TRACK, "(Ljava/lang/String;ILkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    upsertPlaylist(Role.PLAYLIST, "(Lcom/xuncorp/voxzen/data/entity/Playlist;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    updatePlaylist(Role.PLAYLIST, "(Lcom/xuncorp/voxzen/data/entity/PlaylistUpdate;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    addPlaylistTracks(Role.PLAYLIST, "(Ljava/util/List;Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;");

    private final Role role;
    HostEvent(Role role, String descriptor) {
        this.role = role;
        this.descriptor = descriptor;
        owner = method = null;
    }

    private final String owner, method, descriptor;

    HostEvent(String owner, String method, String descriptor) {
        role = null;
        this.owner = owner;
        this.method = method;
        this.descriptor = descriptor;
    }

    public Method resolve(ClassLoader loader) throws ReflectiveOperationException {
        if (role == Role.SEARCH || role == Role.SELECTION) return callback(loader);
        if (role != null) {
            var repository = original(loader, role);
            var match = SpwHooks.unique(repository.getDeclaredMethods(), m ->
                    !Modifier.isStatic(m.getModifiers()) && !m.isSynthetic()
                    && Members.descriptor(m).equals(descriptor)
                    && (this != upsertPlaylist || checksIdentity(repository, m)), name());
            if (!match.trySetAccessible()) throw new IllegalAccessException(match.toString());
            return match;
        }
        if (this == addToPlayNext) return insertion(loader.loadClass(owner));
        if (this == selectQueueEntry || this == moveQueueEntryBefore || this == changeSingingEnabled) {
            var signature = java.lang.invoke.MethodType.fromMethodDescriptorString(descriptor, loader);
            return Members.internal(loader.loadClass(owner), method, signature.returnType(), signature.parameterArray());
        }
        var resolved = Members.method(loader, owner, method, descriptor);
        if (Modifier.isStatic(resolved.getModifiers())) throw new NoSuchMethodException(label());
        return resolved;
    }

    public static Method insertion(Class<?> type) throws ReflectiveOperationException {
        return SpwHooks.unique(type.getDeclaredMethods(), m -> m.getName().equals("addToPlayNext")
                && Modifier.isPublic(m.getModifiers()) && !Modifier.isStatic(m.getModifiers())
                && m.getReturnType() == void.class && m.getParameterCount() == 2
                && m.getParameterTypes()[0].isEnum()
                && hasType(m.getParameterTypes()[0], "Lcom/xuncorp/spc/core/queue/PlaybackQueue$AddPosition;")
                && m.getParameterTypes()[1].getName().equals("[L" + SpwHooks.MEDIA + ";"), "queue insertion");
    }

    // Distinguish the command identity check from the same-signature merge writer.
    private boolean checksIdentity(Class<?> type, Method target) {
        try {
            return HostSymbols.methods(type).stream().anyMatch(m -> m.methodName().equalsString(target.getName())
                    && m.methodType().equalsString(descriptor)
                    && calls(m, "com/xuncorp/voxzen/data/entity/Playlist", "getId", "()Ljava/lang/String;")
                    && calls(m, "com/xuncorp/voxzen/data/entity/Playlist", "getSyncId", "()Ljava/lang/String;"));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static boolean calls(MethodModel m, String owner, String name, String desc) {
        return code(m).stream().anyMatch(op -> op instanceof InvokeInstruction call
                && call.owner().asInternalName().equals(owner) && call.name().equalsString(name)
                && call.type().equalsString(desc));
    }

    private Method callback(ClassLoader loader) throws ReflectiveOperationException {
        if (role == Role.SEARCH) return searchCallback(loader);
        var body = uniqueBody(loader, role, m -> {
            if (!Modifier.isStatic(m.flags().flagsMask()) || !m.methodType().equalsString(descriptor)) return false;
            var model = m.parent().orElseThrow();
            if (model.methods().stream().noneMatch(other -> marked(other, role))) return false;
            var controller = SpwHooks.CONTROLLER.replace('.', '/');
            return calls(m, controller, "setPlaybackQueue", "(Ljava/util/List;I)V")
                    && calls(m, controller, "play", "()V");
        });
        return HostSymbols.resolve(loader, body);
    }

    // Animated content has identical toggle lambdas. Only bind through the registered effect callback.
    private Method searchCallback(ClassLoader loader) throws ReflectiveOperationException {
        try {
            var models = HostSymbols.candidates(loader.loadClass(SpwHooks.CONTROLLER), Role.SEARCH).stream()
                    .filter(c -> c.methods().stream().anyMatch(m -> marked(m, Role.SEARCH)))
                    .toList();
            var model = SpwHooks.unique(models.toArray(ClassModel[]::new), c -> true, Role.SEARCH.name());
            var internal = model.thisClass().asInternalName();
            var handles = model.methods().stream()
                    .filter(m -> m.code().isPresent() && m.methodType().stringValue()
                            .endsWith("Landroidx/compose/runtime/DisposableEffectScope;)Landroidx/compose/runtime/DisposableEffectResult;"))
                    .flatMap(m -> code(m).stream())
                    .filter(InvokeDynamicInstruction.class::isInstance)
                    .map(InvokeDynamicInstruction.class::cast)
                    .flatMap(i -> i.bootstrapArgs().stream())
                    .filter(DirectMethodHandleDesc.class::isInstance)
                    .map(DirectMethodHandleDesc.class::cast)
                    .filter(h -> h.owner().descriptorString().equals("L" + internal + ";")
                            && h.lookupDescriptor().endsWith(")Lkotlin/Unit;"))
                    .toList();
            var matches = new java.util.ArrayList<MethodModel>();
            for (var handle : handles) {
                var cb = model.methods().stream()
                        .filter(m -> Modifier.isStatic(m.flags().flagsMask()) && m.code().isPresent()
                                && m.methodName().equalsString(handle.methodName())
                                && m.methodType().equalsString(handle.lookupDescriptor()))
                        .findFirst().orElse(null);
                if (cb == null) continue;
                if (cb.methodType().equalsString(descriptor) && writesFlag(cb, internal,
                        "(Landroidx/compose/runtime/MutableState;Z)V", Opcode.INVOKESTATIC)) {
                    matches.add(cb);
                    continue;
                }
                var delegated = resolveSearchStateMethod(loader, cb);
                if (delegated != null) matches.add(delegated);
            }
            return HostSymbols.resolve(loader, SpwHooks.unique(matches.toArray(MethodModel[]::new), m -> true, Role.SEARCH.name()));
        } catch (java.io.IOException | java.io.UncheckedIOException e) {
            throw new ReflectiveOperationException(Role.SEARCH.name(), e);
        }
    }

    private MethodModel resolveSearchStateMethod(ClassLoader loader, MethodModel callback)
            throws ReflectiveOperationException, java.io.IOException {
        var desc = callback.methodType().stringValue();
        String suffix = this == openSearch ? ";)Lkotlin/Unit;"
                : ";Landroidx/compose/foundation/text/input/TextFieldState;)Lkotlin/Unit;";
        if (!desc.startsWith("(L") || !desc.endsWith(suffix)) return null;
        String stateOwner = desc.substring(2, desc.length() - suffix.length());
        if (stateOwner.isEmpty() || stateOwner.indexOf(';') >= 0
                || stateOwner.equals("androidx/compose/runtime/MutableState")) return null;
        String expectedTargetDesc = this == openSearch ? "()V"
                : "(Landroidx/compose/foundation/text/input/TextFieldState;)V";
        var calls = code(callback).stream()
                .filter(InvokeInstruction.class::isInstance).map(InvokeInstruction.class::cast)
                .filter(c -> c.opcode() == Opcode.INVOKEVIRTUAL && c.owner().asInternalName().equals(stateOwner)
                        && c.type().equalsString(expectedTargetDesc))
                .toList();
        if (calls.size() != 1) return null;
        var call = calls.getFirst();
        var stateMethods = HostSymbols.methods(loader.loadClass(stateOwner.replace('/', '.')));
        var target = stateMethods.stream()
                .filter(m -> !Modifier.isStatic(m.flags().flagsMask()) && m.code().isPresent()
                        && m.methodName().equalsString(call.name().stringValue())
                        && m.methodType().equalsString(expectedTargetDesc))
                .findFirst().orElse(null);
        if (target == null) return null;
        var setter = singleFlagWrite(target, stateOwner, "(Z)V", Opcode.INVOKESPECIAL, Opcode.INVOKEVIRTUAL);
        if (setter == null) return null;
        boolean updatesMutableState = stateMethods.stream().anyMatch(m -> m.code().isPresent()
                && m.methodName().equalsString(setter.name().stringValue())
                && m.methodType().equalsString("(Z)V")
                && calls(m, "androidx/compose/runtime/MutableState", "setValue", "(Ljava/lang/Object;)V"));
        return updatesMutableState ? target : null;
    }

    private boolean writesFlag(MethodModel method, String owner, String setterDesc, Opcode... opcodes) {
        return singleFlagWrite(method, owner, setterDesc, opcodes) != null;
    }

    private InvokeInstruction singleFlagWrite(MethodModel method, String owner, String setterDesc, Opcode... opcodes) {
        var allowed = java.util.Set.of(opcodes);
        var expected = this == openSearch ? Opcode.ICONST_1 : Opcode.ICONST_0;
        var ops = code(method);
        InvokeInstruction match = null;
        for (int i = 1; i < ops.size(); i++) {
            if (ops.get(i) instanceof InvokeInstruction call && allowed.contains(call.opcode())
                    && call.owner().asInternalName().equals(owner)
                    && call.type().equalsString(setterDesc)) {
                if (ops.get(i - 1).opcode() != expected || match != null) return null;
                match = call;
            }
        }
        return match;
    }

    public String label() {
        return role != null ? role.name() + "." + name() : owner.substring(owner.lastIndexOf('.') + 1) + "." + method;
    }
}
