package io.github.gaboron.spwhooks.compose

import java.lang.reflect.Method

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocal
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

open class SidebarRoute(loader: ClassLoader) {
    protected val symbols = SidebarSymbols.resolve(loader)
    protected val routeType = loader.loadClass("com.xuncorp.voxzen.ui.navigation.ScreenRoute")
    protected val navigatorType = loader.loadClass("com.xuncorp.voxzen.ui.navigation.Navigator")
    protected val settings = loader.loadClass("${routeType.name}\$Settings").getField("INSTANCE").get(null)
    protected val routeItem = symbols.routeItem
    protected val getRoute = routeItem.getMethod("\u0528").also { check(it.returnType == routeType) }

    val rowCaller: Class<*> = symbols.rowCaller
    val routeRow: Method = symbols.rowOwner
        .getMethod("\u037f", routeItem, Composer::class.java, Int::class.javaPrimitiveType)
    protected val navigationOwner = loader.loadClass("com.xuncorp.voxzen.ui.navigation.AppNavigationKt")

    @Suppress("UNCHECKED_CAST")
    val navigator = navigationOwner.getMethod("getLocalNavigator").invoke(null) as CompositionLocal<Any>

    protected val layout = symbols.layout.getMethod(
        "\u037f", String::class.java, Boolean::class.javaPrimitiveType, Modifier::class.java,
        Boolean::class.javaPrimitiveType, Modifier::class.java, Color::class.java,
        symbols.metrics, Function3::class.java, Composer::class.java,
        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
    )

    fun isSettings(item: Any?): Boolean = routeItem.isInstance(item) && getRoute.invoke(item) === settings
}
