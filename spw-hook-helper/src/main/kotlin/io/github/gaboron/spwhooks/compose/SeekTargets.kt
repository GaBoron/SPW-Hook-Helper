package io.github.gaboron.spwhooks.compose

import java.lang.reflect.Method
import java.lang.reflect.Modifier as ReflectModifier

class SeekTargets private constructor(
    val surfaceSite: Site,
    val hoverStateFactory: Method,
    val timeMsGetter: Method,
    val formatTime: Method?,
) {
    companion object {
        fun resolve(host: Class<*>) = with(DesktopUi(host, "player.mini")) {
            val popup = marked("MiniTimeHoverPopup").target()
            val popupClass = popup.declaringClass
            val stateType = popup.parameterTypes.first()
            // MiniTimeHoverPopup has a self-recursive recompose call, and SaltUI Surface uses a
            // nonzero default mask. Attach right after the unique Surface call inside the popup's
            // content lambda and pair it with the non-Composable hover-state factory for exact ms.
            val popupContent = marked("MiniTimeHoverPopup.<anonymous>")
            val surfaceCall = popupContent.calls().single {
                it.owner().asInternalName() == "com/moriafly/salt/ui/SurfaceKt" &&
                    it.name().equalsString("Surface")
            }
            val surfaceMethod = surfaceCall.target().also {
                check(ReflectModifier.isStatic(it.modifiers) && it.returnType == Void.TYPE)
            }
            val hoverStateFactory = popupClass.declaredMethods.single {
                ReflectModifier.isStatic(it.modifiers) &&
                    it.returnType == stateType &&
                    it.parameterCount == 6
            }
            val popupTextCalls = runCatching {
                marked("MiniTimeHoverPopup.<anonymous>.<anonymous>").calls()
            }.getOrDefault(emptyList())
            val stateInternal = stateType.name.replace('.', '/')
            val timeMsGetter = popupTextCalls
                .filter { it.owner().asInternalName() == stateInternal && it.type().equalsString("()J") }
                .map { it.target() }
                .distinct()
                .singleOrNull()
                ?.apply { isAccessible = true }
                ?: stateType.declaredMethods.single {
                    it.parameterCount == 0 && it.returnType == Long::class.java
                }.apply { isAccessible = true }
            val formatTime = popupTextCalls
                .singleOrNull {
                    it.type().equalsString("(J)Ljava/lang/String;") ||
                        it.type().equalsString("(JZ)Ljava/lang/String;")
                }
                ?.target()
                ?.apply { isAccessible = true }
            SeekTargets(
                surfaceSite = Site(surfaceMethod, popupClass.name),
                hoverStateFactory = hoverStateFactory,
                timeMsGetter = timeMsGetter,
                formatTime = formatTime,
            )
        }
    }
}
