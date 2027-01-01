@file:OptIn(com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class, com.moriafly.salt.ui.UnstableSaltUiApi::class)

package io.github.gaboron.spwhooks.compose

import io.github.gaboron.spwhooks.SpwHooks
import androidx.compose.runtime.MutableFloatState
import kotlinx.coroutines.flow.StateFlow
import com.xuncorp.spw.workshop.api.WorkshopApi
import com.moriafly.salt.ui.BottomSheetState
import com.moriafly.salt.ui.popup.PopupMenuScope
import java.lang.reflect.Method

open class QueuePopup {
    protected val desktop = DesktopUi(WorkshopApi::class.java, "player.queue")
    val site = Site(
        with(desktop) { marked("PlaybackQueuePopup").target() },
        with(DesktopUi(WorkshopApi::class.java, "player.mini")) { marked("QueueControl").target().declaringClass.name }
    )
    protected val position = with(desktop) {
        marked("PlaybackQueuePopup").calls().singleOrNull {
            it.type().stringValue().endsWith(")Landroidx/compose/ui/window/PopupPositionProvider;")
        }?.target()
    }
    protected val nativeContent = with(desktop) { marked("PlaybackQueuePopupContent").target() }
    protected val row = with(desktop) { marked("PlaybackQueueItem").target() }
    protected val clear = with(desktop) {
        methods.single { method -> method.calls().any { it.name().equalsString("clearPlaybackQueue") } }.target()
    }
    protected val hooks = SpwHooks(WorkshopApi::class.java.classLoader)
    protected val controller = hooks.resolve(SpwHooks.PLAYBACK)
    protected val getQueue = hooks.resolve(SpwHooks.QUEUE_FLOW)
    protected val play = controller.getMethod("playMusicAt", Int::class.java, Boolean::class.java)
    protected val player by lazy { controller.getField("INSTANCE").get(null) }
    protected val queue by lazy { getQueue.invoke(player) as StateFlow<*> }
    protected val layout = hooks.resolve(SpwHooks.QUEUE)
}

open class ProgressTargets {
    val site = with(DesktopUi(WorkshopApi::class.java, "player.mini")) {
        Site(marked("MiniTimeSeekbar").target(), marked("MiniPlayer").owner().replace('/', '.'))
    }

    // MiniSeekBar reports a fraction to the parent for drawing. The parent has
    // one such setter, separate from the hover preview and the actual seek.
    val setter = site.method.declaringClass.declaredMethods.single {
        it.parameterTypes.toList() == listOf(MutableFloatState::class.java, Float::class.java) &&
            it.returnType == Unit::class.java
    }
}

// The native submenu captures the plain, translated and SPL enabled flags plus the action callback.
// Append to its scope after SPW has added the original items, leaving the rest of the flyout intact.
fun lyricsSubmenu(host: Class<*> = WorkshopApi::class.java): Method =
    with(DesktopUi(host, "player.popup")) {
        val menu = marked("PlayerMoreMenuFlyout")
        menu.target().declaringClass.declaredMethods.single { candidate ->
            val params = candidate.parameterTypes
            candidate.returnType == Unit::class.java &&
                params.size == 6 &&
                params[0] == Boolean::class.java &&
                params[1] == Boolean::class.java &&
                params[2] == Boolean::class.java &&
                params[3].name == "com.xuncorp.voxzen.ui.navigation.Navigator" &&
                params[4] == Function1::class.java &&
                params[5].name == "com.moriafly.salt.ui.popup.PopupMenuScope"
        }
    }

// Observe the host sheet, including when another plugin supplies the page content.
fun playerSheetSite(): Site = with(DesktopUi(WorkshopApi::class.java)) {
    val player = marked("surface.PlayerBottomSheet")
    val scaffold = player.calls().single {
        it.owner().asInternalName() == "com/moriafly/salt/ui/BottomSheetScaffoldKt" &&
            it.name().stringValue().startsWith("BottomSheetScaffold-")
    }.target()
    check(scaffold.parameterTypes.getOrNull(2) == BottomSheetState::class.java)
    Site(scaffold, player.owner().replace('/', '.'))
}
