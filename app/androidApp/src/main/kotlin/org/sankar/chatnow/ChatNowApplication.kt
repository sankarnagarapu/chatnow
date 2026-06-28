package org.sankar.chatnow

import android.app.Application
import org.sankar.chatnow.auth.TokenStorage

class ChatNowApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        TokenStorage.init(this)
    }
}
