package org.yuan.axionOptimize.agent

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.IincInsnNode
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.IntInsnNode
import org.objectweb.asm.tree.JumpInsnNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.VarInsnNode
import org.objectweb.asm.tree.analysis.Analyzer
import org.objectweb.asm.tree.analysis.BasicVerifier

internal object VarLongPatch {
    const val owner = "net/minecraft/network/VarLong"
    private val loop = listOf("4", "54:2", "21:2", "16:10", "162:19", "22:0", "18:-1",
        "21:2", "16:7", "104", "121", "127", "9", "148", "154:17", "21:2", "172", "132:2:1", "167:2", "16:10", "172")

    private fun signature(method: MethodNode): List<String> {
        val code = method.instructions.toArray().filter { it.opcode >= 0 }
        return code.map { instruction ->
            val op = instruction.opcode
            when (instruction) {
                is VarInsnNode -> "$op:${instruction.`var`}"
                is IntInsnNode -> "$op:${instruction.operand}"
                is LdcInsnNode -> if (instruction.cst == -1L) "$op:-1" else "?"
                is IincInsnNode -> "$op:${instruction.`var`}:${instruction.incr}"
                is JumpInsnNode -> {
                    var next = instruction.label.next
                    while (next != null && next.opcode < 0) next = next.next
                    "$op:${code.indexOf(next)}"
                }
                else -> op.toString()
            }
        }
    }

    fun rewrite(bytes: ByteArray): ByteArray? {
        val reader = ClassReader(bytes)
        if (reader.className != owner) return null
        val node = ClassNode()
        reader.accept(node, 0)
        val method = node.methods.singleOrNull { it.name == "getByteSize" && it.desc == "(J)I" } ?: return null
        if (method.access != Opcodes.ACC_PUBLIC + Opcodes.ACC_STATIC || method.tryCatchBlocks.isNotEmpty() || signature(method) != loop) return null
        method.instructions.clear()
        method.localVariables?.clear()
        method.visibleLocalVariableAnnotations?.clear()
        method.invisibleLocalVariableAnnotations?.clear()
        with(method.instructions) {
            // OR 1 giữ độ dài bằng một byte khi giá trị bằng 0.
            add(IntInsnNode(Opcodes.BIPUSH, 70))
            add(VarInsnNode(Opcodes.LLOAD, 0))
            add(InsnNode(Opcodes.LCONST_1))
            add(InsnNode(Opcodes.LOR))
            add(MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Long", "numberOfLeadingZeros", "(J)I", false))
            add(InsnNode(Opcodes.ISUB))
            add(IntInsnNode(Opcodes.BIPUSH, 7))
            add(InsnNode(Opcodes.IDIV))
            add(InsnNode(Opcodes.IRETURN))
        }
        method.maxStack = 5
        Analyzer(BasicVerifier()).analyze(owner, method)
        val writer = ClassWriter(reader, ClassWriter.COMPUTE_MAXS)
        node.accept(writer)
        return writer.toByteArray()
    }
}

