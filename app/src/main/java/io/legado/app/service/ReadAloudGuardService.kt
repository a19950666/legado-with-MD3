package io.legado.app.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import io.legado.app.R
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.NotificationId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 朗读守护服务
 * 用于在卓易通等环境下监控朗读服务，防止被杀后台
 */
class ReadAloudGuardService : Service() {

    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.Default + serviceJob)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppLog.put("朗读守护服务启动")
        startGuard()
        return START_STICKY
    }

    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        // 持有 WakeLock,防止系统休眠中断朗读
        runCatching {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "legado:ReadAloudGuardService"
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onFailure {
            AppLog.put("守护服务获取 WakeLock 失败: ${it.message}")
        }
        // 启动前台服务 - 使用 NotificationCompat 和正确的通知渠道
        val notification = NotificationCompat.Builder(this, AppConst.channelIdReadAloud)
            .setContentTitle(getString(R.string.read_aloud))
            .setContentText(getString(R.string.read_aloud_s))
            .setSmallIcon(R.drawable.ic_volume_up)
            .setOngoing(true)
            .build()
        // Android 10+ 需要指定 foregroundServiceType
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NotificationId.ReadAloudGuard,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NotificationId.ReadAloudGuard, notification)
            }
        } catch (e: Exception) {
            AppLog.put("守护服务启动前台通知失败: ${e.message}")
            stopSelf()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (wakeLock?.isHeld == true) {
            runCatching { wakeLock?.release() }
        }
        serviceJob.cancel()
    }

    private fun startGuard() {
        serviceScope.launch {
            while (isActive) {
                delay(5000) // 每5秒检查一次
                if (!BaseReadAloudService.isRun) {
                    // 主朗读服务已停止,守护服务无需继续运行
                    AppLog.put("朗读主服务已停止,守护服务自动退出")
                    stopSelf()
                    break
                }
            }
        }
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, ReadAloudGuardService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ReadAloudGuardService::class.java)
            context.stopService(intent)
        }
    }
}
