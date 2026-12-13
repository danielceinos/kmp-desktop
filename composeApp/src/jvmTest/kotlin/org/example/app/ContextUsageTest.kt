package org.example.app

import org.example.app.fluxy.ContextUsage
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tests the pure helpers behind the context usage indicator. */
class ContextUsageTest {

    @Test
    fun `fraction is zero when total is null`() {
        assertEquals(0f, ContextUsage.fraction(100, null))
    }

    @Test
    fun `fraction is zero when total is zero`() {
        assertEquals(0f, ContextUsage.fraction(100, 0))
    }

    @Test
    fun `fraction is zero when total is negative`() {
        assertEquals(0f, ContextUsage.fraction(100, -5))
    }

    @Test
    fun `fraction treats null used as zero`() {
        assertEquals(0f, ContextUsage.fraction(null, 81920))
    }

    @Test
    fun `fraction computes used over total`() {
        val fraction = ContextUsage.fraction(53377, 81920)
        assertEquals(0.6516f, fraction, 0.001f)
    }

    @Test
    fun `percentage truncates toward zero`() {
        // 53377 / 81920 = 0.6516... -> 65.16% -> truncated to 65.
        assertEquals(65, ContextUsage.percentage(53377, 81920))
    }

    @Test
    fun `percentage is zero without total`() {
        assertEquals(0, ContextUsage.percentage(100, null))
    }

    @Test
    fun `isHighUsage is false below 80 percent`() {
        assertFalse(ContextUsage.isHighUsage(0.79f))
    }

    @Test
    fun `isHighUsage is true at exactly 80 percent`() {
        assertTrue(ContextUsage.isHighUsage(0.8f))
    }

    @Test
    fun `isHighUsage is true above 80 percent`() {
        assertTrue(ContextUsage.isHighUsage(0.95f))
        assertTrue(ContextUsage.isHighUsage(1.0f))
    }

    @Test
    fun `indicator turns red at 80 percent of real context`() {
        // Real-world values: 65536 of 81920 tokens = exactly 80%.
        val fraction = ContextUsage.fraction(65536, 81920)
        assertEquals(0.8f, fraction, 0.0001f)
        assertTrue(ContextUsage.isHighUsage(fraction))
    }
}