package com.example

import android.app.Application
import com.example.data.BandNavRepository

class BandNavApplication : Application() {

    lateinit var repository: BandNavRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = BandNavRepository(applicationContext)
    }
}
