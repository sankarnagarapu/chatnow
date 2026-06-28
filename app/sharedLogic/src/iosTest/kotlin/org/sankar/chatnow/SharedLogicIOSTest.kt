package org.sankar.chatnow

import kotlin.test.Test
import kotlin.test.assertNotNull

class SharedLogicIOSTest {

    @Test
    fun iosPlatform_hasSystemName() {
        val platform = IOSPlatform()
        assertNotNull(platform.name)
    }
}