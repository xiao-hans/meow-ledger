package com.meow.ledger.platform

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** 快捷磁贴把「截屏记一笔」作为显式入口；没有截屏结果时不写入账单。 */
class ScreenCaptureTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        // 磁贴属于系统豁免的前台启动路径，直接起透明授权页，不把主界面顶到前台。
        val intent = captureLaunchIntent(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                REQUEST_CAPTURE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            runCatching { startActivityAndCollapse(pending) }
                .onFailure { runCatching { @Suppress("DEPRECATION") startActivityAndCollapse(intent) } }
        } else {
            @Suppress("DEPRECATION")
            runCatching { startActivityAndCollapse(intent) }
        }
    }

    companion object {
        const val EXTRA_ROUTE = "com.meow.ledger.route"
        const val ROUTE_CAPTURE = "capture"
        /** 截屏完成后的结果通知：只回待确认队列，不再拉起一次授权。 */
        const val ROUTE_PENDING = "pending"
        private const val REQUEST_CAPTURE = 1101
    }
}

/**
 * 磁贴唯一入口：透明授权页，不把主界面顶到前台（样本 ScreenCaptureTileService.java:39）。
 * 公开给仪器测试断言「磁贴不拉起主界面」。
 */
fun captureLaunchIntent(context: Context): Intent =
    Intent(context, ScreenCaptureActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
