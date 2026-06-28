package org.sankar.chatnow

import kotlin.test.Test
import kotlin.test.assertNotNull

class SharedLogicAndroidHostTest {

    @Test
    fun androidPlatform_hasSdkVersion() {
        val platform = AndroidPlatform()
        assertNotNull(platform.name)
    }
}