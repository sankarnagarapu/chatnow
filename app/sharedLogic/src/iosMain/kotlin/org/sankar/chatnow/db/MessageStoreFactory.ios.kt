package org.sankar.chatnow.db

import app.cash.sqldelight.driver.native.NativeSqliteDriver

private val sharedDriver: NativeSqliteDriver by lazy {
    NativeSqliteDriver(ChatNowDatabase.Schema, "chatnow.db")
}

private val sharedDatabase: ChatNowDatabase by lazy {
    ChatNowDatabase(sharedDriver)
}

actual fun createMessageStore(): MessageStore {
    return SqlDelightMessageStore(sharedDatabase)
}

actual fun createOfflineMessageStore(): OfflineMessageStore {
    return SqlDelightOfflineMessageStore(sharedDatabase)
}
