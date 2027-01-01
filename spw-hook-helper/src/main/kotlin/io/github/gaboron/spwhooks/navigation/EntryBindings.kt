@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)
package io.github.gaboron.spwhooks.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.Modifier
import com.moriafly.salt.ui.screen.BasicScreenStyle
import kotlin.reflect.KClass

open class EntryBindings(loader: ClassLoader, routeType: Class<*>, navigatorType: Class<*>) {
    protected val configRoute = loader.loadClass("${routeType.name}\$ModConfigContent")
    protected fun configPage(id: String): Any = configRoute.getConstructor(String::class.java).newInstance(id)
    protected val navigate = navigatorType.getMethod("navigate", routeType)
    protected val back = navigatorType.getMethod("back")
    protected val backStack = navigatorType.getMethod("getNavBackStack")
    protected val entryScope = loader.loadClass("androidx.navigation3.runtime.EntryProviderScope")
    val entryBuilder = loader.loadClass("com.xuncorp.voxzen.ui.navigation.AppNavigation_desktopKt")
        .getMethod("appNavigationBuilder", entryScope)
    protected val classProviders = entryScope.getDeclaredField("clazzProviders").apply { isAccessible = true }
    protected val provider = loader.loadClass("androidx.navigation3.runtime.EntryClassProvider")
    protected val contentKey = provider.getDeclaredMethod("getClazzContentKey").apply { isAccessible = true }
    protected val metadata = provider.getDeclaredMethod("getMetadata").apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST")
    protected val contentType = Function3::class.java as Class<@Composable (Any) -> Unit>
    protected val getContent = provider.getDeclaredMethod("getContent").apply { isAccessible = true }
    protected val copyProvider = provider.getDeclaredMethod(
        "copy", KClass::class.java, Function1::class.java, Function1::class.java, Function3::class.java
    ).apply { isAccessible = true }
}

fun basicScreen(screenOwner: Class<*>) = io.github.gaboron.spwhooks.compose.staticComponent(screenOwner,
        Modifier::class.java, Function2::class.java, String::class.java, String::class.java,
        Function2::class.java, Function4::class.java, BasicScreenStyle::class.java, Function4::class.java,
        Composer::class.java, Int::class.java, Int::class.java
    )
