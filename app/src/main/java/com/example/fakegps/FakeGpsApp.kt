package com.example.fakegps

import android.app.Application

class FakeGpsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        PostcardsLoader.loadAsync()
    }
}
