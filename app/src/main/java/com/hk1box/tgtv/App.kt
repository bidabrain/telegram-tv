package com.hk1box.tgtv

import android.app.Application
import com.hk1box.tgtv.tg.Tg

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Tg.init(this)
    }
}
