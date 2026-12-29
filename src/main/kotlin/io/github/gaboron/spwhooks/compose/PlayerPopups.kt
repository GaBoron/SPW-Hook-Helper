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

data class LyricsSubmenu(
    val method: Method,
    val scopeIndex: Int,
    val copyEnabledIndex: Int,
) {
    companion object {
        private const val NAVIGATOR = "com.xuncorp.voxzen.ui.navigation.Navigator"
        private const val MENU_SCOPE = "com.moriafly.salt.ui.popup.PopupMenuScope"

        fun resolve(host: Class<*> = WorkshopApi::class.java): LyricsSubmenu =
            with(DesktopUi(host, "player.popup")) {
                val menu = marked("PlayerMoreMenuFlyout")
                val methods = menu.target().declaringClass.declaredMethods
                val matches = methods.mapNotNull { candidate ->
                    if (candidate.returnType != Unit::class.java) return@mapNotNull null
                    val params = candidate.parameterTypes
                    when {
                        params.size == 3 &&
                            params[0] == Function0::class.java &&
                            params[1] == Boolean::class.java &&
                            params[2].name == MENU_SCOPE ->
                            LyricsSubmenu(candidate, scopeIndex = 2, copyEnabledIndex = 1)
                        params.size == 6 &&
                            params[0] == Boolean::class.java &&
                            params[1] == Boolean::class.java &&
                            params[2] == Boolean::class.java &&
                            params[3].name == NAVIGATOR &&
                            params[4] == Function1::class.java &&
                            params[5].name == MENU_SCOPE ->
                            LyricsSubmenu(candidate, scopeIndex = 5, copyEnabledIndex = 2)
                        else -> null
                    }
                }
                matches.single()
            }
    }
}

// The native submenu captures the SPL action and its enabled flag. Append to its
// scope after SPW has added the original item, leaving the rest of the flyout intact.
fun lyricsSubmenu(): Method = LyricsSubmenu.resolve().method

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
