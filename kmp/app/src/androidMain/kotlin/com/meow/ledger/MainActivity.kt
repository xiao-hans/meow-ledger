package com.meow.ledger

import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.meow.ledger.platform.AndroidPermissionGateway
import com.meow.ledger.platform.BillAlarmReceiver
import com.meow.ledger.platform.ExternalImageIntake
import com.meow.ledger.platform.PermissionStatus
import com.meow.ledger.platform.ScreenCaptureActivity
import com.meow.ledger.platform.ScreenCaptureTileService
import com.meow.ledger.shared.auto.BASE_PERMISSION_KEYS
import com.meow.ledger.shared.auto.DEFAULT_WEBVIEW_URL
import com.meow.ledger.shared.auto.DeepLinkTarget
import com.meow.ledger.shared.auto.KEY_PERMISSION_INTRO_SHOWN
import com.meow.ledger.shared.auto.SettingsStore
import com.meow.ledger.shared.auto.isAllowedWebViewUrl
import com.meow.ledger.shared.auto.parseDeepLink
import com.meow.ledger.shared.auto.parseExplicitRoute
import com.meow.ledger.shared.manage.QqAuth
import com.meow.ledger.ui.AppGraph
import com.meow.ledger.ui.EntryHost
import com.meow.ledger.ui.MeowApp
import com.meow.ledger.ui.PermissionItem

