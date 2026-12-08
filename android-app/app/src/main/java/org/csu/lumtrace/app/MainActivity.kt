package org.csu.lumtrace.app

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import org.csu.lumtrace.app.ui.nav.AppNavHost
import org.csu.lumtrace.app.ui.theme.LumTraceTheme

private const val REQ_LOCAL_NETWORK = 1001

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestLocalNetworkPermissionIfNeeded()
        setContent {
            LumTraceTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppNavHost()
                }
            }
        }
    }

    /**
     * Android 16 起引入本地网络保护，targetSdk 37 的应用访问局域网服务
     * （如模拟器宿主机 10.0.2.2）需要 ACCESS_LOCAL_NETWORK 运行时权限，
     * 未授权时系统会静默丢弃连接，表现为网络超时。
     */
    private fun requestLocalNetworkPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < 36) return
        val granted = ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.ACCESS_LOCAL_NETWORK
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermissions(
                arrayOf(android.Manifest.permission.ACCESS_LOCAL_NETWORK),
                REQ_LOCAL_NETWORK
            )
        }
    }
}