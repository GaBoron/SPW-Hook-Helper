package io.github.gaboron.spwhooks.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocal
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextStyle
import java.lang.reflect.Method
import java.lang.classfile.Opcode
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.reflect.ParameterizedType
import io.github.gaboron.spwhooks.HostSymbols

/** Resolve the desktop call sites before registering any replacements. SPW relocates UI classes between builds. */
class SidebarBindings private constructor(
    val surface: Site,
    val content: Site,
    val background: Site,
    val provider: Site,
    val sidebar: Method,
    val titleHeight: Dp,
    val miniPlayer: ProvidableCompositionLocal<Any>,
    val bottomInset: Method,
    val navigation: ProvidableCompositionLocal<Any>,
    val pushWidth: ProvidableCompositionLocal<Dp?>,
    val expandedWidth: Dp,
    val style: SidebarStyle,
    val expandedGetter: Method,
    private val navigator: CompositionLocal<Any>,
    private val backStack: Method,
    private val enableMod: Class<*>,
) {
    fun isExpanded(state: Any) = expandedGetter.invoke(state) as Boolean

    @Composable
    fun isEnablingPlugin(): Boolean {
        val routes = backStack.invoke(navigator.current) as List<*>
        return routes.any(enableMod::isInstance)
    }

    companion object {
        fun resolve(ui: DesktopUi, minWidth: Float = 0f): SidebarBindings = with(ui) {
            val surface = marked("surface.MainSurface")
            val content = marked("NavigationContent")
            val sidebar = marked("sidebar.Sidebar")
            val overlay = marked("NavigationSidebarOverlay")
            val scaffold = marked("surface.BottomSheetScaffoldContent")
            val window = methods.single { method ->
                method.owner() != surface.owner() && method.calls().any {
                    it.owner().asInternalName() == surface.owner() && it.name() == surface.methodName() &&
                        it.type() == surface.methodType()
                }
            }
            val surfaceMethod = surface.target()
            val contentMethod = content.target()
            check(surfaceMethod.parameterCount == 5 && surfaceMethod.parameterTypes[3] == Composer::class.java)
            check(contentMethod.parameterCount == 7 && contentMethod.parameterTypes[1] == Modifier::class.java &&
                contentMethod.parameterTypes.slice(2..4) == listOf(Float::class.java, Float::class.java, Composer::class.java))
            val sidebarMethod = sidebar.target()
            check(sidebarMethod.parameterCount == 6 && sidebarMethod.parameterTypes[0] == Modifier::class.java &&
                sidebarMethod.parameterTypes[1] == Float::class.java && sidebarMethod.parameterTypes[3] == Composer::class.java)
            // Read the same top and bottom insets that the desktop overlay passes to Sidebar.
            val titleHeight = overlay.calls().filter {
                it.opcode() == Opcode.INVOKESTATIC && it.type().equalsString("()F")
            }.map { it.target() }.distinct().single {
                HostSymbols.hasType(it.declaringClass, "Lcom/xuncorp/voxzen/ui/main/titlebar/MainTitleBarDefaults;")
            }.invoke(null) as Float
            check(titleHeight in 20f..80f)
            fun locals(calls: List<InvokeInstruction>) = calls.filter {
                it.opcode() == Opcode.INVOKESTATIC &&
                    it.type().equalsString("()Landroidx/compose/runtime/ProvidableCompositionLocal;")
            }.map { it.target() }.distinct().mapNotNull {
                val generic = it.genericReturnType as? ParameterizedType
                val type = generic?.actualTypeArguments?.singleOrNull() as? Class<*> ?: return@mapNotNull null
                it to type
            }
            val (miniPlayer, geometry) = locals(overlay.calls()).single {
                HostSymbols.hasType(it.second, "Lcom/xuncorp/voxzen/ui/player/mini/MiniPlayerCapsuleGeometry;")
            }
            val scaffoldCalls = scaffold.calls()
            val overlayCall = scaffoldCalls.single {
                it.owner().asInternalName() == overlay.owner() && it.name() == overlay.methodName() &&
                    it.type() == overlay.methodType()
            }
            val bottomInset = scaffoldCalls.takeWhile { it !== overlayCall }.filter {
                it.owner().asInternalName() == geometry.name.replace('.', '/') && it.type().equalsString("()F")
            }.map { it.target() }.distinct().single()
            val calls = surface.calls()
            val providers = locals(calls)
            val (navigation, state) = providers.single {
                HostSymbols.hasType(it.second, "Lcom/xuncorp/voxzen/ui/main/MainNavigationState;")
            }
            val pushWidth = providers.single { it.second == Dp::class.java }.first
            // The combined preview getter also reads expanded. Only the direct state getter is shared by the overlay.
            fun flags(list: List<InvokeInstruction>) = list.filter {
                it.owner().asInternalName() == state.name.replace('.', '/') && it.type().equalsString("()Z")
            }.map { it.target() }.toSet()
            val expanded = flags(calls).intersect(flags(overlay.calls())).single()
            val width = calls.filter { it.opcode() == Opcode.INVOKESTATIC && it.type().equalsString("()F") }
                .map { it.target() }.distinct().single().invoke(null) as Float
            check(width.isFinite() && width > minWidth)
            val navigator = marked("surface.MainSurfaceContent").calls().single {
                it.name().equalsString("getLocalNavigator")
            }.target()
            val loader = navigator.declaringClass.classLoader
            @Suppress("UNCHECKED_CAST")
            SidebarBindings(
                Site(surfaceMethod, window.owner().replace('/', '.')),
                Site(contentMethod, surfaceMethod.declaringClass.name),
                Site(marked("NavigationBackground").target(), scaffold.owner().replace('/', '.')),
                sidebarProvider(),
                sidebarMethod, titleHeight.dp,
                miniPlayer.invoke(null) as ProvidableCompositionLocal<Any>, bottomInset,
                navigation.invoke(null) as ProvidableCompositionLocal<Any>,
                pushWidth.invoke(null) as ProvidableCompositionLocal<Dp?>,
                width.dp, SidebarStyle(marked("sidebar.sidebarItemStyle").target()), expanded,
                navigator.invoke(null) as CompositionLocal<Any>,
                loader.loadClass("com.xuncorp.voxzen.ui.navigation.Navigator").getMethod("getNavBackStack"),
                loader.loadClass("com.xuncorp.voxzen.ui.navigation.ScreenRoute\$EnableMod")
            )
        }
    }
}

