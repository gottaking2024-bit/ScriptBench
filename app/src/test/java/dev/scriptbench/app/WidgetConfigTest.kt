package dev.scriptbench.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetConfigTest {
    @Test fun legacyEmptyParameterIsAbsent() {
        assertNull(WidgetConfig("script", "").scriptParameter)
        assertNull(WidgetConfig("script", " \t\n").scriptParameter)
    }

    @Test fun suppliedParameterIsPreserved() {
        assertEquals(" USD,JPY ", WidgetConfig("script", " USD,JPY ").scriptParameter)
    }
}
