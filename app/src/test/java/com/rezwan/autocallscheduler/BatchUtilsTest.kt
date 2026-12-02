package com.rezwan.autocallscheduler

import com.rezwan.autocallscheduler.utils.BatchUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchUtilsTest {
    private fun n(s: String, cc: String = "86") = BatchUtils.normalize(s, cc)

    @Test
    fun plainChineseNumbersGetPlus86() {
        assertEquals("+8613800138000", n("13800138000"))
        assertEquals("+861062345678", n("01062345678"))
        assertEquals("+8613800138000", n("8613800138000"))
    }

    @Test
    fun keepsOwnCountryCode() {
        assertEquals("+85291234567", n("+85291234567"))
        assertEquals("+85291234567", n("0085291234567"))
        assertEquals("+12025550123", n("+12025550123"))
    }

    @Test
    fun keepsShortAndServiceCodes() {
        assertEquals("110", n("110"))
        assertEquals("10086", n("10086"))
        assertEquals("95588", n("95588"))
        assertEquals("*100*1#", n("*100*1#"))
        assertEquals("4001234567", n("4001234567"))
    }

    @Test
    fun otherDefaultCountryCode() {
        assertEquals("+85291234567", n("91234567", "852"))
        assertEquals("+442071838750", n("02071838750", "44"))
    }

    @Test
    fun parseAndValidate() {
        val l = BatchUtils.parseNumbers("138 0013 8000,\n+852-9123-4567；(010)6234 5678\n")
        assertEquals(listOf("13800138000", "+85291234567", "01062345678"), l)
        assertTrue(l.all { BatchUtils.isValidNumber(it) })
        assertFalse(BatchUtils.isValidNumber("12a45"))
        assertFalse(BatchUtils.isValidNumber("138+0013"))
        assertTrue(BatchUtils.isValidCountryCode("86"))
        assertFalse(BatchUtils.isValidCountryCode("0"))
    }
}
