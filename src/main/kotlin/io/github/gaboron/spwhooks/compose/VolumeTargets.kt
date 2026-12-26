package io.github.gaboron.spwhooks.compose

import androidx.compose.runtime.*
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class VolumeTargets(val site: Site, val devices: Method) {
    companion object {
        fun resolve(host: Class<*>): VolumeTargets {
            // Scope the replacement to the popup's content lambda. The audio
            // settings screen calls the same VolumeItem and already has the picker.
            val caller = with(DesktopUi(host, "player.popup")) {
                marked("VolumePopup").calls().single {
                    it.type().equalsString("()Lkotlin/jvm/functions/Function3;")
                }.owner().asInternalName().replace('/', '.')
            }
            return with(DesktopUi(host, "screen.audioengine")) {
                fun item(name: String) = marked(name).target().also {
                    check(Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE)
                    check(it.parameterTypes.toList() == listOf(Composer::class.java, Int::class.java))
                }
                VolumeTargets(Site(item("VolumeItem"), caller), item("DevicesItem"))
            }
        }
    }
}

open class PopupGlass(private val loader: ClassLoader) {
    private fun type(name: String) = loader.loadClass("com.moriafly.salt.ui.$name")
    private fun Class<*>.field(name: String) = getDeclaredField(name).apply { isAccessible = true }
    private fun Class<*>.getter(name: String) = getDeclaredMethod(name).apply { isAccessible = true }

    protected val backdrop = type("popup.PopupMenuBackdropKt").getMethod("getLocalPopupBackdrop")
        .invoke(null) as CompositionLocal<*>
    protected val children = type("popup.PopupMenuPanelKt").field("LocalMenuChildCutoutSource")
        .get(null) as CompositionLocal<*>
    protected val source = type("popup.PopupBackdrop").field("source")
    protected val surfaces = type("material.GlassSource").field("surfaces")
    protected val properties = type("material.GlassSource\$GlassSurface").getter("getProperties")
    protected val density = type("material.GlassSource\$SurfaceElement").getter("getDensity")
}
