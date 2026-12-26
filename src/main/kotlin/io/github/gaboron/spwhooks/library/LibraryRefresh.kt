package io.github.gaboron.spwhooks.library

import com.xuncorp.spw.workshop.api.WorkshopApi
import java.lang.classfile.ClassFile
import java.lang.classfile.Opcode
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlinx.coroutines.flow.StateFlow

object LibraryRefresh {
    fun startupComplete(): () -> Boolean {
        val monitor = WorkshopApi::class.java.classLoader.loadClass("com.xuncorp.voxzen.util.StartupMonitor")
        val instance = monitor.getField("INSTANCE").get(null)
        val endTime = monitor.getMethod("getEndTime")
        return { (endTime.invoke(instance) as Long) > 0L }
    }

    fun active(refresh: Method): StateFlow<*> =
        refresh.declaringClass.declaredMethods.single {
            Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == StateFlow::class.java
        }.invoke(null) as StateFlow<*>

    fun resolve(): Method {
        val loader = WorkshopApi::class.java.classLoader
        val handler = loader.loadClass("com.xuncorp.voxzen.service.hotkey.HotkeyActionHandlerDesktopKt")
        val bytes = checkNotNull(handler.getResourceAsStream(handler.simpleName + ".class")).use { it.readBytes() }
        val action = ClassFile.of().parse(bytes).methods().single { it.methodName().equalsString("handleHotkeyAction") }
        return action.code().get().filterIsInstance<InvokeInstruction>()
            .filter { it.opcode() == Opcode.INVOKESTATIC && it.type().equalsString("()V") }
            .mapNotNull { call ->
                val owner = loader.loadClass(call.owner().asInternalName().replace('/', '.'))
                val original = owner.getAnnotation(Metadata::class.java)?.data2?.firstOrNull()
                if (original?.endsWith("/MusicLibraryManager;") == true) owner.getMethod(call.name().stringValue()) else null
            }.single()
    }
}
