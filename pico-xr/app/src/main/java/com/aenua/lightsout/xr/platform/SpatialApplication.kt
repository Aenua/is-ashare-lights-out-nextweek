package com.aenua.lightsout.xr.platform

import android.app.Application
import com.aenua.lightsout.xr.mainApp
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.pico.spatial.ui.foundation.dsl.launch

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WorkbenchStore.initialize(this)
        launch(::mainApp)
    }
}
