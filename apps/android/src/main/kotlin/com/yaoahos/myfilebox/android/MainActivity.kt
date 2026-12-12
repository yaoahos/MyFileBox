package com.yaoahos.myfilebox.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.yaoahos.myfilebox.android.ui.AppViewModel
import com.yaoahos.myfilebox.android.ui.MyFileBoxApp
import com.yaoahos.myfilebox.android.ui.installUpdateApk
import com.yaoahos.myfilebox.android.update.UpdateNotifications

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 两条边都要求真透明。
        //
        // `enableEdgeToEdge()` 默认给系统栏配的是「auto」样式：浅色主题下三键导航栏
        // 会加一层**半透明白色 scrim**（官方叫 protection scrim，防透明栏看不清）。
        // 真机上那条白带就在悬浮胶囊正下方、与屏幕等宽，看起来像「底栏下面还压着
        // 旧版的一条底栏」——用户报的就是这个。这里显式把两种模式的 scrim 都设成透明。
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        // 光设成透明还不够：Android 10+ 有「导航栏对比度保护」，系统会在透明导航栏
        // 底下再补一层 scrim。关掉它，底部才是真正的页面背景。
        // 这个属性是 API 29 才有的，低版本没有那条 scrim，也就不需要处理。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { window.isNavigationBarContrastEnforced = false }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // 点传输通知进来：进行中 → 传输页；已完成 → 直接打开那个文件。
        consumeTransferIntent(intent)
        // 上个进程留下的更新进度条不会再有下载在跑，冷启动先清掉。
        UpdateNotifications.clearStaleProgress(this)
        consumeUpdateInstallIntent(intent)
        setContent {
            MyFileBoxApp(viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeTransferIntent(intent)
        consumeUpdateInstallIntent(intent)
    }

    private fun consumeTransferIntent(intent: Intent?) {
        val taskId = intent?.getStringExtra(TransferNotifications.EXTRA_OPEN_TASK) ?: return
        intent.removeExtra(TransferNotifications.EXTRA_OPEN_TASK)
        viewModel.handleTransferNotification(taskId)
    }

    /**
     * 点「新版本已下载」通知进来：校验路径是自家缓存里的 apk 后再安装。
     * MainActivity 必须 exported，这个 extra 任何应用都能伪造，所以只认 cacheDir/updates。
     */
    private fun consumeUpdateInstallIntent(intent: Intent?) {
        val raw = intent?.getStringExtra(UpdateNotifications.EXTRA_INSTALL_APK) ?: return
        intent.removeExtra(UpdateNotifications.EXTRA_INSTALL_APK)
        UpdateNotifications.clear(this)
        viewModel.installUpdateApk(raw)
    }
}
