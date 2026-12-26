package io.github.gaboron.spwhooks.navigation

import io.github.gaboron.spwhooks.Members
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.reflect.KClass

fun HostBytecodeIndex.Method.resolve(loader: ClassLoader) = Members.method(loader, owner, name, descriptor)
fun HostBytecodeIndex.Field.resolve(loader: ClassLoader) = Members.field(loader, owner, name, descriptor)

open class ModeTargets(index: HostBytecodeIndex, loader: ClassLoader) {
    val mode = DesktopDiscovery.discoverModeControl(index)
    private val owner = mode.target().owner()
    private val bodies = index.methods().filter { it.method().owner() == owner }
    private fun body(trace: String) = bodies.single { body ->
        body.strings().any { it.contains(".mini.$trace (PlatformPlaybackControls.desktop.kt:") }
    }
    private val host = loader
    private fun reflect(target: HostBytecodeIndex.Method) = target.resolve(host)

    protected val renderBody = body("ModeControl.<anonymous>.<anonymous>")
    protected val renderMode = reflect(renderBody.method())
    protected val stateClass = renderMode.parameterTypes[0]
    protected val state = reflect(body("ModeControl").calls().single {
        it.descriptor() == "(Landroidx/compose/runtime/Composer;)" + stateClass.descriptorString()
    })
    protected val popup = reflect(renderBody.calls().first { it.descriptor() == "()Lcom/moriafly/salt/ui/popup/PopupState;" })
    protected val modes = renderMode.parameterTypes[3].enumConstants.associateBy { (it as Enum<*>).name }
    val queuePopup = DesktopDiscovery.Site(body("QueueControl.<anonymous>").calls().single {
        it.descriptor() == "(Lcom/moriafly/salt/ui/popup/PopupState;Landroidx/compose/runtime/Composer;I)V"
    }, owner)

    init {
        check(renderMode.parameterTypes[2].name == "androidx.compose.animation.AnimatedContentScope")
        reflect(queuePopup.target())
    }
}

open class PageTargets(targets: DesktopDiscovery.UiTargets, private val loader: ClassLoader) {
    private fun method(key: HostBytecodeIndex.Method) = key.resolve(loader)
    private fun field(key: HostBytecodeIndex.Field) = key.resolve(loader)
    protected val sidebarLayout = method(targets.sidebar().layout())
    protected val navigate = method(targets.navigate())
    protected val collapse = method(targets.collapse())
    protected val playerState = field(targets.playerState())
    protected val playerExpanded = method(targets.playerExpanded())
    protected val stack = field(targets.stack())
    protected val locals = targets.locals().map(::field)
    protected val back = method(targets.back())
    protected val builder = method(targets.entryBuilder())
    protected val routeType = loader.loadClass("${navigate.parameterTypes.single().name}\$ModConfigContent")
    protected val providers = builder.parameterTypes.single().getDeclaredField("clazzProviders").apply { isAccessible = true }
    protected val provider = loader.loadClass("androidx.navigation3.runtime.EntryClassProvider")
    protected val keyOf = provider.getDeclaredMethod("getClazzContentKey").apply { isAccessible = true }
    protected val metadata = provider.getDeclaredMethod("getMetadata").apply { isAccessible = true }
    protected val renderer = provider.getDeclaredMethod("getContent").apply { isAccessible = true }
    protected val copy = provider.getDeclaredMethod("copy", KClass::class.java, Function1::class.java,
        Function1::class.java, Function3::class.java).apply { isAccessible = true }
    protected fun configPage(id: String): Any = routeType.getConstructor(String::class.java).newInstance(id)
}

open class StateTargets(targets: DesktopDiscovery.NativeStateTargets, loader: ClassLoader) {
    protected val methods = targets.setters().map { it.resolve(loader) }
    @Suppress("UNCHECKED_CAST")
    protected val flows = targets.states().map { it.resolve(loader).get(null) as MutableStateFlow<Any?> }
    protected val mediaConstructor = methods[0].parameterTypes.single().getConstructor(*Array(6) { String::class.java })
    protected val progressConstructor = methods[2].parameterTypes.single().getConstructor(Long::class.javaPrimitiveType, Long::class.javaPrimitiveType)
    protected val states = methods[1].parameterTypes.single().enumConstants.associateBy { (it as Enum<*>).name }
    private val times = progressConstructor.declaringClass.declaredFields.filter {
        it.type == Long::class.javaPrimitiveType && !java.lang.reflect.Modifier.isStatic(it.modifiers)
    }.also { check(it.size == 2 && it.all { field -> field.trySetAccessible() }) }
    protected fun times(progress: Any) = LongArray(2) { times[it].getLong(progress) }
}
