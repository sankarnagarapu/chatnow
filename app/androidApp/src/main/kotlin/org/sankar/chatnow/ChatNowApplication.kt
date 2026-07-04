package org.sankar.chatnow

import android.app.Application
import org.sankar.chatnow.auth.TokenStorage
import org.sankar.chatnow.contacts.ContactReaderAndroid
import org.sankar.chatnow.db.MessageStoreAndroid

class ChatNowApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        TokenStorage.init(this)
        ContactReaderAndroid.init(this)
        MessageStoreAndroid.init(this)
    }
}
