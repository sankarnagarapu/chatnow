package org.sankar.chatnow

import kotlin.test.Test
import kotlin.test.assertEquals

class GreetingUtilTest {

    @Test
    fun sayHello_returnsGreetedName() {
        assertEquals("Hello, World!", sayHello("World"))
    }

    @Test
    fun sayHello_handlesEmptyString() {
        assertEquals("Hello, !", sayHello(""))
    }
}
