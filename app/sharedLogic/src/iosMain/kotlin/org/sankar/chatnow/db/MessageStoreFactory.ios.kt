package org.sankar.chatnow.db

import app.cash.sqldelight.driver.native.NativeSqliteDriver

actual fun createMessageStore(): MessageStore {
    val driver = NativeSqliteDriver(ChatNowDatabase.Schema, "chatnow.db")
    return SqlDelightMessageStore(ChatNowDatabase(driver))
}
