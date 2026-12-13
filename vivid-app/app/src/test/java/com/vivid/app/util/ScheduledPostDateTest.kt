package com.vivid.app.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ScheduledPostDateTest {
    private lateinit var originalTz: TimeZone

    @Before fun setUp() {
        originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("America/Mexico_City"))
    }

    @After fun tearDown() {
        TimeZone.setDefault(originalTz)
    }

    @Test fun `combine takes UTC date fields and local time`() {
        // 2026-03-15 00:00 UTC -> en México (UTC-6) aún es 14 de marzo 18:00,
        // pero la fecha elegida debe ser 15; la hora va en horario local.
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.MARCH, 15, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val result = combineScheduledDateTime(utc.timeInMillis, hour = 9, minute = 30)
        val local = Calendar.getInstance().apply { timeInMillis = result }
        assertEquals(2026, local.get(Calendar.YEAR))
        assertEquals(Calendar.MARCH, local.get(Calendar.MONTH))
        assertEquals(15, local.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, local.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, local.get(Calendar.MINUTE))
        assertEquals(0, local.get(Calendar.SECOND))
    }
}
