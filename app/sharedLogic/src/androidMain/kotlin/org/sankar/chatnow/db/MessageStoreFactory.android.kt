package org.sankar.chatnow.db

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

object MessageStoreAndroid {
    internal var context: Context? = null
    fun init(appContext: Context) { context = appContext }
}

private val sharedDriver: AndroidSqliteDriver by lazy {
    val ctx = requireNotNull(MessageStoreAndroid.context) {
        "MessageStoreAndroid.init(context) must be called before accessing the message store"
    }
    AndroidSqliteDriver(ChatNowDatabase.Schema, ctx, "chatnow.db")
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
