package io.github.gaboron.spwhooks;

import java.lang.reflect.Method;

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
    addToPlayNext("com.xuncorp.voxzen.service.PlaybackService", "addToPlayNext", "(Landroidx/compose/ui/\u068f$\u037f;[Lcom/xuncorp/pisces/PiscesMediaItem;)V"),
    selectQueueEntry("com.xuncorp.voxzen.service.PlaybackService", "selectQueueEntry$Voxzen_composeApp", "(Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    moveQueueEntryBefore("com.xuncorp.voxzen.service.PlaybackService", "moveQueueEntryBefore$Voxzen_composeApp", "(Ljava/lang/String;Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    changePlaybackMode("com.xuncorp.voxzen.service.PlaybackController", "changePlaybackMode", "()V"),
    releaseAudioEngine("com.xuncorp.voxzen.service.PlaybackController", "releaseAudioEngine", "()V"),
    stop("com.xuncorp.voxzen.service.PlaybackController", "stop", "()V"),
    changeVolume("com.xuncorp.voxzen.service.PlaybackController", "changeVolume", "(F)V"),
    changeSpeed("com.xuncorp.voxzen.service.PlaybackController", "changeSpeed", "(F)V"),
    changeGain("com.xuncorp.voxzen.service.PlaybackController", "changeGain", "(F)V"),
    changeAutoMixEnabled("com.xuncorp.voxzen.service.PlaybackController", "changeAutoMixEnabled", "(Z)V"),
    changeSingingEnabled("com.xuncorp.voxzen.service.PlaybackController", "changeSingingEnabled$Voxzen_composeApp", "(Z)V"),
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
    playSelection("androidx.compose.ui.\u095c", "\u037f", "(Ljava/util/Set;)Lkotlin/Unit;"),
    openSearch("com.xuncorp.voxzen.ui.component.\u0791", "\u0529", "(Landroidx/compose/runtime/MutableState;)Lkotlin/Unit;"),
    closeSearch("com.xuncorp.voxzen.ui.component.\u0791", "\u0528", "(Landroidx/compose/foundation/text/input/TextFieldState;Landroidx/compose/runtime/MutableState;)Lkotlin/Unit;"),
    upsertTracks("androidx.compose.ui.\u056a", "\u037f", "([Lcom/xuncorp/voxzen/data/entity/Track;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    removeTracks("androidx.compose.ui.\u056a", "\u037f", "(Ljava/util/List;Lcom/xuncorp/voxzen/data/AppDatabase;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    searchTracks("androidx.compose.ui.\u056a", "\u037f", "(Ljava/lang/String;ILkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    upsertPlaylist("androidx.compose.ui.\u0b88", "\u037f", "(Lcom/xuncorp/voxzen/data/entity/Playlist;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    updatePlaylist("androidx.compose.ui.\u0b88", "\u037f", "(Lcom/xuncorp/voxzen/data/entity/PlaylistUpdate;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
    addPlaylistTracks("androidx.compose.ui.\u0b88", "\u037f", "(Ljava/util/List;Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;");

    private final String owner, method, descriptor;

    HostEvent(String owner, String method, String descriptor) {
        this.owner = owner;
        this.method = method;
        this.descriptor = descriptor;
    }

    public Method resolve(ClassLoader loader) throws ReflectiveOperationException {
        return Members.method(loader, owner, method, descriptor);
    }

    public String label() {
        return owner.substring(owner.lastIndexOf('.') + 1) + "." + method;
    }
}