private fun DesktopUi.sidebarProvider(): Site {
    val sidebar = marked("sidebar.Sidebar")
    val provider = sidebar.calls().single {
        it.owner().asInternalName() == "androidx/compose/runtime/CompositionLocalKt" &&
            it.name().equalsString("CompositionLocalProvider") &&
            it.type().equalsString("([Landroidx/compose/runtime/ProvidedValue;Lkotlin/jvm/functions/Function2;Landroidx/compose/runtime/Composer;I)V")
    }.target()
    return Site(provider, sidebar.owner().replace('/', '.'))
}

class SidebarStyle(factory: Method) {
    val type = factory.returnType
    val fields = io.github.gaboron.spwhooks.ModelFields.constructorFields(type, null).toList()
    val constructor = type.declaredConstructors.single { constructor ->
        constructor.parameterTypes.toList() == fields.map { it.type }
    }

    init {
        check(fields.count { it.type == TextStyle::class.java } == 2)
        check(fields.all { it.trySetAccessible() } && constructor.trySetAccessible())
    }
}

fun DesktopUi.iconSpacer(): Site {
    val layout = marked("sidebar.SidebarItemLayout")
    val spacer = layout.calls().single {
        it.owner().asInternalName() == "androidx/compose/foundation/layout/SpacerKt" &&
            it.name().equalsString("Spacer")
    }.target()
    return Site(spacer, layout.owner().replace('/', '.'))
}

open class LayoutNodes {
    protected val node = Modifier::class.java.classLoader.loadClass("androidx.compose.ui.node.LayoutNode")
    protected val children = node.getMethod("getChildrenInfo")
    protected val attached = node.getMethod("isAttached")
    protected val deactivated = node.getMethod("isDeactivated")
    protected val read = node.getMethod("getModifier")
    protected val write = node.getMethod("setModifier", Modifier::class.java)
    protected val semantics = node.getMethod("getSemanticsConfiguration")
}
