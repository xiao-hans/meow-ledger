package com.meow.ledger

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Process
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meow.ledger.platform.AccessibilityCaptureService
import com.meow.ledger.platform.AndroidPermissionGateway
import com.meow.ledger.platform.NotificationCaptureService
import com.meow.ledger.platform.PermissionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 系统能力权限状态仪器测试。
 *
 * 仪器测试进程没有 WRITE_SECURE_SETTINGS，直接改 Settings.Secure 会抛 SecurityException。
 * 这里只读当前系统状态，再用反射调用 AndroidPermissionGateway 的私有判定方法，
 * 核对「系统开关 -> App 状态」映射；真正的开/关漏斗可在真机上用 adb shell settings put 验证。
 */
@RunWith(AndroidJUnit4::class)
class SystemPermissionInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun notificationListenerStatusMatchesSecureSetting() {
        val gateway = AndroidPermissionGateway(context)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ).orEmpty()
        val expected = enabled.contains(context.packageName)

        assertEquals("通知监听状态与 enabled_notification_listeners 不一致", expected, invokePrivate(gateway, "notificationListenerGranted"))
        assertEquals(
            "通知监听状态与 statuses() 不一致",
            expected,
            gateway.status(AndroidPermissionGateway.KEY_NOTIFICATION_LISTENER).granted,
        )
        // 服务必须在 Manifest 静态声明，权限开了也才收得到通知。
        assertServiceDeclared(NotificationCaptureService::class.java)
    }

    @Test
    fun accessibilityStatusMatchesSecureSetting() {
        val gateway = AndroidPermissionGateway(context)
        val enabled = Settings.Secure.getInt(
            context.contentResolver,
            Settings.Secure.ACCESSIBILITY_ENABLED,
            0,
        ) == 1 && Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty().contains(context.packageName)

        assertEquals("无障碍状态与 Settings.Secure 不一致", enabled, invokePrivate(gateway, "accessibilityGranted"))
        assertEquals(
            "无障碍状态与 statuses() 不一致",
            enabled,
            gateway.status(AndroidPermissionGateway.KEY_ACCESSIBILITY).granted,
        )
        assertServiceDeclared(AccessibilityCaptureService::class.java)
    }

    @Test
    fun usageStatsStatusMatchesAppOpsMode() {
        val gateway = AndroidPermissionGateway(context)
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        val expected = mode == AppOpsManager.MODE_ALLOWED

        assertEquals("使用情况访问状态与 AppOps 不一致", expected, invokePrivate(gateway, "usageStatsGranted"))
        assertEquals(
            "使用情况访问状态与 statuses() 不一致",
            expected,
            gateway.status(AndroidPermissionGateway.KEY_USAGE_STATS).granted,
        )
    }

    private fun AndroidPermissionGateway.status(key: String): PermissionStatus =
        statuses().firstOrNull { it.key == key }
            ?: throw AssertionError("statuses() 缺少权限项: $key")

    private fun assertServiceDeclared(service: Class<*>): ServiceInfo {
        val info = try {
            context.packageManager.getServiceInfo(ComponentName(context, service), 0)
        } catch (e: PackageManager.NameNotFoundException) {
            throw AssertionError("${service.simpleName} 未在 Manifest 声明", e)
        }
        assertNotNull(info)
        assertTrue("服务未启用：${service.simpleName}", info.isEnabled)
        return info
    }

    /** 反射调用私有判定，避免依赖 @VisibleForTesting 改动生产代码。 */
    private fun invokePrivate(target: Any, name: String): Boolean = try {
        val method = target.javaClass.getDeclaredMethod(name)
        method.isAccessible = true
        method.invoke(target) as Boolean
    } catch (e: ReflectiveOperationException) {
        throw AssertionError("无法反射调用 $name，请检查 PermissionGateway 实现", e)
    }
}
