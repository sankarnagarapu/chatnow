package org.sankar.chatnow

import kotlin.test.Test
import kotlin.test.assertNotNull

class SharedLogicDesktopTest {

    @Test
    fun jvmPlatform_hasJavaVersion() {
        val platform = JVMPlatform()
        assertNotNull(platform.name)
        assert(platform.name.startsWith("Java "))
    }
}