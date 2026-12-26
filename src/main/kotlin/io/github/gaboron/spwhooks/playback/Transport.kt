package io.github.gaboron.spwhooks.playback

import java.lang.reflect.Method

enum class Transport(val member: String) {
    Play("play"), Pause("pause"), Toggle("playOrPause"), Previous("previous"), Next("next"),
    Seek("seekTo"), QueuedSeek("seekToQueued"), PlayerSeek("seekPlayerTo"),
    Volume("changeVolume"), Mode("changePlaybackMode");

    companion object {
        fun resolve(type: Class<*>): Map<Method, Transport> = type.declaredMethods.mapNotNull { method ->
            val event = entries.singleOrNull { it.member == method.name } ?: return@mapNotNull null
            if (method.returnType != Void.TYPE || method.isSynthetic) return@mapNotNull null
            val args = method.parameterTypes
            val valid = when (event) {
                Seek, QueuedSeek, PlayerSeek -> args.singleOrNull() == Long::class.java
                Volume -> args.singleOrNull() == Float::class.java
                Mode -> args.isEmpty() || args.singleOrNull()?.isEnum == true
                else -> args.isEmpty()
            }
            if (valid) method to event else null
        }.toMap()

        fun localPlaybackMethods(type: Class<*>): List<Method> = type.declaredMethods.filter {
            it.name in setOf("setPlaybackQueue", "playMusicAt", "initFromDisk", "addToPlay") &&
                it.returnType == Void.TYPE && !it.isSynthetic
        }
    }
}
