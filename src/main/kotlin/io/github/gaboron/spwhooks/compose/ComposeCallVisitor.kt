package io.github.gaboron.spwhooks.compose

import org.objectweb.asm.*

/** A default mask must be an immediate integer at the call, never a stale constant across a branch. */
internal open class ComposeCallVisitor : MethodVisitor(Opcodes.ASM9) {
    protected var constant: Int? = null

    override fun visitInsn(opcode: Int) {
        constant = if (opcode in Opcodes.ICONST_M1..Opcodes.ICONST_5) opcode - Opcodes.ICONST_0 else null
    }

    override fun visitIntInsn(opcode: Int, operand: Int) {
        constant = if (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) operand else null
    }

    override fun visitLdcInsn(value: Any?) { constant = value as? Int }
    override fun visitVarInsn(opcode: Int, variable: Int) { constant = null }
    override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) { constant = null }
    override fun visitTypeInsn(opcode: Int, type: String) { constant = null }
    override fun visitLabel(label: Label) { constant = null }
    override fun visitJumpInsn(opcode: Int, label: Label) { constant = null }
    override fun visitIincInsn(variable: Int, increment: Int) { constant = null }
    override fun visitTableSwitchInsn(min: Int, max: Int, dflt: Label, vararg labels: Label) { constant = null }
    override fun visitLookupSwitchInsn(dflt: Label, keys: IntArray, labels: Array<out Label>) { constant = null }
    override fun visitMultiANewArrayInsn(descriptor: String, dimensions: Int) { constant = null }
    override fun visitInvokeDynamicInsn(name: String, descriptor: String, bootstrap: Handle, vararg arguments: Any?) {
        constant = null
    }
}
