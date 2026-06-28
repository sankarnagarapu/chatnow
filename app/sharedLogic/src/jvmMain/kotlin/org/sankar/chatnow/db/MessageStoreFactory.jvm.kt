package org.sankar.chatnow.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver

actual fun createMessageStore(): MessageStore {
    val driver = JdbcSqliteDriver("jdbc:sqlite:chatnow.db")
    ChatNowDatabase.Schema.create(driver)
    return SqlDelightMessageStore(ChatNowDatabase(driver))
}
