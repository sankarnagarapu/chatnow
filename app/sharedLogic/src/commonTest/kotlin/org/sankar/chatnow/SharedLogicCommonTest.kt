package org.sankar.chatnow

import kotlin.test.Test
import kotlin.test.assertNotNull

class SharedLogicCommonTest {

    @Test
    fun platform_isAvailable() {
        val platform = getPlatform()
        assertNotNull(platform.name)
    }
}