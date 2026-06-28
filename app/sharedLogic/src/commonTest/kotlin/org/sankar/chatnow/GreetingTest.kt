package org.sankar.chatnow

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class GreetingTest {

    @Test
    fun greet_returnsFormattedString() {
        val greeting = Greeting()
        val result = greeting.greet()
        assertNotNull(result)
        assert(result.startsWith("Hello, "))
    }

    @Test
    fun defaultServerUrl_isNotEmpty() {
        val greeting = Greeting()
        assert(greeting.defaultServerUrl.isNotBlank())
    }
}
