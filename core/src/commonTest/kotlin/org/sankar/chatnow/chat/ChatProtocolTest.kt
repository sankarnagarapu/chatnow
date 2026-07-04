package org.sankar.chatnow.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.SerializationException

class ChatProtocolTest {
    @Test
    fun sendMessageUsesStableWireName() {
        val frame = ClientToServer.SendMessage(
            clientMessageId = "client-1",
            conversationId = "conversation-1",
            body = "hello",
            createdAt = 1_725_000_000_000,
        )

        assertEquals(
            """{"type":"send_message","clientMessageId":"client-1","conversationId":"conversation-1","body":"hello","createdAt":1725000000000}""",
            frame.encode(),
        )
    }

    @Test
    fun ackUsesStableWireName() {
        val frame = ServerToClient.Ack(
            clientMessageId = "client-1",
            conversationId = "conversation-1",
            serverSeq = 42,
            serverTs = 1_725_000_000_111,
        )

        assertEquals(
            """{"type":"ack","clientMessageId":"client-1","conversationId":"conversation-1","serverSeq":42,"serverTs":1725000000111}""",
            frame.encode(),
        )
    }

    @Test
    fun newMessageEncodesDefaultClientMessageId() {
        val frame = ServerToClient.NewMessage(
            id = "server-1",
            conversationId = "conversation-1",
            senderId = "user-1",
            body = "hello",
            serverSeq = 43,
            serverTs = 1_725_000_000_222,
        )

        assertEquals(
            """{"type":"new_message","id":"server-1","clientMessageId":null,"conversationId":"conversation-1","senderId":"user-1","body":"hello","serverSeq":43,"serverTs":1725000000222}""",
            frame.encode(),
        )
    }

    @Test
    fun receiptStatusUsesStableWireName() {
        val frame = ServerToClient.Receipt(
            conversationId = "conversation-1",
            userId = "user-2",
            status = ReceiptStatus.READ,
            upToSeq = 44,
            serverTs = 1_725_000_000_333,
        )

        assertEquals(
            """{"type":"receipt","conversationId":"conversation-1","userId":"user-2","status":"read","upToSeq":44,"serverTs":1725000000333}""",
            frame.encode(),
        )
    }

    @Test
    fun decodeIgnoresUnknownFields() {
        val frame = decodeServerFrame(
            """{"type":"ack","clientMessageId":"client-1","conversationId":"conversation-1","serverSeq":42,"serverTs":1725000000111,"extra":"ignored"}""",
        )

        assertEquals(
            ServerToClient.Ack(
                clientMessageId = "client-1",
                conversationId = "conversation-1",
                serverSeq = 42,
                serverTs = 1_725_000_000_111,
            ),
            frame,
        )
    }

    @Test
    fun decodeRejectsUnknownFrameTypes() {
        assertFailsWith<SerializationException> {
            decodeServerFrame("""{"type":"typing_indicator","conversationId":"conversation-1"}""")
        }
    }
}
