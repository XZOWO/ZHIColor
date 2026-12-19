package com.naivety.zhicolor.xposed

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Resolves {@code DynamicAnimation} / {@code COUIDynamicAnimation} target and lifecycle hooks
 * across unobfuscated SystemUI/Settings classes and obfuscated {@code com.coloros.assistantscreen}
 * releases (verified against 17.0.54 and 17.15.40).
 */
internal object ContourDynamicAnimationContract {
    private const val COUI_DYNAMIC_ANIMATION_CLASS =
        "com.coui.appcompat.animation.dynamicanimation.COUIDynamicAnimation"

    enum class Layout {
        STANDARD,
        OBFUSCATED_ASSISTANT_SCREEN,
    }

    data class ResolvedHooks(
        val layout: Layout,
        val targetField: Field,
        val runningField: Field?,
        val startMethods: List<Method>,
        val endMethod: Method?,
    )

    fun resolve(
        baseClass: Class<*>,
        springClass: Class<*>?,
        allowAssistantScreenObfuscated: Boolean,
        requireCoUiBaseName: Boolean = true,
    ): ResolvedHooks? {
        val stdTarget = findInstanceField(baseClass, "mTarget")
            ?.takeUnless { it.type.isPrimitive }
        val stdRunning = findInstanceField(baseClass, "mRunning")
            ?.takeIf { it.type == Boolean::class.javaPrimitiveType }
        val stdStart = findInstanceMethod(baseClass, "start")
        val stdEnd = findInstanceMethod(baseClass, "endAnimationInternal", Boolean::class.javaPrimitiveType!!)
        if (stdTarget != null && (stdStart != null || stdEnd != null)) {
            stdTarget.isAccessible = true
            stdRunning?.isAccessible = true
            stdStart?.isAccessible = true
            stdEnd?.isAccessible = true
            return ResolvedHooks(
                layout = Layout.STANDARD,
                targetField = stdTarget,
                runningField = stdRunning,
                startMethods = listOfNotNull(stdStart),
                endMethod = stdEnd,
            )
        }

        if (!allowAssistantScreenObfuscated) return null
        if (requireCoUiBaseName && baseClass.name != COUI_DYNAMIC_ANIMATION_CLASS) return null
        if (stdTarget != null || stdRunning != null || stdStart != null || stdEnd != null) return null
        if (springClass == null || springClass === baseClass || !baseClass.isAssignableFrom(springClass)) {
            return null
        }

        val obfTarget = findInstanceField(baseClass, "f")
            ?.takeIf { it.type == Any::class.java } ?: return null
        val obfRunning = findInstanceField(baseClass, "h")
            ?.takeIf { it.type == Boolean::class.javaPrimitiveType } ?: return null
        val obfEndListeners = findInstanceField(baseClass, "m")
            ?.takeIf { it.type == java.util.ArrayList::class.java } ?: return null
        val obfUpdateListeners = findInstanceField(baseClass, "n")
            ?.takeIf { it.type == java.util.ArrayList::class.java } ?: return null
        val obfEnd = findInstanceMethod(
            baseClass,
            "e",
            Boolean::class.javaPrimitiveType!!,
            requiredReturnType = Void.TYPE,
        ) ?: return null
        val obfSpringStart = findInstanceMethod(
            springClass,
            "t",
            requiredReturnType = Void.TYPE,
        ) ?: return null
        if (obfEndListeners === obfUpdateListeners) return null

        obfTarget.isAccessible = true
        obfRunning.isAccessible = true
        obfEnd.isAccessible = true
        obfSpringStart.isAccessible = true
        return ResolvedHooks(
            layout = Layout.OBFUSCATED_ASSISTANT_SCREEN,
            targetField = obfTarget,
            runningField = obfRunning,
            startMethods = listOf(obfSpringStart),
            endMethod = obfEnd,
        )
    }

    private fun findInstanceField(ownerClass: Class<*>, name: String): Field? {
        var cur: Class<*>? = ownerClass
        while (cur != null && cur != Any::class.java) {
            val field = runCatching { cur.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return field.takeUnless { Modifier.isStatic(it.modifiers) }
            }
            cur = cur.superclass
        }
        return null
    }

    private fun findInstanceMethod(
        ownerClass: Class<*>,
        name: String,
        vararg expectedParams: Class<*>,
        requiredReturnType: Class<*>? = null,
    ): Method? {
        var cur: Class<*>? = ownerClass
        while (cur != null && cur != Any::class.java) {
            for (method in cur.declaredMethods) {
                if (Modifier.isStatic(method.modifiers) || method.isSynthetic) continue
                if (method.name != name) continue
                if (requiredReturnType != null && method.returnType != requiredReturnType) continue
                if (method.parameterTypes.contentEquals(expectedParams)) {
                    return method
                }
            }
            cur = cur.superclass
        }
        return null
    }
}
