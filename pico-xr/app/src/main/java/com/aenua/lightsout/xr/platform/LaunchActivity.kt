package com.aenua.lightsout.xr.platform

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class LaunchActivity : SpatialLaunchActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 在 Shared Space 首页启动时提前完成新设备手部追踪权限授权，避免首次进入 Full Space Stage 时被系统权限弹窗打断挂起
        if (ContextCompat.checkSelfPermission(this, PERM_HAND_TRACKING) != PackageManager.PERMISSION_GRANTED) {
            runCatching {
                ActivityCompat.requestPermissions(this, arrayOf(PERM_HAND_TRACKING), REQ_HAND_TRACKING_PERM)
            }
        }
        consumeLaunchDeepLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeLaunchDeepLink(intent)
    }

    private fun consumeLaunchDeepLink(intent: Intent?) {
        val tab = intent?.getStringExtra("start_tab")?.trim().orEmpty()
        if (tab.isNotEmpty()) {
            val stock = intent?.getStringExtra("start_stock")?.trim()?.takeIf { it.isNotEmpty() }
            val openReport = intent?.getBooleanExtra("start_report", false) == true
            intent?.removeExtra("start_tab")
            intent?.removeExtra("start_stock")
            intent?.removeExtra("start_report")
            WorkbenchStore.enqueueDeepLinkNavigation(
                targetTab = tab,
                stockSymbol = stock,
                openLatestReport = openReport,
            )
        }
    }

    companion object {
        const val PERM_HAND_TRACKING = "com.picovr.permission.HAND_TRACKING"
        private const val REQ_HAND_TRACKING_PERM = 6088
    }
}
