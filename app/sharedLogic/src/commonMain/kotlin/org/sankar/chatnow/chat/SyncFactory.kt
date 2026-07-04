package org.sankar.chatnow.chat

import org.sankar.chatnow.db.createOfflineMessageStore

fun createSyncEngine(
    webSocketClient: ChatWebSocketClient,
): SyncEngine =
    SyncEngine(
        store = createOfflineMessageStore(),
        socket = webSocketClient,
    )
