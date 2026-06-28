package org.sankar.chatnow

import kotlin.test.Test
import kotlin.test.assertNotNull

class SharedLogicWebTest {

    @Test
    fun jsPlatform_hasBrowserName() {
        val platform = JsPlatform()
        assertNotNull(platform.name)
    }
}