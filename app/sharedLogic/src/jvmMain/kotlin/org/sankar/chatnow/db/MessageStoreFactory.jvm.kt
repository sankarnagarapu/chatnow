package org.sankar.chatnow.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver

private val sharedDriver: JdbcSqliteDriver by lazy {
    val driver = JdbcSqliteDriver("jdbc:sqlite:chatnow.db")
    ChatNowDatabase.Schema.create(driver)
    driver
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
