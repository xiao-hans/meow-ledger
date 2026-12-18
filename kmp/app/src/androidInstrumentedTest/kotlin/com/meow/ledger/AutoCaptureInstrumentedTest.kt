package com.meow.ledger

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meow.ledger.platform.AccessibilityCaptureService
import com.meow.ledger.platform.CandidateQueue
import com.meow.ledger.platform.CaptureBridge
import com.meow.ledger.platform.NotificationCaptureService
import com.meow.ledger.platform.ScreenCaptureActivity
import com.meow.ledger.shared.auto.CaptureConsentOutcome
import com.meow.ledger.shared.auto.SOURCE_ACCESSIBILITY
import com.meow.ledger.shared.auto.SOURCE_NOTIFICATION
import com.meow.ledger.shared.auto.SOURCE_OCR
import com.meow.ledger.shared.auto.SOURCE_SCREENSHOT
import com.meow.ledger.shared.auto.billSourceOf
import com.meow.ledger.shared.auto.decideCaptureConsent
import com.meow.ledger.shared.auto.dedupKey
import com.meow.ledger.shared.auto.digest
import com.meow.ledger.shared.auto.parseRaw
import com.meow.ledger.shared.auto.shouldLaunchCaptureConsent
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Field

/**
 * 自动记账三路采集的「进程内 + 纯函数」仪器测试：
 * - 通知/无障碍服务用合成事件直接调用回调，不绑定系统服务；
 * - 金额识别、去重键、来源映射、截屏授权判定都走生产代码本身；
 * - 不启动 Activity、不请求真实权限，因此不需要 Espresso 或 ActivityScenario。
 */
