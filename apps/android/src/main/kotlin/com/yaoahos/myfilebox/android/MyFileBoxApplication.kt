package com.yaoahos.myfilebox.android

import android.app.Application
import android.app.WallpaperManager
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import com.yaoahos.myfilebox.android.ui.theme.WallpaperColorBus
import com.yaoahos.myfilebox.android.ui.theme.isSystemWallpaperChange
import com.yaoahos.myfilebox.android.ui.theme.wallpaperColorSupported
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把 WorkManager 的初始化从启动路径里摘出来。
 *
 * manifest 里移除了 `WorkManagerInitializer`（它会在 ContentProvider 阶段打开
 * Room 数据库并重排所有任务，冷启动实测占掉可观的固定开销），改为由本类提供
 * [androidx.work.Configuration]。这样 `WorkManager.getInstance()` 第一次被调用时
 * 才真正初始化——目前只有「自动同步」用到它，而那条路径本来就在后台协程里。
 *
 * 注意：必须实现 Provider，否则移除 initializer 后 `getInstance()` 会抛
 * IllegalStateException，自动同步会静默失效。
 */
class MyFileBoxApplication : Application(), androidx.work.Configuration.Provider {

    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder()
            .setMinimumLoggingLevel(Log.WARN)
            .build()

    companion object {
        private const val TAG = "MFB-THEME"
    }

    override fun onCreate() {
        super.onCreate()
        // 流代理需要 Context 启停保活前台服务（MIUI 后台网络限制）。
        com.yaoahos.myfilebox.android.data.StreamProxy.attach(this)
        // 失败提示要能区分「手机没网」和「地址填错」：这两者的底层异常完全一样，
        // 只能另外问系统当前联网状态。集中在这里装一次，各调用点不必层层传参。
        com.yaoahos.myfilebox.android.data.NetStatus.attach(this)
        attachWallpaperWatcher()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { writeCrashLog(error) }
            previous?.uncaughtException(thread, error)
        }
    }

    /**
     * 换壁纸时系统会把新的 WallpaperColors 推给已注册的监听器，这里把新种子推给
     * 主题层，前台后台都能立刻重算。
     * 门槛与动态取色共用 MIN_WALLPAPER_SDK（Android 12 / 31）；回调的 which 必须
     * 包含 FLAG_SYSTEM，否则只换锁屏壁纸也会把主色带偏。
     */
    private fun attachWallpaperWatcher() {
        if (!wallpaperColorSupported()) return
        val app = this
        val listener = WallpaperManager.OnColorsChangedListener { colors, which ->
            if (!isSystemWallpaperChange(which)) {
                Log.d(TAG, "忽略非桌面壁纸的颜色变化，which=$which")
                return@OnColorsChangedListener
            }
            WallpaperColorBus.publish(app, colors)
        }
        runCatching {
            WallpaperManager.getInstance(app)
                .addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
            Log.d(TAG, "壁纸色监听已注册")
        }.onFailure {
            Log.w(TAG, "壁纸色监听注册失败：${it.javaClass.simpleName}: ${it.message}")
        }
    }

    private fun writeCrashLog(error: Throwable) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val text = buildString {
            appendLine("MyFileBox crash $stamp")
            appendLine("version: ${BuildConfig.VERSION_NAME}")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine()
            appendLine(Log.getStackTraceString(error))
        }
        Log.e("MyFileBox", text)
        runCatching {
            File(getExternalFilesDir(null), "crash-$stamp.txt").writeText(text)
        }
        // 堆栈里可能带服务器地址/路径，只留应用私有目录，不再写公共 Downloads。
    }
}
