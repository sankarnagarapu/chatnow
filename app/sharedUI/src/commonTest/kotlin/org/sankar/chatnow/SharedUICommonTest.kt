package org.sankar.chatnow

import kotlin.test.Test
import kotlin.test.assertNotNull

class SharedUICommonTest {

    @Test
    fun greeting_returnsFormattedString() {
        val greeting = Greeting()
        assertNotNull(greeting.greet())
    }
}