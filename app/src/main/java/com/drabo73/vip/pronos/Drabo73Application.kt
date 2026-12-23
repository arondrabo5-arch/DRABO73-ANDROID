package com.drabo73.vip.pronos

import android.app.Application
import com.drabo73.vip.pronos.data.local.DraboDatabase
import com.drabo73.vip.pronos.data.local.PreferencesManager

class Drabo73Application : Application() {

    lateinit var preferencesManager: PreferencesManager
        private set

    val database: DraboDatabase by lazy {
        DraboDatabase.getDatabase(this)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        preferencesManager = PreferencesManager(this)
    }

    companion object {
        lateinit var instance: Drabo73Application
            private set
    }
}
