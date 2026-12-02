package com.karuhundeveloper.androidvps

import android.app.Application
import com.karuhundeveloper.androidvps.core.ServerController

class AndroidVpsApp : Application() {
    lateinit var controller: ServerController
        private set

    override fun onCreate() {
        super.onCreate()
        controller = ServerController(this)
    }
}
