package com.naivety.zhicolor.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ContourDynamicAnimationContractTest {
    private open class FakeStandardDynamicAnimation {
        @Suppress("unused")
        var mTarget: Any? = null

        @Suppress("unused")
        var mRunning: Boolean = false

        @Suppress("unused")
        fun start() {}

        @Suppress("unused")
        fun endAnimationInternal(canceled: Boolean) {}
    }

    private class FakeStandardSpringAnimation : FakeStandardDynamicAnimation()

    private open class FakeObfuscatedCoUiDynamicAnimation {
        @Suppress("unused")
        var f: Any? = null

        @Suppress("unused")
        var h: Boolean = false

        @Suppress("unused")
        val m: ArrayList<Any> = ArrayList()

        @Suppress("unused")
        val n: ArrayList<Any> = ArrayList()

        @Suppress("unused")
        fun e(canceled: Boolean) {}
    }

    private class FakeObfuscatedCoUiSpringAnimation : FakeObfuscatedCoUiDynamicAnimation() {
        @Suppress("unused")
        fun t() {}
    }

    private open class MissingUpdateListDynamicAnimation {
        @Suppress("unused") var f: Any? = null
        @Suppress("unused") var h: Boolean = false
        @Suppress("unused") val m: ArrayList<Any> = ArrayList()
        @Suppress("unused") fun e(canceled: Boolean) {}
    }

    private class MissingUpdateListSpring : MissingUpdateListDynamicAnimation() {
        @Suppress("unused") fun t() {}
    }

    private open class WrongFieldTypeDynamicAnimation {
        @Suppress("unused") var f: String? = null
        @Suppress("unused") var h: Boolean = false
        @Suppress("unused") val m: ArrayList<Any> = ArrayList()
        @Suppress("unused") val n: ArrayList<Any> = ArrayList()
        @Suppress("unused") fun e(canceled: Boolean) {}
    }

    private class WrongFieldTypeSpring : WrongFieldTypeDynamicAnimation() {
        @Suppress("unused") fun t() {}
    }

    private class MissingSpringStartMethod : FakeObfuscatedCoUiDynamicAnimation()

    @Test
    fun resolvesStandardAndObfuscatedAssistantScreenContractsSafely() {
        val standard = ContourDynamicAnimationContract.resolve(
            baseClass = FakeStandardDynamicAnimation::class.java,
            springClass = FakeStandardSpringAnimation::class.java,
            allowAssistantScreenObfuscated = false,
            requireCoUiBaseName = false,
        )
        assertNotNull(standard)
        assertEquals(ContourDynamicAnimationContract.Layout.STANDARD, standard!!.layout)
        assertEquals("mTarget", standard.targetField.name)
        assertEquals("mRunning", standard.runningField?.name)
        assertEquals(listOf("start"), standard.startMethods.map { it.name })
        assertEquals("endAnimationInternal", standard.endMethod?.name)

        // Strict COUI class name check rejects arbitrary class names when requireCoUiBaseName = true.
        assertNull(
            ContourDynamicAnimationContract.resolve(
                baseClass = FakeObfuscatedCoUiDynamicAnimation::class.java,
                springClass = FakeObfuscatedCoUiSpringAnimation::class.java,
                allowAssistantScreenObfuscated = true,
                requireCoUiBaseName = true,
            ),
        )

        // Obfuscated AssistantScreen contract is disallowed when package gate is false.
        assertNull(
            ContourDynamicAnimationContract.resolve(
                baseClass = FakeObfuscatedCoUiDynamicAnimation::class.java,
                springClass = FakeObfuscatedCoUiSpringAnimation::class.java,
                allowAssistantScreenObfuscated = false,
                requireCoUiBaseName = false,
            ),
        )

        // Obfuscated AssistantScreen contract resolves f, h, e(boolean) + subclass t().
        val obf = ContourDynamicAnimationContract.resolve(
            baseClass = FakeObfuscatedCoUiDynamicAnimation::class.java,
            springClass = FakeObfuscatedCoUiSpringAnimation::class.java,
            allowAssistantScreenObfuscated = true,
            requireCoUiBaseName = false,
        )
        assertNotNull(obf)
        assertEquals(ContourDynamicAnimationContract.Layout.OBFUSCATED_ASSISTANT_SCREEN, obf!!.layout)
        assertEquals("f", obf.targetField.name)
        assertEquals("h", obf.runningField?.name)
        assertEquals(listOf("t"), obf.startMethods.map { it.name })
        assertEquals("e", obf.endMethod?.name)

        // Invalid variants or missing subclass method reject safely.
        assertNull(
            ContourDynamicAnimationContract.resolve(
                baseClass = MissingUpdateListDynamicAnimation::class.java,
                springClass = MissingUpdateListSpring::class.java,
                allowAssistantScreenObfuscated = true,
                requireCoUiBaseName = false,
            ),
        )
        assertNull(
            ContourDynamicAnimationContract.resolve(
                baseClass = WrongFieldTypeDynamicAnimation::class.java,
                springClass = WrongFieldTypeSpring::class.java,
                allowAssistantScreenObfuscated = true,
                requireCoUiBaseName = false,
            ),
        )
        assertNull(
            ContourDynamicAnimationContract.resolve(
                baseClass = FakeObfuscatedCoUiDynamicAnimation::class.java,
                springClass = MissingSpringStartMethod::class.java,
                allowAssistantScreenObfuscated = true,
                requireCoUiBaseName = false,
            ),
        )
        assertNull(
            ContourDynamicAnimationContract.resolve(
                baseClass = FakeObfuscatedCoUiDynamicAnimation::class.java,
                springClass = FakeObfuscatedCoUiDynamicAnimation::class.java,
                allowAssistantScreenObfuscated = true,
                requireCoUiBaseName = false,
            ),
        )
    }
}
