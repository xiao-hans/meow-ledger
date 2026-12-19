package com.meow.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.meow.ledger.shared.auto.AutoRepository
import com.meow.ledger.shared.auto.CaptureResult
import com.meow.ledger.shared.auto.DeepLinkTarget
import com.meow.ledger.shared.auto.KEY_AUTO_BILL
import com.meow.ledger.shared.auto.KEY_KEEP_ALIVE
import com.meow.ledger.shared.auto.KEY_SOUND_EFFECTS
import com.meow.ledger.shared.auto.KEY_HAPTIC_FEEDBACK
import com.meow.ledger.shared.auto.KEY_PERMISSION_INTRO_SHOWN
import com.meow.ledger.shared.auto.SOURCE_OCR
import com.meow.ledger.shared.auto.SettingsStore
import com.meow.ledger.shared.auto.paymentStatusOf
import com.meow.ledger.shared.auto.permissionKeysForFeature
import com.meow.ledger.shared.auto.snapshot
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.bills.CategoryRepository
import com.meow.ledger.shared.bills.RefundRepository
import com.meow.ledger.shared.bills.RefundTooLarge
import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.clearLocalData
import com.meow.ledger.shared.bills.ensureLedgerDefaults
import com.meow.ledger.shared.bills.logicalMonthOf
import com.meow.ledger.shared.bills.monthPeriod
import com.meow.ledger.shared.bills.shiftMonth
import com.meow.ledger.shared.db.Rule
import com.meow.ledger.shared.manage.AccountRepository
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.BookRepository
import com.meow.ledger.shared.manage.BudgetRepository
import com.meow.ledger.shared.manage.CatalogRepository
import com.meow.ledger.shared.manage.ExchangeRepository
import com.meow.ledger.shared.manage.FixedBillRepository
import com.meow.ledger.shared.manage.PlanRepository
import com.meow.ledger.shared.manage.TagRepository
import com.meow.ledger.shared.manage.WidgetRepository
import com.meow.ledger.shared.stats.StatsRange
import com.meow.ledger.shared.stats.StatsRepository
import com.meow.ledger.shared.stats.TagDrill
import com.meow.ledger.shared.stats.TrendPeriod
import com.meow.ledger.shared.stats.periodSpan
import com.meow.ledger.ui.auto.AppsPage
import com.meow.ledger.ui.auto.AutoHome
import com.meow.ledger.ui.auto.AutoSettingsPage
import com.meow.ledger.ui.auto.CapturePage
import com.meow.ledger.ui.auto.GuidePage
import com.meow.ledger.ui.auto.KeepAlivePage
import com.meow.ledger.ui.auto.OcrPage
import com.meow.ledger.ui.auto.PendingPage
import com.meow.ledger.ui.auto.RulesPage
import com.meow.ledger.ui.bills.BillDetail
import com.meow.ledger.ui.bills.BillEntry
import com.meow.ledger.ui.bills.billCategoryTitle
import com.meow.ledger.ui.home.BillsHome
import com.meow.ledger.ui.home.Dock
import com.meow.ledger.ui.home.NotebookBackdrop
import com.meow.ledger.ui.home.WelcomeHome
import com.meow.ledger.ui.manage.AccountPage
import com.meow.ledger.ui.manage.AssetsPage
import com.meow.ledger.ui.manage.BatchPage
import com.meow.ledger.ui.manage.BooksPage
import com.meow.ledger.ui.manage.BudgetPage
import com.meow.ledger.ui.manage.CatalogPage
import com.meow.ledger.ui.manage.ExchangePage
import com.meow.ledger.ui.manage.FixedBillsPage
import com.meow.ledger.ui.manage.RemindScreen
import com.meow.ledger.ui.manage.HelpPage
import com.meow.ledger.ui.manage.LockGate
import com.meow.ledger.ui.manage.MineHome
import com.meow.ledger.ui.manage.PlansPage
import com.meow.ledger.ui.manage.SearchPage
import com.meow.ledger.ui.manage.WidgetsPage
import com.meow.ledger.ui.stats.StatsHome
import com.meow.ledger.ui.stats.StatsPages
import com.meow.ledger.ui.theme.LocalPalette
import com.meow.ledger.ui.theme.MeowTheme
import com.meow.ledger.ui.theme.isDarkTheme
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** 深链进来时预置 tab / 页面变量，让每个入口都落到已有功能，而不是说明页（交互纪律 §6.9）。 */
@Composable
fun MeowApp(
    initialTarget: DeepLinkTarget = DeepLinkTarget(DeepLinkTarget.Kind.MAIN),
    entryHost: EntryHost? = null,
) {
    val settings = SettingsStore(AppGraph.database)
    // 主题状态提升到 MeowApp：入口页与主界面读同一个三态值，切换即时生效（§6.8）。
    // 清空本机数据后由 onTheme 把这里也拉回缺省值，避免界面与库里的设置脱节。
    var theme by rememberSaveable { mutableStateOf(settings.snapshot().theme) }
    val darkTheme = isDarkTheme(theme)
    SideEffect { entryHost?.updateSystemBars(darkTheme) }
    EntryNavHost(initialTarget = initialTarget, host = entryHost, theme = theme) { target ->
        MainApp(target = target, theme = theme, entryHost = entryHost, onTheme = { theme = it })
    }
}

