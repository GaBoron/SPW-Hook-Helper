package io.github.gaboron.spwhooks.audio

import java.lang.classfile.ClassFile
import java.lang.classfile.Opcode
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.reflect.Modifier

/** Playback-only gain in dB. Call on the same main thread as the service callback. */
class ReplayGainBindings(loader: ClassLoader) : CurrentSource(loader) {
    private val config = loader.loadClass("com.xuncorp.voxzen.util.AppConfig")
    private val instance = config.getField("INSTANCE")
    private val enabled = config.getMethod("getVolumeBalance").also {
        require(it.returnType == Boolean::class.javaPrimitiveType)
    }
    private val refresh = serviceType.getMethod("applyReplayGain").also {
        require(it.returnType == Void.TYPE)
    }

    private val callback = loader.loadClass("${serviceType.name}\$applyReplayGain\$3")
    val applied = callback.getDeclaredMethod("invokeSuspend", Any::class.java).also {
        require(it.returnType == Any::class.java)
    }

    // Several abstract player controls take a single float. Bind only the one called
    // by the service's ReplayGain dispatcher, never by method order or obfuscated name.
    val gain = run {
        val resource = "/" + callback.name.replace('.', '/') + ".class"
        val bytes = checkNotNull(callback.getResourceAsStream(resource)).use { it.readBytes() }
        val body = ClassFile.of().parse(bytes).methods().single {
            it.methodName().equalsString(applied.name) && it.methodType().equalsString("(Ljava/lang/Object;)Ljava/lang/Object;")
        }.code().orElseThrow().elementList()
        val call = body.filterIsInstance<InvokeInstruction>().single {
            it.opcode() == Opcode.INVOKEVIRTUAL && it.owner().asInternalName() == playerType.name.replace('.', '/') &&
                it.type().equalsString("(F)V")
        }
        playerType.getMethod(call.name().stringValue(), Float::class.javaPrimitiveType).also {
            require(it.returnType == Void.TYPE && Modifier.isAbstract(it.modifiers))
        }
    }

    data class Source(val player: Any, val media: Any, val filename: String)

    fun current(): Source? {
        if (enabled.invoke(instance.get(null)) != true) return null
        val output = player.invoke(service.get(null) ?: return null) ?: return null
        val media = item.invoke(output) ?: return null
        return Source(output, media, path.invoke(media) as? String ?: return null)
    }

    fun submit(source: Source, db: Float): Boolean {
        require(db.isFinite())
        if (current() != source) return false
        gain.invoke(source.player, db)
        return true
    }

    fun restore() {
        service.get(null)?.let { refresh.invoke(it) }
    }
}
