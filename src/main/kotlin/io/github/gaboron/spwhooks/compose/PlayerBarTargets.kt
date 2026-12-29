package io.github.gaboron.spwhooks.compose

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocal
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
            val mini = DesktopUi(host, "player.mini")
            val menuSite = mini.menuSite()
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
                @Suppress("UNCHECKED_CAST")
                PlayerBarTargets(
                    menuSite,
                    local.invoke(null) as CompositionLocal<Any>,
                    sheet,
                    toggle,
                    optional("capsule") { mini.capsule() },
                    optional("expandedTime") { mini.expandedTimeSite() },
                    optional("uiArtist") { resolveUiArtist(host) },
                )
            }
        }

        private inline fun <T> optional(name: String, resolve: () -> T): T? {
            val failure = try {
                return resolve()
            } catch (error: InterruptedException) {
                throw error
            } catch (error: java.util.concurrent.CancellationException) {
                throw error
            } catch (error: Exception) {
                error
            } catch (error: LinkageError) {
                error
            }
            System.getLogger(PlayerBarTargets::class.java.name).log(
                System.Logger.Level.WARNING, "无法解析播放栏可选点位 PlayerBarTargets.$name", failure
            )
            return null
        }

        private fun resolveUiArtist(host: Class<*>): Method {
            val itemType = host.classLoader.loadClass("com.xuncorp.pisces.PiscesMediaItem")
            return host.classLoader.loadClass("com.xuncorp.voxzen.util.PiscesUtilKt")
                .getMethod("getUiArtist", itemType, Composer::class.java, Int::class.java)
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun DesktopUi.capsule(): Pair<CompositionLocal<Any>, Method> {
    val local = marked("MiniPlayerCoverItem").calls().single {
        it.owner().asInternalName().startsWith("com/xuncorp/voxzen/ui/player/mini/") &&
            it.type().equalsString("()Landroidx/compose/runtime/ProvidableCompositionLocal;")
    }.target().invoke(null) as CompositionLocal<Any>
    val geometry = marked("rememberMiniPlayerCapsuleGeometry").target().returnType
    val active = geometry.declaredMethods.single {
        it.parameterCount == 0 && it.returnType == Boolean::class.java
    }
    return local to active
}

fun playerBarMenu(host: Class<*>): Site = DesktopUi(host, "player.mini").menuSite()

private fun DesktopUi.menuSite(): Site {
    val menu = marked("PlatformMiniPlayerTrailingContent").target()
    val parameters = listOf(
        Function0::class.java, Modifier::class.java, Composer::class.java, Int::class.java, Int::class.java
    )
    check(menu.parameterTypes.toList() == parameters && menu.returnType == Void.TYPE)
    return Site(menu, marked("MiniPlayer").owner().replace('/', '.'))
}

fun playerBarExpandedTime(host: Class<*>): Site = DesktopUi(host, "player.mini").expandedTimeSite()

private fun DesktopUi.expandedTimeSite(): Site {
    val timeText = marked("MiniTimeText").target().also {
        check(java.lang.reflect.Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE)
        check(it.parameterTypes.toList() == listOf(Modifier::class.java, Composer::class.java, Int::class.java, Int::class.java))
    }
    val coverOwner = marked("MiniPlayerCoverItem").owner().replace('/', '.')
    return Site(timeText, coverOwner)
}
