package org.sankar.chatnow.db

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

object MessageStoreAndroid {
    internal var context: Context? = null
    fun init(appContext: Context) { context = appContext }
}

actual fun createMessageStore(): MessageStore {
    val ctx = requireNotNull(MessageStoreAndroid.context) {
        "MessageStoreAndroid.init(context) must be called before accessing the message store"
    }
    val driver = AndroidSqliteDriver(ChatNowDatabase.Schema, ctx, "chatnow.db")
    return SqlDelightMessageStore(ChatNowDatabase(driver))
}