@RunWith(AndroidJUnit4::class)
class AutoCaptureInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun clearCandidates() {
        CandidateQueue.drain()
        resetThrottle(AccessibilityCaptureService())
    }

    @Test
    fun notificationParserExtractsAmountAndSourceAndSkipsEmptyNotification() {
        val postTime = 1_700_000_000_000L
        val extras = Bundle().apply {
            putCharSequence(Notification.EXTRA_TITLE, "支付宝")
            putCharSequence(Notification.EXTRA_TEXT, "付款 ¥12.50 星巴克")
        }
        val notification = Notification().apply { this.extras = extras }
        val sbn = StatusBarNotification(
            "com.eg.android.AlipayGphone", null, 1, null,
            android.os.Process.myUid(), android.os.Process.myPid(), 0,
            notification, android.os.Process.myUserHandle(), postTime,
        )
        NotificationCaptureService().onNotificationPosted(sbn)

        val candidates = CandidateQueue.drain()
        assertEquals(1, candidates.size)
        val candidate = candidates.first()
        assertEquals(SOURCE_NOTIFICATION, candidate.source)
        assertEquals("com.eg.android.AlipayGphone", candidate.sourceApp)
        assertEquals("支付宝", candidate.title)
        assertEquals(postTime, candidate.occurredAt)

        val parsed = parseRaw(candidate.text, candidate.source)
        assertNotNull(parsed)
        assertEquals(1_250L, parsed!!.money)
        assertEquals(TYPE_EXPENSE, parsed.type)
        assertEquals(1L, billSourceOf(candidate.source)) // source=1 通知

        val empty = Notification().apply { this.extras = Bundle() }
        NotificationCaptureService().onNotificationPosted(
            StatusBarNotification(
                "com.eg.android.AlipayGphone", null, 2, null,
                android.os.Process.myUid(), android.os.Process.myPid(), 0,
                empty, android.os.Process.myUserHandle(), postTime + 1,
            ),
        )
        assertTrue("空通知不应进入待确认队列", CandidateQueue.drain().isEmpty())
    }

    @Test
    fun accessibilityCollectorExtractsWindowTextWithSourceTwoDedupKeyAndThrottle() {
        val service = AccessibilityCaptureService()
        service.onAccessibilityEvent(
            eventAt(
                eventTime = 5_000L,
                text = "微信支付 ¥36.00 肯德基",
                className = "com.tencent.mm.ui.PayActivity",
                pkg = "com.tencent.mm",
            ),
        )

        val candidates = CandidateQueue.drain()
        assertEquals(1, candidates.size)
        val candidate = candidates.first()
        assertEquals(SOURCE_ACCESSIBILITY, candidate.source)
        assertEquals("com.tencent.mm", candidate.sourceApp)
        assertEquals("com.tencent.mm.ui.PayActivity", candidate.title)
        assertEquals(5_000L, candidate.occurredAt)

        val parsed = parseRaw(candidate.text, candidate.source)
        assertNotNull(parsed)
        assertEquals(3_600L, parsed!!.money)
        assertEquals(5L, billSourceOf(candidate.source)) // source=5 无障碍自动记账
        val key = dedupKey(candidate.sourceApp, parsed.money, candidate.occurredAt, parsed.merchant)
        assertEquals(
            "同一 60 秒桶内应为同一去重键",
            key,
            dedupKey("com.tencent.mm", 3_600L, 5_000L, parsed.merchant),
        )
        assertNotEquals(
            "跨 60 秒桶应生成不同去重键",
            key,
            dedupKey("com.tencent.mm", 3_600L, 65_000L, parsed.merchant),
        )

        // 800ms 内同一包名的后续事件被丢；超过窗口后可再次采集。
        service.onAccessibilityEvent(eventAt(5_700L, "重复文本", pkg = "com.tencent.mm"))
        assertTrue("节流窗口内的事件不应入队", CandidateQueue.drain().isEmpty())
        service.onAccessibilityEvent(eventAt(5_800L, "另一笔 ¥1 星巴克", pkg = "com.tencent.mm"))
        assertEquals(1, CandidateQueue.drain().size)
        // 不同包名独立节流。
        service.onAccessibilityEvent(eventAt(5_100L, "另一应用 ¥2 便利店", pkg = "com.eg.android.AlipayGphone"))
        assertEquals(1, CandidateQueue.drain().size)
    }

    @Test
    fun screenshotOcrParsesFakeTextWithoutRealPermission() {
        val raw = "订单详情 商户:深夜食堂 合计¥88.50 支付成功"
        val parsed = parseRaw(raw, SOURCE_OCR, preferAfterMoney = true)
        assertNotNull(parsed)
        assertEquals(8_850L, parsed!!.money)
        assertEquals(TYPE_EXPENSE, parsed.type)
        assertEquals(7L, billSourceOf(SOURCE_OCR))
        assertNull("无金额文本不应解析出账单", parseRaw("欢迎使用", SOURCE_OCR))

        CaptureBridge.submitScreenCapture(raw, 6_000L)
        val candidates = CandidateQueue.drain()
        assertEquals(1, candidates.size)
        assertEquals(SOURCE_SCREENSHOT, candidates.first().source)
        assertEquals(6L, billSourceOf(SOURCE_SCREENSHOT))
    }

    @Test
    fun incomeExpenseDedupDigestAndConsentAreDeterministic() {
        val income = parseRaw("收款 ¥88.50 来自张三", SOURCE_NOTIFICATION)
        assertNotNull(income)
        assertEquals(TYPE_INCOME, income!!.type)
        assertEquals(8_850L, income.money)

        assertEquals(digest("abc"), digest("abc"))
        assertNotEquals(digest("abc"), digest("abd"))
        assertEquals(1L, billSourceOf(SOURCE_NOTIFICATION))
        assertEquals(0L, billSourceOf("unknown"))

        assertEquals(
            CaptureConsentOutcome.START_SERVICE,
            decideCaptureConsent(resultOk = true, hasData = true, serviceStarted = true),
        )
        assertEquals(
            CaptureConsentOutcome.NOTIFY_DENIED,
            decideCaptureConsent(resultOk = true, hasData = true, serviceStarted = false),
        )
        assertTrue(shouldLaunchCaptureConsent(false))
        assertFalse(shouldLaunchCaptureConsent(true))

        val intent = android.content.Intent(context, ScreenCaptureActivity::class.java)
        assertNotNull("ScreenCaptureActivity 未在 Manifest 声明", intent.resolveActivity(context.packageManager))
    }

    /** 合成一条带文本的无障碍事件；直接用事件自带文本，避免依赖真实窗口节点。 */
    private fun eventAt(
        eventTime: Long,
        text: String,
        className: String = "android.widget.TextView",
        pkg: String,
    ): AccessibilityEvent = AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED).apply {
        packageName = pkg
        this.className = className
        this.eventTime = eventTime
        this.text.add(text)
    }

    /** 直接重置私有节流表，用例之间不共享状态；不修改生产代码。 */
    private fun resetThrottle(service: AccessibilityCaptureService) {
        val field: Field = AccessibilityCaptureService::class.java.getDeclaredField("lastAt")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (field.get(service) as MutableMap<String, Long>).clear()
    }
}
