package io.github.gaboron.spwhooks.navigation

import androidx.compose.runtime.CompositionLocal

/** Resolves SPW's screen navigation, which Workshop does not expose. */
class NativeNavigation(private val loader: ClassLoader) {
    private val routeType = loader.loadClass("com.xuncorp.voxzen.ui.navigation.ScreenRoute")
    private val navigatorType = loader.loadClass("com.xuncorp.voxzen.ui.navigation.Navigator")
    private val enableSheet by lazy { loader.loadClass("${routeType.name}\$EnableMod") }
    private val backStack by lazy { navigatorType.getMethod("getNavBackStack") }

    fun enabling(navigator: Any): Boolean =
        (backStack.invoke(navigator) as List<*>).any(enableSheet::isInstance)

    private val collapse = navigatorType.getMethod("collapsePlayer")
    private val navigate = navigatorType.getMethod("navigate", routeType)

    @Suppress("UNCHECKED_CAST")
    val localNavigator = loader.loadClass("com.xuncorp.voxzen.ui.navigation.AppNavigationKt")
        .getMethod("getLocalNavigator").invoke(null) as CompositionLocal<Any>

    val pluginSettings by lazy { route("ModConfigContent", String::class.java) }
    val album by lazy { route("AlbumContent", String::class.java, String::class.java) }
    val artist by lazy { route("ArtistContent", String::class.java) }

    private fun route(name: String, vararg parameters: Class<*>) =
        loader.loadClass("${routeType.name}\$$name").asSubclass(routeType).getConstructor(*parameters)

    fun open(navigator: Any, destination: Any) {
        collapse.invoke(navigator)
        navigate.invoke(navigator, destination)
    }

    /** SPW registers SteamTogether as an overlay. Keep the player expanded underneath it. */
    fun togetherSheet(navigator: Any): () -> Unit {
        val route = loader.loadClass("${routeType.name}\$SteamTogether").asSubclass(routeType)
        val destination = route.cast(route.getField("INSTANCE").get(null))
        return { navigate.invoke(navigator, destination) }
    }
}
