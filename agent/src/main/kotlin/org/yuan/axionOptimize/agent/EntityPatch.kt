package org.yuan.axionOptimize.agent

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.ConstantDynamic
import org.objectweb.asm.Handle
import org.objectweb.asm.Opcodes as Op
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.FrameNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.IntInsnNode
import org.objectweb.asm.tree.JumpInsnNode
import org.objectweb.asm.tree.LabelNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.VarInsnNode
import org.objectweb.asm.tree.analysis.Analyzer
import org.objectweb.asm.tree.analysis.BasicVerifier

internal object EntityPatch {
    const val spawn = "net/minecraft/network/protocol/game/ClientboundAddEntityPacket"
    val intervals = mapOf("RegenerationMobEffect" to 50, "PoisonMobEffect" to 25, "WitherMobEffect" to 40)
        .mapKeys { "net/minecraft/world/effect/" + it.key }

    fun rewrite(bytes: ByteArray): ByteArray? {
        val reader = ClassReader(bytes)
        val node = ClassNode()
        reader.accept(node, ClassReader.EXPAND_FRAMES)
        val method = if (node.name == spawn) {
            node.methods.singleOrNull { it.name == "write" && it.desc == "(Lnet/minecraft/network/RegistryFriendlyByteBuf;)V" }
                ?.takeIf(::cacheEntityCodec)
        } else {
            val interval = intervals[node.name] ?: return null
            node.methods.singleOrNull { it.name == "shouldApplyEffectTickThisTick" && it.desc == "(II)Z" }
                ?.takeIf { specialize(it, node.name, interval) }
        } ?: return null
        Analyzer(BasicVerifier()).analyze(node.name, method)
        val writer = ClassWriter(reader, 0)
        node.accept(writer)
        return writer.toByteArray()
    }

    private fun cacheEntityCodec(method: MethodNode): Boolean {
        val key = "Lnet/minecraft/resources/ResourceKey;"
        val codec = "Lnet/minecraft/network/codec/StreamCodec;"
        val call = method.instructions.toArray().filterIsInstance<MethodInsnNode>().singleOrNull {
            it.opcode == Op.INVOKESTATIC && it.owner == "net/minecraft/network/codec/ByteBufCodecs" &&
                it.name == "registry" && it.desc == "(" + key + ")" + codec
        } ?: return false
        val field = call.previous as? FieldInsnNode ?: return false
        if (field.opcode != Op.GETSTATIC || field.owner != "net/minecraft/core/registries/Registries" ||
            field.name != "ENTITY_TYPE" || field.desc != key) return false
        val bootstrap = Handle(Op.H_INVOKESTATIC, "java/lang/invoke/ConstantBootstraps", "invoke",
            "(Ljava/lang/invoke/MethodHandles\$Lookup;Ljava/lang/String;Ljava/lang/Class;Ljava/lang/invoke/MethodHandle;[Ljava/lang/Object;)Ljava/lang/Object;", false)
        val getKey = Handle(Op.H_GETSTATIC, field.owner, field.name, field.desc, false)
        val constantKey = ConstantDynamic("entityTypeKey", key, bootstrap, getKey)
        val factory = Handle(Op.H_INVOKESTATIC, call.owner, call.name, call.desc, call.itf)
        // Chỉ giữ codec. Registry và ID vẫn được tra trong buffer của từng kết nối.
        method.instructions.set(field, LdcInsnNode(ConstantDynamic("entityTypeCodec", codec, bootstrap, factory, constantKey)))
        method.instructions.remove(call)
        return true
    }

    private fun specialize(method: MethodNode, owner: String, base: Int): Boolean {
        if (method.tryCatchBlocks.isNotEmpty() || method.access and Op.ACC_STATIC != 0) return false
        val code = method.instructions.toArray().filter { it.opcode >= 0 }
        val shape = code.map { insn ->
            when (insn) {
                is IntInsnNode -> "${insn.opcode}:${insn.operand}"
                is VarInsnNode -> "${insn.opcode}:${insn.`var`}"
                is JumpInsnNode -> {
                    var next = insn.label.next
                    while (next != null && next.opcode < 0) next = next.next
                    "${insn.opcode}:${code.indexOf(next)}"
                }
                else -> insn.opcode.toString()
            }
        }.joinToString(" ")
        val prefix = "16:$base 21:2 122 54:3 21:3 "
        if (shape != prefix + "158:14 21:1 21:3 112 154:12 4 167:13 3 172 4 172" &&
            shape != prefix + "158:14 21:1 21:3 112 154:12 4 167:15 3 167:15 4 172") return false
        val vanilla = LabelNode()
        val miss = LabelNode()
        val locals = arrayOf<Any>(owner, Op.INTEGER, Op.INTEGER)
        fun frame() = FrameNode(Op.F_NEW, 3, locals, 0, null)
        val fast = InsnList()
        with(fast) {
            add(VarInsnNode(Op.ILOAD, 2))
            add(JumpInsnNode(Op.IFNE, vanilla))
            add(VarInsnNode(Op.ILOAD, 1))
            add(IntInsnNode(Op.BIPUSH, base))
            add(InsnNode(Op.IREM))
            add(JumpInsnNode(Op.IFNE, miss))
            add(InsnNode(Op.ICONST_1))
            add(InsnNode(Op.IRETURN))
            add(miss)
            add(frame())
            add(InsnNode(Op.ICONST_0))
            add(InsnNode(Op.IRETURN))
            add(vanilla)
            add(frame())
        }
        method.instructions.insert(fast)
        return true
    }
}
