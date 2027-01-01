package io.github.gaboron.spwhooks.compose

import io.github.gaboron.spwhooks.HostSymbols
import io.github.gaboron.spwhooks.HostSymbols.Role
import io.github.gaboron.spwhooks.Members
import java.lang.classfile.MethodModel
import java.lang.classfile.Opcode
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** The lazy list invokes a public accessor which forwards to the traced private row. */
class SidebarSymbols private constructor(
    val routeItem: Class<*>,
    val rowOwner: Class<*>,
    val rowCaller: Class<*>,
    val layout: Class<*>,
    val metrics: Class<*>,
    val screen: Class<*>
) {
    companion object {
        fun resolve(loader: ClassLoader): SidebarSymbols {
            fun marked(role: Role) = HostSymbols.resolve(loader, HostSymbols.uniqueBody(loader, role) {
                Modifier.isStatic(it.flags().flagsMask()) && HostSymbols.marked(it, role)
            })
            val row = marked(Role.ROW)
            val item = row.parameterTypes.first()
            check(Members.descriptor(row) == "(${item.descriptorString()}Landroidx/compose/runtime/Composer;I)V")
            routeGetter(item, loader.loadClass("com.xuncorp.voxzen.ui.navigation.ScreenRoute"))
            val bridge = rowAccessor(row.declaringClass, item)
            fun invokes(body: MethodModel, target: Method) =
                HostSymbols.code(body).filterIsInstance<InvokeInstruction>().count {
                    it.opcode() == Opcode.INVOKESTATIC &&
                        it.owner().asInternalName() == target.declaringClass.name.replace('.', '/') &&
                        it.name().equalsString(target.name) && it.type().equalsString(Members.descriptor(target))
                } == 1
            HostSymbols.uniqueBody(loader, Role.ROW) {
                it.parent().get().thisClass().asInternalName() == bridge.declaringClass.name.replace('.', '/') &&
                    it.methodName().equalsString(bridge.name) && it.methodType().equalsString(Members.descriptor(bridge)) &&
                    invokes(it, row)
            }
            val caller = HostSymbols.uniqueBody(loader, Role.ITEMS) { invokes(it, bridge) }
            val layout = marked(Role.LAYOUT)
            val screen = marked(Role.SCREEN)
            val modifier = "Landroidx/compose/ui/Modifier;"
            val composer = "Landroidx/compose/runtime/Composer;"
            val metrics = layout.parameterTypes.single {
                HostSymbols.hasType(it, "Lcom/xuncorp/voxzen/ui/main/sidebar/SidebarItemMetrics;")
            }
            check(Modifier.isPublic(layout.modifiers) && Members.descriptor(layout) ==
                "(Ljava/lang/String;Z${modifier}Z${modifier}Landroidx/compose/ui/graphics/Color;" +
                "${metrics.descriptorString()}Lkotlin/jvm/functions/Function3;${composer}II)V")
            val fn2 = "Lkotlin/jvm/functions/Function2;"
            val fn4 = "Lkotlin/jvm/functions/Function4;"
            check(Modifier.isPublic(screen.modifiers) && Members.descriptor(screen) ==
                "($modifier${fn2}Ljava/lang/String;Ljava/lang/String;$fn2${fn4}Lcom/moriafly/salt/ui/screen/BasicScreenStyle;" +
                "$fn4${composer}II)V")
            return SidebarSymbols(item, row.declaringClass, HostSymbols.resolve(loader, caller).declaringClass,
                layout.declaringClass, metrics, screen.declaringClass)
        }
    }
}

internal fun routeGetter(item: Class<*>, route: Class<*>) = item.methods.single {
    !Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == route
}

internal fun rowAccessor(owner: Class<*>, item: Class<*>) = owner.declaredMethods.single {
    Modifier.isPublic(it.modifiers) && Modifier.isStatic(it.modifiers) &&
        Members.descriptor(it) == "(${item.descriptorString()}Landroidx/compose/runtime/Composer;I)V"
}

internal fun staticComponent(owner: Class<*>, vararg parameters: Class<*>) = owner.declaredMethods.single {
    Modifier.isPublic(it.modifiers) && Modifier.isStatic(it.modifiers) &&
        it.returnType == Void.TYPE && it.parameterTypes.contentEquals(parameters)
}
