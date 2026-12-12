package com.wordlens.app.floating

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle

/**
 * 只做一件事：向系统申请截屏授权，然后把授权交给 [ScreenCaptureService] 去抓一帧。
 *
 * 悬浮球点「截图查词」→ 这里 → 系统授权框 → 服务抓图 → 主 App 识别。
 * 之所以要单独的服务：Android 14 起，MediaProjection 必须在
 * foregroundServiceType="mediaProjection" 的前台服务里用，否则直接抛 SecurityException。
 */
class ScreenCaptureActivity : Activity() {

    private val requestCode = 4711

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        if (mpm == null) {
            finish()
            return
        }
        runCatching {
            startActivityForResult(mpm.createScreenCaptureIntent(), requestCode)
        }.onFailure { finish() }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != this.requestCode) return
        if (resultCode == RESULT_OK && data != null) {
            val svc = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc)
            else startService(svc)
        }
        finish()
    }
}