class MainActivity : ComponentActivity() {
    private val permissions = mutableStateOf(emptyList<PermissionItem>())
    private val target = mutableStateOf(DeepLinkTarget(DeepLinkTarget.Kind.MAIN))
    private lateinit var gateway: AndroidPermissionGateway
    private lateinit var host: EntryHost
    private var feedbackTone: ToneGenerator? = null
    private val permissionIntroState = MutableStateFlow(false)
    private var guidedKeys = emptyList<String>()
    private var guidedIndex = 0
    /** 逐项申请完全权限的流程是否在进行；拒绝也算处理完。 */
    private var fullPermissionTour = false
    private var launchSeq = 0L
    /** 已处理过的外部图片 URI，避免配置变更重放同一张图。 */
    private var lastExternalImage: String? = null
    /** 首次引导主动拉起 runtime 弹窗；其回调处理完即放行，页内单项申请不触发。 */
    private var introRuntimeLaunched = false
    private lateinit var scanLauncher: ActivityResultLauncher<Intent>
    private var pendingScanResult: ((String) -> Unit)? = null

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permissions.value = gateway.statuses().map(::toItem)
            if (fullPermissionTour) {
                startFullPermissionTour()
            } else if (introRuntimeLaunched) {
                introRuntimeLaunched = false
                finishPermissionIntro()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        scanLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val code = result.data?.getStringExtra("code") ?: result.data?.dataString
            if (result.resultCode == RESULT_OK && !code.isNullOrBlank()) handleScannedCode(code)
        }
        gateway = AndroidPermissionGateway(this)
        permissionIntroState.value = SettingsStore(AppGraph.database).flag(KEY_PERMISSION_INTRO_SHOWN, false)
        permissions.value = gateway.statuses().map(::toItem)
        host = object : EntryHost {
            override fun permissions(): List<PermissionItem> = permissions.value

            override fun requestBasePermissions() {
                fullPermissionTour = false
                val missing = gateway.missingRuntimePermissions().toTypedArray()
                if (missing.isEmpty()) {
                    permissions.value = gateway.statuses().map(::toItem)
                    finishPermissionIntro()
                } else {
                    introRuntimeLaunched = true
                    requestPermissions.launch(missing)
                }
            }

            override fun requestFullPermissions() {
                fullPermissionTour = true
                val missing = gateway.missingRuntimePermissions().toTypedArray()
                if (missing.isEmpty()) {
                    permissions.value = gateway.statuses().map(::toItem)
                    startFullPermissionTour()
                } else {
                    introRuntimeLaunched = true
                    requestPermissions.launch(missing)
                }
            }

            override fun requestPermission(key: String) {
                val runtime = when (key) {
                    AndroidPermissionGateway.KEY_NOTIFICATION ->
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            android.Manifest.permission.POST_NOTIFICATIONS
                        } else null
                    AndroidPermissionGateway.KEY_MEDIA_IMAGES ->
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            android.Manifest.permission.READ_MEDIA_IMAGES
                        } else null
                    AndroidPermissionGateway.KEY_CAMERA -> android.Manifest.permission.CAMERA
                    else -> null
                }
                if (runtime != null && !gateway.missingRuntimePermissions().contains(runtime)) {
                    permissions.value = gateway.statuses().map(::toItem)
                } else if (runtime != null) {
                    requestPermissions.launch(arrayOf(runtime))
                } else {
                    gateway.openSettings(key)
                }
            }

            override val permissionIntroState: StateFlow<Boolean> =
                this@MainActivity.permissionIntroState

            override fun permissionIntroSeen(): Boolean =
                SettingsStore(AppGraph.database).flag(KEY_PERMISSION_INTRO_SHOWN, false)

            override fun markPermissionIntroSeen() = finishPermissionIntro()

            override fun openSettings(key: String) = gateway.openSettings(key)

            override fun startGuidedSettings() {
                guidedKeys = gateway.statuses()
                    .filter { !it.granted && it.actionable }
                    .map { it.key }
                guidedIndex = 0
                openNextGuidedSetting()
            }

            /** 没有内置扫码组件：尝试系统扫码，结果通过回调回填「加入账本」输入框。 */
            override fun openScan(onResult: (String) -> Unit): String {
                pendingScanResult = onResult
                return runCatching {
                    scanLauncher.launch(
                        Intent("com.google.zxing.client.android.SCAN").addCategory(Intent.CATEGORY_DEFAULT),
                    )
                    "已打开系统扫码；也可以在「加入账本」粘贴邀请码。"
                }.getOrDefault("没有可用的扫码应用，请手动粘贴邀请码")
            }

            /**
             * 外部网页：先由 shared 的白名单纯函数校验，再决定能否 ACTION_VIEW。
             * 未通过校验（http、userinfo、形似域名、任意第三方 URL）一律不打开浏览器，
             * 只回 App 内帮助页，避免 meowledger://webview 变成开放重定向。
             */
            override fun openWebView(url: String, allowed: Boolean): String {
                if (!allowed || !isAllowedWebViewUrl(url)) {
                    return "链接不在允许的官方域名内，已打开 App 内帮助与协议。"
                }
                val safe = runCatching { Uri.parse(url) }.getOrNull()
                val opened = if (safe != null && safe.scheme.equals("https", ignoreCase = true)) {
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, safe).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    }.getOrDefault(false)
                } else {
                    false
                }
                return if (opened) "已在浏览器打开帮助与协议；返回后继续记账。" else "没有可用的浏览器，已打开 App 内帮助页。"
            }

            override fun openTicket(): String = "已打开票据识别，选图或粘贴文本后结果只进待确认队列。"

            /**
             * QQ 授权：装了 QQ 先试 `mqq://`，否则走 Web 授权页。
             * 两条都失败就回一句人话，让用户改用「粘贴授权回调」。
             */
            override fun openQqAuth(url: String): String {
                val mqq = runCatching {
                    startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(com.meow.ledger.shared.manage.QqAuth.mqqUrl()))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    true
                }.getOrDefault(false)
                if (mqq) return "已请求打开 QQ；授权后回到本页。"
                val web = runCatching {
                    startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    true
                }.getOrDefault(false)
                return if (web) {
                    "已打开 QQ 授权网页；授权后回到本页。"
                } else {
                    "没有可用的浏览器或 QQ 客户端，请复制授权回调串粘贴到下方。"
                }
            }

            /** 旧版支付回调：只记录状态说明，不识别订单或会员权益。 */
            override fun openPaymentCallback(result: String): String {
                val status = com.meow.ledger.shared.auto.paymentStatusOf(result)
                runCatching {
                    Unit
                }
                return status
            }

            override fun startScreenCapture(): String = runCatching {
                if (ScreenCaptureActivity.launch(this@MainActivity)) {
                    "已请求截屏授权；授权后只抓一帧，识别结果进入待确认队列。"
                } else {
                    "无法打开截屏授权，请稍后重试或改用票据识别。"
                }
            }.getOrDefault("当前系统不允许截屏，已打开待确认队列，可改用票据识别。")

            /** 快捷设置磁贴：API 33+ 走系统请求，其余给手动路径。 */
            override fun requestAddCaptureTile(): String {
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
                    return "当前系统不支持一键添加磁贴，请下拉通知栏 → 编辑快捷设置 → 添加「截屏记一笔」。"
                }
                val manager = getSystemService(android.app.StatusBarManager::class.java)
                    ?: return "当前系统不支持一键添加磁贴，请下拉通知栏 → 编辑快捷设置 → 添加「截屏记一笔」。"
                val component = android.content.ComponentName(
                    this@MainActivity,
                    ScreenCaptureTileService::class.java,
                )
                val requested = runCatching {
                    manager.requestAddTileService(
                        component,
                        getString(com.meow.ledger.R.string.capture_service_title),
                        android.graphics.drawable.Icon.createWithResource(
                            this@MainActivity,
                            com.meow.ledger.R.drawable.ic_tile,
                        ),
                        mainExecutor,
                    ) { result ->
                        if (result != android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
                            runCatching {
                                Toast.makeText(
                                    this@MainActivity,
                                    "没能自动添加磁贴，请下拉通知栏 → 编辑快捷设置 → 添加「截屏记一笔」。",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }
                }.isSuccess
                return if (requested) {
                    "已请求添加「截屏记一笔」磁贴；系统会弹确认框。"
                } else {
                    "当前系统不支持一键添加磁贴，请下拉通知栏 → 编辑快捷设置 → 添加「截屏记一笔」。"
                }
            }

            /**
             * 把小组件固定到桌面。`requestPinAppWidget` 会弹系统自己的确认框，
             * 用户点「添加」才算成功；桌面不支持固定时回一句手动路径。
             *
             * 这里不传 successCallback：系统固定成功后自己按 `android:configure`
             * 拉起 [WidgetConfigActivity] 并带上真实的 appWidgetId。预选的种类和尺寸
             * 先写进设置，配置页读到就当作默认值，用户仍可改。
             */
            override fun pinWidget(kind: String, size: String): String {
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) {
                    return "当前系统不支持应用内固定组件，请长按桌面 → 小组件 → 喵啊记账。"
                }
                val manager = android.appwidget.AppWidgetManager.getInstance(this@MainActivity)
                if (!manager.isRequestPinAppWidgetSupported) {
                    return "桌面不支持应用内固定组件，请长按桌面 → 小组件 → 喵啊记账。"
                }
                runCatching {
                    val store = com.meow.ledger.shared.auto.SettingsStore(AppGraph.database)
                    store.setText(com.meow.ledger.shared.manage.KEY_WIDGET_PIN_KIND, kind)
                    store.setText(com.meow.ledger.shared.manage.KEY_WIDGET_PIN_SIZE, size)
                }
                val provider = android.content.ComponentName(
                    this@MainActivity,
                    com.meow.ledger.platform.AppWidgetReceiver::class.java,
                )
                val requested = runCatching { manager.requestPinAppWidget(provider, null, null) }
                    .getOrDefault(false)
                return if (requested) {
                    "已在桌面弹出确认框；点「添加」后组件才会出现。"
                } else {
                    "没能请求固定组件，请长按桌面 → 小组件 → 喵啊记账。"
                }
            }

            /** 写账/删账/调拨后立刻刷新桌面组件，避免桌面数字滞后。 */
            override fun refreshWidgets() {
                com.meow.ledger.platform.AppWidgetReceiver.refresh(this@MainActivity)
            }

            /** 周期账增删改后重建闹钟；不重建就要等下次启动才生效。 */
            override fun rescheduleReminders() {
                runCatching { com.meow.ledger.platform.RemindScheduler.scheduleAll(this@MainActivity) }
            }

            override fun updateSystemBars(dark: Boolean) {
                if (isFinishing || isDestroyed) return
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }

            override fun bookkeepingFeedback(sound: Boolean, haptics: Boolean) {
                if (isFinishing || isDestroyed) return
                val feedbackView = window.decorView
                if (!feedbackView.hasWindowFocus()) return
                if (sound) {
                    runCatching {
                        val tone = feedbackTone ?: ToneGenerator(AudioManager.STREAM_SYSTEM, 50)
                            .also { feedbackTone = it }
                        tone.startTone(ToneGenerator.TONE_PROP_ACK, 60)
                    }.onFailure {
                        runCatching { feedbackTone?.release() }
                        feedbackTone = null
                    }
                }
                if (haptics) {
                    runCatching {
                        feedbackView.performHapticFeedback(
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                                HapticFeedbackConstants.CONFIRM
                            } else {
                                HapticFeedbackConstants.VIRTUAL_KEY
                            },
                        )
                    }
                }
            }

            /** 平台 BiometricPrompt 只在 API 28+ 可用；26–27 直接回退口令。 */
            override fun biometricAvailable(): Boolean =
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) {
                    false
                } else {
                    runCatching {
                        val manager = getSystemService(android.hardware.biometrics.BiometricManager::class.java)
                        manager?.canAuthenticate(
                            android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK,
                        ) == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
                    }.getOrDefault(false)
                }

            override fun requestBiometricUnlock(onResult: (Boolean) -> Unit) {
                if (!biometricAvailable() || isFinishing) {
                    onResult(false)
                    return
                }
                runCatching {
                    val prompt = android.hardware.biometrics.BiometricPrompt.Builder(this@MainActivity)
                        .setTitle("解锁喵啊记账")
                        .setSubtitle("验证指纹或面容；取消后仍可输入口令")
                        .setNegativeButton("用口令", mainExecutor) { _, _ -> onResult(false) }
                        .build()
                    val signal = android.os.CancellationSignal()
                    prompt.authenticate(
                        signal,
                        mainExecutor,
                        object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(
                                result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult,
                            ) {
                                onResult(true)
                            }

                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                onResult(false)
                            }
                            // onAuthenticationFailed：手指未匹配但弹窗仍开着，等用户重试，不回调失败。
                        },
                    )
                }.onFailure { onResult(false) }
            }
        }
        AppGraph.permissionHost = host
        target.value = targetFrom(intent)
        consumeExternalImage(intent)
        setContent {
            MeowApp(
                initialTarget = target.value,
                entryHost = host,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        target.value = targetFrom(intent)
        consumeExternalImage(intent)
    }

    /** 外部分享/打开的图片：复制 + 识别后进待确认队列，结果用 Toast 说明。 */
    private fun consumeExternalImage(intent: Intent?) {
        val uri = ExternalImageIntake.extract(intent) ?: return
        if (uri == lastExternalImage) return
        lastExternalImage = uri
        ExternalImageIntake.handle(this, uri) { message ->
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 回前台时同步桌面小组件的今日收支；只处理真正离开过本页的返回。
        com.meow.ledger.platform.AppWidgetReceiver.refresh(this)
        if (::gateway.isInitialized) {
            permissions.value = gateway.statuses().map(::toItem)
        }
    }

    override fun onRestart() {
        super.onRestart()
        if (::gateway.isInitialized) {
            permissions.value = gateway.statuses().map(::toItem)
            if (guidedKeys.isNotEmpty() && guidedIndex < guidedKeys.size) {
                val key = guidedKeys[guidedIndex]
                if (gateway.statuses().firstOrNull { it.key == key }?.granted == true) {
                    guidedIndex++
                    openNextGuidedSetting()
                }
            }
        }
    }

    override fun onStop() {
        runCatching { feedbackTone?.release() }
        feedbackTone = null
        super.onStop()
    }

    /** 完全权限：只拉起第一项可选系统设置；用户处理完返回即放行，不串联厂商设置页。 */
    private fun startFullPermissionTour() {
        val optional = gateway.statuses()
            .filter { !it.granted && it.actionable && it.key !in BASE_PERMISSION_KEYS }
        if (optional.isEmpty()) {
            finishPermissionIntro()
            return
        }
        finishPermissionIntro()
        gateway.openSettings(optional.first().key)
    }

    private fun openNextGuidedSetting() {
        if (guidedIndex < guidedKeys.size) gateway.openSettings(guidedKeys[guidedIndex])
    }

    private fun finishPermissionIntro() {
        fullPermissionTour = false
        introRuntimeLaunched = false
        guidedKeys = emptyList()
        guidedIndex = 0
        SettingsStore(AppGraph.database).setFlag(KEY_PERMISSION_INTRO_SHOWN, true)
        permissionIntroState.value = true
    }

    private fun handleScannedCode(code: String) {
        pendingScanResult?.invoke(code.trim())
        pendingScanResult = null
        com.meow.ledger.ui.AppGraph.scanResult = code.trim()
        // 只导航，不再走 SCAN 目标：SCAN 会让入口壳重新拉起扫码器，用户会陷在扫码界面。
        target.value = DeepLinkTarget(DeepLinkTarget.Kind.SCAN_RESULT, launchId = ++launchSeq)
    }

    private fun toItem(status: PermissionStatus): PermissionItem =
        PermissionItem(
            key = status.key,
            label = getString(status.labelRes),
            purpose = status.purpose,
            granted = status.granted,
            canOpenSettings = status.actionable,
            actionable = status.actionable,
            hint = status.hint,
        )

    /** 显式 EXTRA_ROUTE（磁贴、通知）与 meowledger:// 深链共用一套目标解析。 */
    private fun targetFrom(intent: Intent?): DeepLinkTarget {
        launchSeq++
        val id = launchSeq
        if (intent?.component?.className?.endsWith("ScanCodeActivity") == true) {
            return DeepLinkTarget(DeepLinkTarget.Kind.MAIN, launchId = id)
        }
        if (ExternalImageIntake.extract(intent) != null) {
            return DeepLinkTarget(DeepLinkTarget.Kind.PENDING, launchId = id)
        }
        val explicit = intent?.getStringExtra(ScreenCaptureTileService.EXTRA_ROUTE)
        if (!explicit.isNullOrEmpty()) return when (explicit) {
            BillAlarmReceiver.ROUTE_BILL_EDIT -> parseExplicitRoute("bill-edit").copy(launchId = id)
            ScreenCaptureTileService.ROUTE_CAPTURE -> parseExplicitRoute("capture").copy(launchId = id)
            ScreenCaptureTileService.ROUTE_PENDING -> parseExplicitRoute("pending").copy(launchId = id)
            else -> parseExplicitRoute(explicit).copy(launchId = id)
        }
        val data = intent?.data ?: return DeepLinkTarget(DeepLinkTarget.Kind.MAIN, launchId = id)
        // QQ 授权回调走自家 scheme：原始串整条交给解析器，别在这里拆参数。
        if (data.scheme == QqAuth.REDIRECT_SCHEME) {
            return DeepLinkTarget(DeepLinkTarget.Kind.QQ_AUTH, url = data.toString(), launchId = id)
        }
        if (data.scheme != "meowledger") return DeepLinkTarget(DeepLinkTarget.Kind.MAIN, launchId = id)
        val query: (String) -> String? = { key ->
            runCatching { data.getQueryParameter(key) }.getOrNull()
        }
        val parsed = parseDeepLink(data.host, query).copy(launchId = id)
        // webview 没带 url 时用官方帮助页兜底；wx 兼容旧写法 wx:<result>。
        return when {
            parsed.kind == DeepLinkTarget.Kind.WEBVIEW && parsed.url.isBlank() ->
                parsed.copy(url = DEFAULT_WEBVIEW_URL, webUrlAllowed = true)
            data.host == "wx" && parsed.paymentResult.isBlank() ->
                parsed.copy(paymentResult = query("result").orEmpty())
            else -> parsed
        }
    }
}