@Composable
private fun MainApp(
    target: DeepLinkTarget,
    theme: String,
    entryHost: EntryHost?,
    onTheme: (String) -> Unit,
) {
    val settings = SettingsStore(AppGraph.database)
    // 与 EntryNavHost 用同一份三态深浅色，避免权限页与深链目标页配色错乱（§6.8）。
    val palette = LocalPalette.current
    val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    val today = (now.year * 10000 + now.monthNumber * 100 + now.dayOfMonth).toLong()
    remember(AppGraph.database) { ensureLedgerDefaults(AppGraph.database) }
    val repository = BillsRepository(AppGraph.database, AppGraph.sync)
    val bookRepository = BookRepository(AppGraph.database, AppGraph.sync)
    var revision by remember { mutableIntStateOf(0) }
    var selectedBookId by rememberSaveable { mutableStateOf(bookRepository.defaultBookId()) }
    val monthStartDate = remember(revision, selectedBookId) { bookRepository.monthStartDate(selectedBookId) }
    var selectedMonth by rememberSaveable { mutableIntStateOf(logicalMonthOf(today, monthStartDate)) }
    val books = bookRepository.books().map { it.id to it.name }
    val categories = CategoryRepository(AppGraph.database).ofType(1) + CategoryRepository(AppGraph.database).ofType(2)

    // 深链把 tab / 子页预置好；返回后是同一个带 Dock 的主界面，不会卡在孤立页。
    var tab by rememberSaveable {
        mutableIntStateOf(
            when (target.kind) {
                DeepLinkTarget.Kind.BILL_EDIT -> 0
                DeepLinkTarget.Kind.TICKET, DeepLinkTarget.Kind.CAPTURE, DeepLinkTarget.Kind.PENDING -> 3
                DeepLinkTarget.Kind.PAYMENT, DeepLinkTarget.Kind.WEBVIEW,
                DeepLinkTarget.Kind.QQ_AUTH,
                -> 4
                else -> 0
            },
        )
    }
    var composing by rememberSaveable { mutableStateOf(target.kind == DeepLinkTarget.Kind.BILL_EDIT) }
    var openBill by rememberSaveable {
        mutableStateOf(
            if (target.kind == DeepLinkTarget.Kind.BILL_EDIT && target.clientId.isNotBlank() &&
                repository.get(0, target.clientId) != null
            ) {
                target.clientId
            } else {
                null
            },
        )
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    var detailMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var statsType by rememberSaveable { mutableStateOf(TYPE_EXPENSE) }
    var statsPeriod by rememberSaveable { mutableStateOf(TrendPeriod.MONTH) }
    var statsPage by rememberSaveable { mutableStateOf("") }
    var statsCustomRange by rememberSaveable { mutableStateOf<StatsRange?>(null) }
    val auto = AutoRepository(AppGraph.database, AppGraph.sync)
    // 这些状态镜像 user_setting，开机与「清空本机数据」后都从同一份快照取值。
    val initial = remember { settings.snapshot() }
    var soundEnabled by rememberSaveable { mutableStateOf(initial.soundEffects) }
    var hapticsEnabled by rememberSaveable { mutableStateOf(initial.hapticFeedback) }
    var autoEnabled by rememberSaveable { mutableStateOf(initial.autoBill) }
    var keepAlive by rememberSaveable { mutableStateOf(initial.keepAlive) }
    var watchApps by rememberSaveable { mutableStateOf(initial.watchApps) }
    var lockPin by rememberSaveable { mutableStateOf(initial.lockPin) }
    var lockBiometric by rememberSaveable { mutableStateOf(initial.lockBiometric) }
    var unlocked by rememberSaveable { mutableStateOf(initial.lockPin.isEmpty()) }
    var autoPage by rememberSaveable {
        mutableStateOf(
            when (target.kind) {
                DeepLinkTarget.Kind.TICKET -> "ocr"
                DeepLinkTarget.Kind.CAPTURE, DeepLinkTarget.Kind.PENDING -> "pending"
                else -> ""
            },
        )
    }
    var minePage by rememberSaveable {
        mutableStateOf(
            when (target.kind) {
                DeepLinkTarget.Kind.SCAN, DeepLinkTarget.Kind.SCAN_RESULT -> "book-join"
                DeepLinkTarget.Kind.PAYMENT -> ""
                DeepLinkTarget.Kind.WEBVIEW -> "help"
                DeepLinkTarget.Kind.QQ_AUTH -> "qq-login"
                else -> ""
            },
        )
    }
    var mineReturnTab by rememberSaveable { mutableIntStateOf(4) }
    var mineShortcut by rememberSaveable { mutableStateOf("") }
    var captureSource by rememberSaveable { mutableStateOf("") }
    var captureMessage by rememberSaveable { mutableStateOf<String?>(null) }
    // 截屏/磁贴的返回文案：下次进自动记账首页时展示，用户看到结果后清空。
    var captureNotice by rememberSaveable { mutableStateOf<String?>(null) }
    // 上下文引导不持久化「跳过」：本次会话里同一功能不重复弹，下次启动仍可提醒。
    var permissionFeature by remember { mutableStateOf("") }
    val skippedPermissionFeatures = remember { mutableSetOf<String>() }
    val reminderState = rememberSaveableStateHolder()

    /** 只在该功能真有缺失且本机支持的权限时提醒；手工记账永不经过这里。 */
    fun ensureFeaturePermissions(feature: String) {
        if (feature in skippedPermissionFeatures) return
        val items = AppGraph.permissionHost?.permissions() ?: return
        val keys = permissionKeysForFeature(feature)
        if (items.any { it.key in keys && !it.granted && it.actionable }) permissionFeature = feature
    }
    // 外部支付回调不再进入付费功能；只作为一条普通提示展示。
    var paymentNotice by rememberSaveable {
        mutableStateOf(
            if (target.kind == DeepLinkTarget.Kind.PAYMENT) {
                val order = target.clientId
                paymentStatusOf(target.paymentResult)
            } else {
                ""
            },
        )
    }

    /**
     * 「清空本机数据」的完整后果：清库后设置行被整体删掉，镜像设置的内存状态必须一起
     * 回到缺省值，否则界面与库脱节（例如仍显示深色、自动记账仍开）。同时回到「我的」首页
     * 并 bump revision，强制账单视图从重建后的库重新读（AGENTS.md §6.8 / §6.9）。
     */
    fun clearAndReset() {
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        clearLocalData(AppGraph.database)
        reminderState.removeState("reminder")
        AppGraph.permissionHost?.rescheduleReminders()
        // 清库会删掉 user_setting；刚清完不应又弹首次引导，但下次安装/卸载数据后仍按首次处理。
        settings.setFlag(KEY_PERMISSION_INTRO_SHOWN, true)
        val fresh = settings.snapshot()
        soundEnabled = fresh.soundEffects
        hapticsEnabled = fresh.hapticFeedback
        onTheme(fresh.theme)
        autoEnabled = fresh.autoBill
        keepAlive = fresh.keepAlive
        watchApps = fresh.watchApps
        lockPin = fresh.lockPin
        lockBiometric = fresh.lockBiometric
        unlocked = fresh.lockPin.isEmpty()
        tab = 4
        mineReturnTab = 4
        mineShortcut = ""
        selectedBookId = bookRepository.defaultBookId()
        selectedMonth = logicalMonthOf(today, monthStartDate)
        minePage = ""
        autoPage = ""
        statsPage = ""
        composing = false
        editing = false
        openBill = null
        detailMessage = null
        captureMessage = null
        paymentNotice = ""
        revision++
    }

    // onNewIntent 再次带深链进来时，复用同一套预置逻辑，不需要重建 Activity。
    var appliedKey by rememberSaveable { mutableStateOf("") }
    val targetKey = with(target) { "$kind|$clientId|$url|$paymentResult|$launchId" }
    LaunchedEffect(targetKey) {
        if (targetKey == appliedKey) return@LaunchedEffect
        appliedKey = targetKey
        mineShortcut = ""
        if (target.kind != DeepLinkTarget.Kind.MAIN && target.kind != DeepLinkTarget.Kind.PERMISSION) mineReturnTab = 4
        applyTarget(
            target,
            repository,
            setTab = { tab = it },
            setComposing = { composing = it },
            setOpenBill = { openBill = it },
            setAutoPage = { autoPage = it },
            setMinePage = { minePage = it },
            setPaymentNotice = { paymentNotice = it },
        )
    }

    MeowTheme(theme) {
        if (!unlocked) {
            Box(Modifier.fillMaxSize().background(palette.appBg).statusBarsPadding()) {
                LockGate(
                    pin = lockPin,
                    onUnlock = { unlocked = true },
                    biometricAvailable = lockBiometric &&
                        AppGraph.permissionHost?.biometricAvailable() == true,
                    requestBiometric = { cb ->
                        AppGraph.permissionHost?.requestBiometricUnlock(cb) ?: cb(false)
                    },
                )
            }
            return@MeowTheme
        }
        fun leaveMinePage() {
            // 恢复备份可能直接替换提醒表，离开时按恢复后的数据重排。
            if (minePage == "backup") AppGraph.permissionHost?.rescheduleReminders()
            if (selectedBookId != 0L && books.none { it.first == selectedBookId }) {
                selectedBookId = bookRepository.defaultBookId()
            }
            minePage = ""
            tab = mineReturnTab
            revision++
        }
        fun leaveStatsPage() {
            statsPage = ""
            if (mineShortcut == "report") {
                mineShortcut = ""
                tab = 4
            }
        }
        fun leaveAutoPage() {
            autoPage = ""
            if (mineShortcut == "ocr") {
                mineShortcut = ""
                tab = 4
            }
        }

        BackButton(
            enabled = composing || editing || openBill != null ||
                statsPage.isNotEmpty() || tab == 3 || minePage.isNotEmpty(),
            onBack = {
                when {
                    composing || editing -> { composing = false; editing = false }
                    openBill != null -> { openBill = null; detailMessage = null }
                    statsPage.isNotEmpty() -> leaveStatsPage()
                    autoPage.isNotEmpty() -> leaveAutoPage()
                    tab == 3 -> {
                        tab = if (mineShortcut == "auto") 4 else 0
                        mineShortcut = ""
                    }
                    minePage.isNotEmpty() -> leaveMinePage()
                }
            },
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(palette.appBg)
                .statusBarsPadding().navigationBarsPadding(),
        ) {
            val opened = openBill?.let { repository.get(0, it) }
            val rootPage = !composing && opened == null && minePage.isEmpty() && statsPage.isEmpty()
            NotebookBackdrop(Modifier.fillMaxSize(), paper = !rootPage || tab !in listOf(0, 4), board = rootPage && tab in 1..2)
            if (composing || (editing && opened != null)) {
                BillEntry(
                    today = today,
                    categories = categories,
                    existing = if (editing) opened else null,
                    bookId = selectedBookId.takeIf { it != 0L } ?: bookRepository.defaultBookId(),
                    onBack = { composing = false; editing = false },
                    onSave = { bill ->
                        repository.saveWithBalance(bill)
                        if (!editing) selectedMonth = logicalMonthOf(bill.day, monthStartDate)
                        revision++
                        AppGraph.permissionHost?.refreshWidgets()
                        AppGraph.permissionHost?.bookkeepingFeedback(soundEnabled, hapticsEnabled)
                        if (editing) openBill = bill.client_id
                        composing = false
                        editing = false
                    },
                )
            } else if (opened != null) {
                val refunds = RefundRepository(AppGraph.database)
                val assets = remember(revision) { AssetRepository(AppGraph.database).visible() }
                val assetRepo = remember { AssetRepository(AppGraph.database) }
                val tagRepo = remember { TagRepository(AppGraph.database) }
                BillDetail(
                    bill = opened,
                    categoryName = billCategoryTitle(
                        opened.type,
                        categories.firstOrNull { it.id == opened.member_cate_id }?.title ?: "未分类",
                    ),
                    bookName = books.firstOrNull { it.first == opened.book_id }?.second ?: "默认账本",
                    assetName = assetRepo.one(opened.from_assets_id)?.name ?: "未指定",
                    tagNames = tagRepo.tagsOfBill(opened.client_id).map { it.name },
                    assets = assets,
                    refunds = refunds.ofBill(opened.client_id),
                    message = detailMessage,
                    onBack = { openBill = null; detailMessage = null },
                    onEdit = { editing = true },
                    onDelete = {
                        repository.deleteWithBalance(0, opened.client_id)
                        openBill = null
                        revision++
                        AppGraph.permissionHost?.refreshWidgets()
                    },
                    onEditRefund = { id, cents, day, desc, assetId ->
                        val refund = refunds.ofBill(opened.client_id).firstOrNull { it.id == id }
                        detailMessage = try {
                            if (refund == null) {
                                "退款不存在"
                            } else {
                                refunds.update(refund, cents, opened.money, day = day, desc = desc, assetId = assetId)
                                revision++
                                null
                            }
                        } catch (e: RefundTooLarge) {
                            "退款合计不能超过原账单金额"
                        }
                    },
                    onAddRefund = { cents, day, desc, assetId ->
                        detailMessage = try {
                            refunds.add(
                                billClientId = opened.client_id,
                                billCents = opened.money,
                                cents = cents,
                                day = day,
                                desc = desc,
                                assetId = assetId,
                            )
                            revision++
                            null
                        } catch (e: RefundTooLarge) {
                            "退款合计不能超过原账单金额"
                        } catch (e: IllegalArgumentException) {
                            "退款金额必须大于 0"
                        }
                    },
                    onRevokeRefund = { id -> refunds.remove(id); detailMessage = null; revision++ },
                )
            } else {
                val displayMonth = selectedMonth
                val view = remember(revision, selectedBookId, displayMonth, monthStartDate) {
                    repository.month(displayMonth, selectedBookId, monthStartDate)
                }
                when (tab) {
                    0 -> WelcomeHome(
                        summary = view.summary,
                        groups = view.groups,
                        today = today,
                        month = displayMonth,
                        books = books,
                        selectedBookId = selectedBookId,
                        onSelectBook = { selectedBookId = it },
                        onMonthDelta = { selectedMonth = shiftMonth(selectedMonth, it) },
                        onManageBooks = { mineReturnTab = 0; tab = 4; minePage = "books" },
                        pendingCount = auto.pending().size,
                        onBills = { selectedMonth = displayMonth; tab = 1 },
                        onAdd = { composing = true },
                        onAuto = { tab = 3; autoPage = "" },
                        onPending = { tab = 3; autoPage = "pending" },
                        onOpenBill = { openBill = it; detailMessage = null },
                        monthStartDate = monthStartDate,
                    )
                    1 -> BillsHome(
                        summary = view.summary,
                        groups = view.groups,
                        month = selectedMonth,
                        books = books,
                        selectedBookId = selectedBookId,
                        today = today,
                        onSelectBook = { selectedBookId = it },
                        onMonthDelta = { delta -> selectedMonth = shiftMonth(selectedMonth, delta) },
                        onAdd = { composing = true },
                        onOpen = { openBill = it; detailMessage = null },
                    )
                    2 -> {
                        val stats = StatsRepository(AppGraph.database)
                        val anchor = if (selectedMonth == logicalMonthOf(today, monthStartDate)) {
                            today
                        } else {
                            monthPeriod(selectedMonth, monthStartDate).from
                        }
                        val span = statsCustomRange?.let { it.from to it.to }
                            ?: periodSpan(statsPeriod, 1, anchor, monthStartDate)
                        val trendSpan = if (statsCustomRange == null) {
                            periodSpan(statsPeriod, 12, anchor, monthStartDate)
                        } else {
                            span
                        }
                        val names = categories.associate { it.id to it.title }
                        val month = selectedMonth.toLong()
                        val year = month / 100
                        if (statsPage.isNotEmpty()) {
                            val drill = TagDrill(AppGraph.database)
                            val inMonth = if (statsPage.startsWith("tag:")) {
                                drill.billsOfTag(
                                    span.first,
                                    span.second,
                                    statsPage.substringAfter(':').toLongOrNull() ?: 0L,
                                    statsType,
                                    selectedBookId,
                                )
                            } else {
                                stats.billsOfPeriod(span.first, span.second, statsType, selectedBookId)
                            }
                            StatsPages(
                                page = statsPage,
                                month = month,
                                year = year,
                                type = statsType,
                                names = names,
                                bills = inMonth,
                                refunds = RefundRepository(AppGraph.database).all(),
                                tags = TagRepository(AppGraph.database).list(1),
                                tagRows = if (statsPage == "tags" || statsPage.startsWith("tag:")) {
                                    drill.byTag(span.first, span.second, statsType, selectedBookId)
                                } else {
                                    emptyList()
                                },
                                months = stats.monthsOfYear(year, selectedBookId, monthStartDate),
                                onOpenPage = { statsPage = it },
                                onOpenBill = { openBill = it; detailMessage = null },
                                onType = { statsType = it },
                                onBack = { leaveStatsPage() },
                            )
                        } else {
                            StatsHome(
                                summary = stats.summary(span.first, span.second, statsType, { id -> names[id] ?: "未分类" }, selectedBookId),
                                trend = stats.trendOfRange(
                                    trendSpan.first, trendSpan.second, statsPeriod, selectedBookId, monthStartDate,
                                ),
                                type = statsType,
                                period = statsPeriod,
                                onType = { statsType = it },
                                onPeriod = { statsPeriod = it; statsCustomRange = null },
                                onOpenCate = { statsPage = "cate:$it" },
                                onOpenTags = { statsPage = "tags" },
                                onOpenType = { statsPage = "type" },
                                onOpenReport = { statsPage = "report" },
                                customRange = statsCustomRange,
                                onCustomRange = { statsCustomRange = it },
                                onAdd = { composing = true; editing = false },
                                books = books,
                                selectedBookId = selectedBookId,
                                onSelectBook = { selectedBookId = it },
                                month = selectedMonth,
                                onMonthDelta = { selectedMonth = shiftMonth(selectedMonth, it) },
                                onManageBooks = { mineReturnTab = 2; tab = 4; minePage = "books" },
                            )
                        }
                    }
                    3 -> if (autoPage.isNotEmpty()) {
                        AutoPages(
                            page = autoPage,
                            auto = auto,
                            settings = settings,
                            captureSource = captureSource,
                            captureMessage = captureMessage,
                            categories = categories,
                            keepAlive = keepAlive,
                            watchApps = watchApps,
                            onCaptureMessage = { captureMessage = it },
                            onKeepAlive = { keepAlive = it },
                            onWatchApps = { watchApps = it },
                            onBack = { leaveAutoPage() },
                            onOpenPending = { autoPage = "pending" },
                            onOpenOcr = { autoPage = "ocr"; ensureFeaturePermissions("ocr") },
                        )
                    } else {
                        AutoHome(
                            enabled = autoEnabled,
                            pendingCount = auto.pending().size,
                            ruleCount = auto.rules().size,
                            watchCount = watchApps.size,
                            onToggle = { on ->
                                autoEnabled = on
                                settings.setFlag(KEY_AUTO_BILL, on)
                                if (on) ensureFeaturePermissions("auto_capture")
                                if (on && watchApps.isEmpty()) autoPage = "guide"
                            },
                            onCapture = { source ->
                                captureSource = source
                                captureMessage = null
                                autoPage = "capture"
                                ensureFeaturePermissions("capture")
                            },
                            onOcr = { autoPage = "ocr"; ensureFeaturePermissions("ocr") },
                            onPending = { autoPage = "pending" },
                            onRules = { autoPage = "rules" },
                            onApps = { autoPage = "apps" },
                            onKeepAlive = { autoPage = "keepalive"; ensureFeaturePermissions("keep_alive") },
                            onGuide = { autoPage = "guide"; ensureFeaturePermissions("auto_capture") },
                            onSettings = { autoPage = "settings"; ensureFeaturePermissions("auto_capture") },
                            onScreenCapture = { entryHost?.startScreenCapture() ?: "当前环境不支持截屏采集。" },
                            onAddTile = {
                                entryHost?.requestAddCaptureTile()
                                    ?: "当前系统不支持一键添加磁贴，请下拉通知栏 → 编辑快捷设置 → 添加「截屏记一笔」。"
                            },
                            captureNotice = captureNotice,
                            onNotice = { captureNotice = it },
                        )
                    }
                    else -> if (minePage == "reminder") {
                        reminderState.SaveableStateProvider("reminder") {
                            RemindScreen(onBack = ::leaveMinePage, onEnabled = { ensureFeaturePermissions("reminder") })
                        }
                    } else if (minePage.isNotEmpty()) {
                        MinePages(
                            minePage,
                            settings,
                            onTheme,
                            ::clearAndReset,
                            { minePage = it },
                            ::leaveMinePage,
                            { openBill = it },
                            selectedBookId,
                            selectedMonth.toLong(),
                            { selectedBookId = it },
                            { selectedMonth = shiftMonth(selectedMonth, it) },
                            paymentNotice,
                            if (target.kind == DeepLinkTarget.Kind.QQ_AUTH) target.url else "",
                            { revision++; AppGraph.permissionHost?.refreshWidgets() },
                            { composing = true },
                            monthStartDate,
                        )
                    } else {
                        MineHome(
                            profile = AccountRepository(AppGraph.database, AppGraph.sync).profile(),
                            recordedDays = remember(revision) {
                                AppGraph.database.billQueries.selectAll().executeAsList().map { it.day }.distinct().size
                            },
                            soundEnabled = soundEnabled,
                            hapticsEnabled = hapticsEnabled,
                            onSoundChange = { enabled ->
                                soundEnabled = enabled
                                settings.setFlag(KEY_SOUND_EFFECTS, enabled)
                                if (enabled) AppGraph.permissionHost?.bookkeepingFeedback(sound = true, haptics = false)
                            },
                            onHapticsChange = { enabled ->
                                hapticsEnabled = enabled
                                settings.setFlag(KEY_HAPTIC_FEEDBACK, enabled)
                                if (enabled) AppGraph.permissionHost?.bookkeepingFeedback(sound = false, haptics = true)
                            },
                            onOpen = { page ->
                                mineReturnTab = 4
                                mineShortcut = page
                                when (page) {
                                    "auto" -> { tab = 3; autoPage = "" }
                                    "ocr" -> { tab = 3; autoPage = "ocr" }
                                    "report" -> { tab = 2; statsPage = "report" }
                                    else -> minePage = page
                                }
                            },
                        )
                    }
                }
                if (rootPage && (tab != 3 || autoPage.isEmpty())) Dock(
                    selected = when (tab) { 0 -> 0; 1 -> 1; 2 -> 3; 4 -> 4; else -> -1 },
                    onSelect = { position ->
                        mineShortcut = ""
                        tab = when (position) { 0 -> 0; 1 -> 1; 3 -> 2; 4 -> 4; else -> tab }
                    },
                    onAdd = { composing = true },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        if (permissionFeature.isNotEmpty()) {
            ContextPermissionDialog(
                feature = permissionFeature,
                items = AppGraph.permissionHost?.permissions().orEmpty(),
                onDismiss = {
                    skippedPermissionFeatures += permissionFeature
                    permissionFeature = ""
                },
            )
        }
    }
}

/** 把深链目标落到状态机；冷启动与 onNewIntent 共用，避免两套不一致的跳转。 */
private fun applyTarget(
    target: DeepLinkTarget,
    repository: BillsRepository,
    setTab: (Int) -> Unit,
    setComposing: (Boolean) -> Unit,
    setOpenBill: (String?) -> Unit,
    setAutoPage: (String) -> Unit,
    setMinePage: (String) -> Unit,
    setPaymentNotice: (String) -> Unit,
) {
    when (target.kind) {
        DeepLinkTarget.Kind.BILL_EDIT -> {
            setTab(0)
            val existing = target.clientId.takeIf { it.isNotBlank() }?.let { repository.get(0, it) }
            if (existing == null) {
                // 没有 clientId 或账单不存在 → 新建一笔；带 clientId 的旧账单 → 打开详情可编辑。
                setOpenBill(null)
                setComposing(true)
            } else {
                setComposing(false)
                setOpenBill(target.clientId)
            }
        }
        DeepLinkTarget.Kind.TICKET -> { setTab(3); setAutoPage("ocr") }
        // 截屏采集由平台侧服务拉起，App 内落到待确认队列，用户确认后才入账。
        DeepLinkTarget.Kind.CAPTURE -> { setTab(3); setAutoPage("pending") }
        // 截屏结果通知只回待确认队列，不再拉起授权。
        DeepLinkTarget.Kind.PENDING -> { setTab(3); setAutoPage("pending") }
        DeepLinkTarget.Kind.SCAN, DeepLinkTarget.Kind.SCAN_RESULT -> { setTab(4); setMinePage("book-join") }
        DeepLinkTarget.Kind.PAYMENT -> {
            setTab(4)
            setMinePage("")
            setPaymentNotice(paymentStatusOf(target.paymentResult))
        }
        DeepLinkTarget.Kind.WEBVIEW -> { setTab(4); setMinePage("help") }
        // QQ 授权回调：落到登录页，原始串由 MinePages 交给 QqLoginPage 解析。
        DeepLinkTarget.Kind.QQ_AUTH -> { setTab(4); setMinePage("qq-login") }
        DeepLinkTarget.Kind.PERMISSION, DeepLinkTarget.Kind.MAIN -> {
            setTab(0)
            setComposing(false)
            setOpenBill(null)
            setAutoPage("")
            setMinePage("")
            setPaymentNotice("")
        }
    }
}

@Composable
private fun AutoPages(
    page: String,
    auto: AutoRepository,
    settings: SettingsStore,
    captureSource: String,
    captureMessage: String?,
    categories: List<com.meow.ledger.shared.db.Category>,
    keepAlive: Boolean,
    watchApps: Set<String>,
    onCaptureMessage: (String) -> Unit,
    onKeepAlive: (Boolean) -> Unit,
    onWatchApps: (Set<String>) -> Unit,
    onBack: () -> Unit,
    onOpenPending: () -> Unit,
    onOpenOcr: () -> Unit,
) {
    when (page) {
        "capture" -> CapturePage(captureSource, captureMessage, onBack) { text ->
            val result = auto.capture(text, captureSource)
            onCaptureMessage(captureSummary(result))
        }
        "ocr" -> OcrPage(
            onBack,
            onCaptureText = { text, imagePath, thumbPath ->
                captureSummary(
                    auto.captureTicket(text, SOURCE_OCR, imagePath = imagePath, thumbPath = thumbPath),
                )
            },
            onOpenPending = onOpenPending,
        )
        "pending" -> {
            val pending = auto.pending()
            val pendingBooks = remember { BookRepository(AppGraph.database) }
            PendingPage(
                events = pending,
                categories = categories,
                assets = AssetRepository(AppGraph.database).visible(),
                books = pendingBooks.books().map { it.id to it.name },
                tags = TagRepository(AppGraph.database).list(pendingBooks.defaultBookId()),
                // 一次查完事件和图片，避免每条事件重复打库。
                imageCounts = pending.associate { it.id to auto.imagesOf(it.id).size },
                thumbPaths = pending.associate { e ->
                    e.id to auto.imagesOf(e.id).map { img -> img.thumb_path.ifBlank { img.path } }
                },
                onBack = onBack,
                onOpenOcr = onOpenOcr,
                onConfirmOne = { id, edit -> auto.pendingById(id)?.let { auto.confirm(it, edit = edit) } },
                onBatchConfirm = { ids, edits -> auto.confirmAll(ids, edits) },
                onBatchIgnore = { ids -> auto.ignoreAll(ids) },
            )
        }
        "rules" -> RulesPage(auto.rules(), onBack, onAdd = { keyword, type ->
            auto.saveRule(
                Rule(
                    id = auto.nextRuleId(),
                    key_word = keyword,
                    source = 0,
                    member_id = 0,
                    type = type,
                    book_id = 0,
                    member_cate_id = if (type == TYPE_EXPENSE) 9 else 101,
                    assets_id = 1,
                    tag_ids = "",
                    create_date = 0,
                    update_date = 0,
                ),
            )
        }, onDelete = { auto.deleteRule(it) })
        "apps" -> AppsPage(watchApps, onBack) { pkg ->
            val next = if (pkg in watchApps) watchApps - pkg else watchApps + pkg
            onWatchApps(next)
            settings.setWatchApps(next)
        }
        "keepalive" -> KeepAlivePage(keepAlive, onBack) { on ->
            onKeepAlive(on)
            settings.setFlag(KEY_KEEP_ALIVE, on)
        }
        "guide" -> GuidePage(onBack)
        "settings" -> AutoSettingsPage(onBack)
    }
}

@Composable
private fun MinePages(
    page: String,
    settings: SettingsStore,
    onTheme: (String) -> Unit,
    onClear: () -> Unit,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onOpenBill: (String) -> Unit,
    selectedBookId: Long,
    selectedMonth: Long,
    onSelectBook: (Long) -> Unit,
    onMonthDelta: (Int) -> Unit,
    paymentNotice: String = "",
    qqAuthRaw: String = "",
    onLedgerChanged: () -> Unit = {},
    onCompose: () -> Unit = {},
    monthStartDate: Int = 1,
) {
    val database = AppGraph.database
    val month = selectedMonth
    val books = BookRepository(database).books().map { it.id to it.name }
    when {
        page.startsWith("budget") -> BudgetPage(
            BudgetRepository(database, AppGraph.sync),
            month,
            selectedBookId.takeIf { it != 0L } ?: BookRepository(database, AppGraph.sync).defaultBookId(),
            books,
            page,
            onOpen,
            onBack,
            onOpenBill,
            onSelectBook,
            onMonthDelta,
            onCompose,
            monthStartDate,
        )
        page == "search" -> SearchPage(ExchangeRepository(database), books, onOpenBill, onBack)
        page == "batch" -> BatchPage(onBack)
        page == "export" || page == "import" || page.startsWith("import:") -> ExchangePage(
            ExchangeRepository(database, AppGraph.sync),
            AccountRepository(database, AppGraph.sync),
            BookRepository(database, AppGraph.sync),
            AssetRepository(database),
            CategoryRepository(database),
            TagRepository(database),
            page,
            onOpen,
            onBack,
            onOpenBills = { onOpen("batch") },
        )
        page.startsWith("book") -> BooksPage(
            BookRepository(database, AppGraph.sync),
            page,
            onOpen,
            onBack,
            onScan = {
                AppGraph.permissionHost?.openScan { code -> AppGraph.scanResult = code }
            },
            scannedCode = AppGraph.scanResult,
            onConsumeScannedCode = { AppGraph.scanResult = null },
        )
        page.startsWith("asset") -> AssetsPage(AssetRepository(database, AppGraph.sync), page, onOpen, onBack, onLedgerChanged, onCompose)
        page.startsWith("categor") || page.startsWith("tag") -> CatalogPage(
            CatalogRepository(database),
            page,
            onOpen,
            onBack,
            bookId = BookRepository(database, AppGraph.sync).defaultBookId(),
        )
        page.startsWith("fixed") -> FixedBillsPage(FixedBillRepository(database, AppGraph.sync), page, onOpen, onBack)
        page.startsWith("installment") || page.startsWith("save-plan") || page == "wishes" ->
            PlansPage(PlanRepository(database, AppGraph.sync), page, onOpen, onBack, onLedgerChanged)
        page.startsWith("widget") -> WidgetsPage(
            WidgetRepository(database),
            month,
            page,
            onOpen,
            onBack,
            { kind, size -> AppGraph.permissionHost?.pinWidget(kind, size) ?: "" },
        )
        page == "help" -> HelpPage(onBack)
        page == "permissions" -> PermissionSettingsPage(onBack)
        else -> AccountPage(
            page,
            database,
            AccountRepository(database, AppGraph.sync),
            settings,
            onTheme,
            onClear,
            onOpen,
            onBack,
            paymentNotice,
            qqAuthRaw,
            { url -> AppGraph.permissionHost?.openQqAuth(url) ?: "" },
        )
    }
}

private fun captureSummary(result: CaptureResult): String {
    val parts = mutableListOf<String>()
    if (result.created > 0) parts += "${result.created} 条已加入待确认"
    if (result.duplicate > 0) parts += "${result.duplicate} 条重复已跳过"
    if (result.unsupported > 0) parts += "${result.unsupported} 条没有识别出金额"
    return if (parts.isEmpty()) "没有可识别的内容" else parts.joinToString("，")
}
