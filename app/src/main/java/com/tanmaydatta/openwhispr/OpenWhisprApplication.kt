package com.tanmaydatta.openwhispr

import android.app.Application
import com.google.android.material.color.DynamicColors

class OpenWhisprApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
