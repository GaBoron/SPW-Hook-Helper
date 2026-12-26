package io.github.gaboron.spwhooks.compose

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import java.lang.invoke.MethodType
import java.lang.reflect.Method

class PlayerBarTargets private constructor(
    val site: Site,
    val navigator: CompositionLocal<Any>,
    val sheet: Method,
    val toggle: Method,
    val capsule: Pair<CompositionLocal<Any>, Method>?,
    val expandedTime: Site?,
    val uiArtist: Method?,
) {
    companion object {
        fun resolve(host: Class<*>): PlayerBarTargets {
            val menuSite = playerBarMenu(host)
            val navigation = host.classLoader.loadClass("com.xuncorp.voxzen.ui.navigation.Navigator")
            val sheet = navigation.getMethod("getPlayerSheetState")
            val signature = MethodType.methodType(Unit::class.java, sheet.returnType, navigation).descriptorString()
            // Use the cover's native action, including its no-current-track check.
            return with(DesktopUi(host)) {
                val surface = marked("surface.MainSurfaceContent")
                val toggle = methods.single { method ->
                    method.owner() == surface.owner() && method.methodType().equalsString(signature) &&
                        method.calls().any { it.name().equalsString("expandPlayer") }
                }.target()
                val local = surface.calls().single { it.name().equalsString("getLocalNavigator") }.target()
                val artistMethod = resolveUiArtist(host)
                @Suppress("UNCHECKED_CAST")
                PlayerBarTargets(
                    menuSite,
                    local.invoke(null) as CompositionLocal<Any>,
                    sheet,
                    toggle,
                    resolveCapsule(host),
                    resolveExpandedTime(host),
                    artistMethod,
                )
            }
        }

        private fun resolveExpandedTime(host: Class<*>): Site? = try {
            playerBarExpandedTime(host)
        } catch (failure: Exception) {
            warnExpandedUnavailable(failure)
            null
        } catch (failure: LinkageError) {
            warnExpandedUnavailable(failure)
            null
        }

        private fun resolveUiArtist(host: Class<*>): Method? = try {
            val itemType = host.classLoader.loadClass("com.xuncorp.pisces.PiscesMediaItem")
            host.classLoader.loadClass("com.xuncorp.voxzen.util.PiscesUtilKt")
                .getMethod("getUiArtist", itemType, Composer::class.java, Int::class.java)
        } catch (_: ReflectiveOperationException) {
            null
        }

        private fun warnExpandedUnavailable(error: Throwable) {
            System.getLogger(PlayerBarTargets::class.java.name).log(
                System.Logger.Level.WARNING, "无法解析播放页左侧进度文字入口，展开时保持宿主默认显示", error
            )
        }

        @Suppress("UNCHECKED_CAST")
        private fun resolveCapsule(host: Class<*>): Pair<CompositionLocal<Any>, Method>? = try {
            with(DesktopUi(host, "player.mini")) {
                val local = marked("MiniPlayerCoverItem").calls().single {
                    it.owner().asInternalName().startsWith("com/xuncorp/voxzen/ui/player/mini/") &&
                        it.type().equalsString("()Landroidx/compose/runtime/ProvidableCompositionLocal;")
                }.target().invoke(null) as CompositionLocal<Any>
                val geometry = marked("rememberMiniPlayerCapsuleGeometry").target().returnType
                val active = geometry.declaredMethods.single {
                    it.parameterCount == 0 && it.returnType == Boolean::class.java
                }
                local to active
            }
        } catch (failure: Exception) {
            warnCapsuleUnavailable(failure)
            null
        } catch (failure: LinkageError) {
            warnCapsuleUnavailable(failure)
            null
        }

        private fun warnCapsuleUnavailable(error: Throwable) {
            System.getLogger(PlayerBarTargets::class.java.name).log(
                System.Logger.Level.WARNING, "无法读取迷你播放条胶囊状态，进度将默认右对齐", error
            )
        }
    }
}

fun playerBarMenu(host: Class<*>): Site = with(DesktopUi(host, "player.mini")) {
    val menu = marked("PlatformMiniPlayerTrailingContent").target()
    val parameters = listOf(
        Function0::class.java, Modifier::class.java, Composer::class.java, Int::class.java, Int::class.java
    )
    check(menu.parameterTypes.toList() == parameters && menu.returnType == Void.TYPE)
    Site(menu, marked("MiniPlayer").owner().replace('/', '.'))
}

fun playerBarExpandedTime(host: Class<*>): Site = with(DesktopUi(host, "player.mini")) {
    val timeText = marked("MiniTimeText").target().also {
        check(java.lang.reflect.Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE)
        check(it.parameterTypes.toList() == listOf(Modifier::class.java, Composer::class.java, Int::class.java, Int::class.java))
    }
    val coverOwner = marked("MiniPlayerCoverItem").owner().replace('/', '.')
    Site(timeText, coverOwner)
}
