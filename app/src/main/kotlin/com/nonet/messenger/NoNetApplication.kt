package com.nonet.messenger

import android.app.Application
import com.nonet.messenger.di.AppContainer

class NoNetApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
