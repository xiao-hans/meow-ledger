package com.meow.ledger

import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meow.ledger.platform.ScreenCaptureActivity
import com.meow.ledger.platform.ScreenCaptureService
import com.meow.ledger.platform.captureLaunchIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 快捷磁贴入口与首帧延迟的进程内断言：
 * - 磁贴必须直接起透明授权页，不能把 MainActivity 顶到前台（否则截到的是 App 自己）；
 * - 首帧要等状态栏退场再取，延迟常量固定为 500ms。
 * 不启动 Activity、不请求 MediaProjection，因此不需要真机授权。
 */
@RunWith(AndroidJUnit4::class)
class CaptureLaunchTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun tileLaunchIntentTargetsCaptureActivityNotMain() {
        val intent = captureLaunchIntent(context)

        assertEquals(ScreenCaptureActivity::class.java.name, intent.component?.className)
        assertNotEquals(MainActivity::class.java.name, intent.component?.className)
        assertTrue(
            "磁贴从系统启动，必须带 NEW_TASK",
            intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0,
        )
        assertEquals(
            "透明授权页必须已注册，否则磁贴点了没反应",
            ScreenCaptureActivity::class.java.name,
            intent.resolveActivity(context.packageManager)?.className,
        )
    }

    @Test
    fun statusBarSettleDelayIsHalfSecond() {
        assertEquals(500L, ScreenCaptureService.STATUS_BAR_SETTLE_MS)
    }
}
