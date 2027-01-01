package io.github.gaboron.spwhooks.lyrics

import io.github.gaboron.spwhooks.HostSymbols
import io.github.gaboron.spwhooks.Members
import io.github.gaboron.spwhooks.SpwHooks
import java.lang.classfile.ClassFile
import java.lang.classfile.Opcode
import java.lang.classfile.instruction.FieldInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Follow the guarded media-id check to the load operation and its generation increment. */
internal class LyricsReloadTarget(type: Class<*>) {
    val reload: Method
    val lock: Field
    val generation: Field

    init {
        val owner = type.name.replace('.', '/')
        val loader = type.classLoader
        val mediaId = SpwHooks(loader).resolve(SpwHooks.MEDIA_ID)
        val methods = checkNotNull(type.getResourceAsStream("/$owner.class")).use {
            ClassFile.of().parse(it.readAllBytes()).methods()
        }
        val body = methods.single { method ->
            val flags = method.flags().flagsMask()
            Modifier.isPublic(flags) && !Modifier.isStatic(flags) && method.code().isPresent &&
                method.methodType().equalsString("(Ljava/lang/String;)V") &&
                HostSymbols.code(method).any {
                    it is InvokeInstruction && it.opcode() == Opcode.INVOKEVIRTUAL &&
                        it.owner().asInternalName() == mediaId.declaringClass.name.replace('.', '/') &&
                        it.name().equalsString(mediaId.name) && it.type().equalsString(Members.descriptor(mediaId))
                }
        }
        reload = HostSymbols.resolve(loader, body)
        val code = HostSymbols.code(body)
        val monitor = code.windowed(4).single { (field, dup, store, enter) ->
            field is FieldInstruction && field.opcode() == Opcode.GETFIELD && field.owner().asInternalName() == owner &&
                field.type().equalsString("Ljava/lang/Object;") && dup.opcode() == Opcode.DUP &&
                store is java.lang.classfile.instruction.StoreInstruction && enter.opcode() == Opcode.MONITORENTER
        }.first() as FieldInstruction
        lock = Members.field(loader, owner, monitor.name().stringValue(), monitor.type().stringValue())
        val start = code.filterIsInstance<InvokeInstruction>().single {
            it.owner().asInternalName() == owner && it.type().stringValue().endsWith(")V") && (
                it.opcode() in setOf(Opcode.INVOKEVIRTUAL, Opcode.INVOKESPECIAL) ||
                    (it.opcode() == Opcode.INVOKESTATIC && it.type().stringValue().startsWith("(L$owner;"))
                )
        }
        val callee = methods.single { it.methodName() == start.name() && it.methodType() == start.type() }
        // Kotlin generates a static $default trampoline when startLoad has optional parameters.
        val load = if (Modifier.isStatic(callee.flags().flagsMask())) {
            val target = HostSymbols.code(callee).filterIsInstance<InvokeInstruction>().single {
                it.owner().asInternalName() == owner && it.type().stringValue().endsWith(")V") &&
                    it.opcode() in setOf(Opcode.INVOKEVIRTUAL, Opcode.INVOKESPECIAL)
            }
            methods.single { it.methodName() == target.name() && it.methodType() == target.type() }
        } else {
            callee
        }
        val counter = HostSymbols.code(load).windowed(4).single { (read, one, add, write) ->
            read is FieldInstruction && read.opcode() == Opcode.GETFIELD && read.owner().asInternalName() == owner &&
                read.type().equalsString("J") && one.opcode() == Opcode.LCONST_1 && add.opcode() == Opcode.LADD &&
                write is FieldInstruction && write.opcode() == Opcode.PUTFIELD && write.field() == read.field()
        }.first() as FieldInstruction
        generation = Members.field(loader, owner, counter.name().stringValue(), "J")
    }
}
