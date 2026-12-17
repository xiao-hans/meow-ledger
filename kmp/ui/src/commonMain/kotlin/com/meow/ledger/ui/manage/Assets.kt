package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.BillsRepository
import com.meow.ledger.shared.bills.TYPE_TRANSFER
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.manage.ASSET_CLASS_LOAN
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.AssetStatsRepository
import com.meow.ledger.shared.manage.BookRepository
import com.meow.ledger.shared.manage.DEFAULT_ASSET_ID
import com.meow.ledger.shared.manage.LoanRepository
import com.meow.ledger.shared.manage.formTypes
import com.meow.ledger.shared.stats.validStatsDay
import com.meow.ledger.ui.AppGraph
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.DangerConfirmDialog
import com.meow.ledger.ui.theme.LocalPalette
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** `Long?` 没有默认 Saver；用 -1 代表未选中。 */
internal val nullableLongSaver: Saver<Long?, Long> = Saver(
    save = { it ?: -1L },
    restore = { it.takeIf { value -> value >= 0L } },
)

/**
 * 资产页路由：
 * assets / asset-new / asset-edit:<id> / asset-flow:<id> / asset-hidden / asset-transfer /
 * asset-detail:<id> / asset-stats / asset-loan-new:in|out / asset-repay:<id>。
 */
@Composable
fun AssetsPage(
    repository: AssetRepository,
    page: String,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onLedgerChanged: () -> Unit = {},
    onCompose: () -> Unit = {},
) {
    var notice by remember { mutableStateOf("") }
    var version by remember { mutableStateOf(0) }
    val onChanged: () -> Unit = {
        version += 1
        onLedgerChanged()
    }
    // 整页组件自己管滚动与布局，不能塞进下面那个 verticalScroll 的 Column。
    when {
        page.startsWith("asset-detail:") -> {
            AssetDetailPage(repository, page.substringAfter(":").toLongOrNull() ?: 0L, onOpen, onBack, onChanged, onCompose)
            return
        }
        page == "asset-stats" -> {
            AssetStatsPage(repository, AssetStatsRepository(AppGraph.database), version, onBack)
            return
        }
        page.startsWith("asset-loan-new:") -> {
            LoanFormPage(
                repository,
                LoanRepository(AppGraph.database, AppGraph.sync),
                page.endsWith(":in"),
                onOpen,
                onBack,
                onChanged,
            )
            return
        }
        page.startsWith("asset-repay:") -> {
            RepayPage(
                repository,
                LoanRepository(AppGraph.database, AppGraph.sync),
                page.substringAfter(":").toLongOrNull() ?: 0L,
                onBack,
                onChanged,
            )
            return
        }
        page.startsWith("asset-flow:") -> {
            AssetFlow(repository, page.substringAfter(":").toLongOrNull(), version, onBack, onCompose)
            return
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when {
            page == "assets" -> AssetList(repository, version, onOpen, onBack) { notice = it }
            page == "asset-new" -> AssetForm(repository, null, onBack, onChanged) { notice = it }
            page.startsWith("asset-edit:") ->
                AssetForm(repository, page.substringAfter(":").toLongOrNull(), onBack, onChanged) { notice = it }
        page == "asset-hidden" -> HiddenAssets(repository, onBack, onChanged) { notice = it }
            page == "asset-transfer" -> TransferPage(repository, onOpen, onBack, onChanged) { notice = it }
        }
        if (notice.isNotEmpty()) Text(notice, color = LocalPalette.current.danger, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun AssetList(
    repository: AssetRepository,
    version: Int,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val palette = LocalPalette.current
    val assets = remember(version) { repository.visible() }
    val summary = remember(version) { repository.summary() }
    BackHeader("资产", onBack)
    Text("负债用负数记，例如信用卡已用额度。现金是默认账户，不能删。", color = palette.textSecondary)
    GlassCard {
        Text("资产净值", color = palette.textSecondary, fontSize = 12.sp)
        Text("${centsToYuan(summary.netCents)} 元", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        Text(
            "正资产 ${centsToYuan(summary.positiveCents)} · 负债 ${centsToYuan(summary.debtCents)}",
            color = palette.textSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceChip("新增账户", true) { onOpen("asset-new") }
        ChoiceChip("调拨", false) { onOpen("asset-transfer") }
        ChoiceChip("已隐藏", false) { onOpen("asset-hidden") }
        ChoiceChip("统计", false) { onOpen("asset-stats") }
        ChoiceChip("借入", false) { onOpen("asset-loan-new:in") }
        ChoiceChip("借出", false) { onOpen("asset-loan-new:out") }
    }
    if (assets.isEmpty()) Empty("没有可见账户", "新增一个，或到已隐藏里恢复", "新增账户") { onOpen("asset-new") }
    assets.forEach { asset ->
        GlassCard(onClick = { onOpen("asset-detail:${asset.id}") }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(asset.name, color = palette.textPrimary, fontWeight = FontWeight.Medium)
                Text("${centsToYuan(asset.balance_cents)} 元", color = palette.textPrimary)
            }
            Text(asset.type_title, color = palette.textSecondary, modifier = Modifier.padding(top = 4.dp))
            Text(
                "流水 ›",
                color = palette.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp).clickable { onOpen("asset-flow:${asset.id}") },
            )
        }
    }
}

@Composable
private fun AssetForm(
    repository: AssetRepository,
    id: Long?,
    onBack: () -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val palette = LocalPalette.current
    val existing = remember(id) { id?.let(repository::one) }
    if (id != null && existing == null) { Missing("账户不存在", onBack); return }
    val types = remember { formTypes() }
    val loanAccount = existing != null && existing.type == ASSET_CLASS_LOAN
    // 表单草稿要在进程重建后还在（§6.2）；这些字段都是 Long/String/Boolean，有默认 Saver。
    var typeId by rememberSaveable { mutableStateOf(existing?.type_id ?: types.firstOrNull()?.id ?: 1L) }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var balance by rememberSaveable { mutableStateOf(existing?.let { centsToYuan(it.balance_cents) } ?: "") }
    var credit by rememberSaveable { mutableStateOf(existing?.takeIf { it.credit_line > 0 }?.let { centsToYuan(it.credit_line) } ?: "") }
    var statement by rememberSaveable { mutableStateOf(existing?.statement_date?.takeIf { it > 0 }?.toString() ?: "") }
    var repayment by rememberSaveable { mutableStateOf(existing?.repayment_date?.takeIf { it > 0 }?.toString() ?: "") }
    var inTotal by rememberSaveable { mutableStateOf(existing?.is_total_assets != 0L) }
    var hiding by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val type = types.firstOrNull { it.id == typeId }
    val creditCard = type?.key == "credit"
    BackHeader(if (existing == null) "新增账户" else "编辑账户", onBack)
    if (loanAccount) {
        Text("借款账户请到借贷页操作。", color = palette.textSecondary, fontSize = 12.sp)
        GlassCard {
            Text(existing.name, color = palette.textPrimary, fontWeight = FontWeight.Medium)
            Text(
                "${existing.type_title} · 余额 ${centsToYuan(existing.balance_cents)} 元",
                color = palette.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Text("返回账户列表点这张卡，就能看到还款/收款、结清和追加。", color = palette.textSecondary, fontSize = 12.sp)
        return
    }
    Text("账户类型", color = palette.textSecondary)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        types.forEach { item -> ChoiceChip(item.title, item.id == typeId) { typeId = item.id; if (name.isBlank()) name = item.title } }
    }
    Field("名称", name, { name = it }, "例如 工资卡")
    Field("余额（元，负债填负数）", balance, { balance = it }, "0.00")
    if (creditCard) {
        Field("信用额度（元）", credit, { credit = it }, "可选")
        Field("账单日", statement, { statement = it }, "1-28，可选")
        Field("还款日", repayment, { repayment = it }, "1-28，可选")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        ChoiceChip("计入总资产", inTotal) { inTotal = true }
        ChoiceChip("不计入", !inTotal) { inTotal = false }
    }
    ActionButton("保存", name.isNotBlank() && toCents(balance) != null) {
        val cents = toCents(balance)
        if (cents == null) { onNotice("金额格式不对，例如 12.50"); return@ActionButton }
        val creditCents = toCents(credit) ?: 0
        repository.save(
            name = name.trim(),
            typeId = typeId,
            balanceCents = cents,
            creditLine = creditCents,
            repaymentDate = repayment.toLongOrNull() ?: 0,
            statementDate = statement.toLongOrNull() ?: 0,
            isTotalAssets = inTotal,
            id = existing?.id ?: 0,
        )
        onChanged()
        onNotice("账户已保存")
        onBack()
    }
    if (existing != null) {
        if (hiding) DangerConfirmDialog(
            title = "隐藏账户「${existing.name}」",
            message = "隐藏后不出现在账户列表和总额里，流水仍保留，可在「已隐藏」里恢复。",
            confirmLabel = "隐藏",
            onConfirm = {
                hiding = false
                repository.setVisible(existing.id, false)
                onChanged()
                onNotice("已隐藏，可以恢复")
                onBack()
            },
            onDismiss = { hiding = false },
        )
        else ActionButton("隐藏账户", true) { hiding = true }
        if (existing.id == DEFAULT_ASSET_ID) Text("现金是默认账户，不能删除。", color = palette.textSecondary)
        else if (confirm) DangerConfirmDialog(
            title = "删除账户「${existing.name}」",
            message = "该账户下的账单会保留，余额统计不再计入。",
            confirmLabel = "删除",
            onConfirm = {
                if (repository.delete(existing.id)) {
                    onChanged()
                    onBack()
                } else {
                    onNotice("默认账户不能删除")
                }
            },
            onDismiss = { confirm = false },
        )
        else ActionButton("删除账户", true) { confirm = true }
    }
}

@Composable
private fun HiddenAssets(
    repository: AssetRepository,
    onBack: () -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    var version by remember { mutableStateOf(0) }
    val hidden = remember(version) { repository.all().filter { it.status == 0L } }
    BackHeader("已隐藏账户", onBack)
    if (hidden.isEmpty()) Empty("没有隐藏的账户", "在账户编辑页隐藏后会出现在这里", "回到账户列表", onBack)
    hidden.forEach { asset ->
        GlassCard {
            Text(asset.name, color = LocalPalette.current.textPrimary)
            Box(Modifier.padding(top = 8.dp)) {
                ChoiceChip("恢复显示", true) {
                    repository.setVisible(asset.id, true)
                    version += 1
                    onChanged()
                    onNotice("已恢复 ${asset.name}")
                }
            }
        }
    }
}

/** 资产流水：逐笔账单对该账户的变动与余额。 */
@Composable
private fun AssetFlow(repository: AssetRepository, id: Long?, version: Int, onBack: () -> Unit, onCompose: () -> Unit) {
    val palette = LocalPalette.current
    val asset = remember(id, version) { id?.let(repository::one) }
    if (id == null || asset == null) {
        Missing("账户不存在", onBack)
        return
    }
    val rows = remember(id, version) { repository.flow(id) }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("${asset.name} · 流水", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassCard {
                Text("当前余额", color = palette.textSecondary, fontSize = 12.sp)
                Text("${centsToYuan(asset.balance_cents)} 元", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            }
            if (rows.isEmpty()) {
                Empty("还没有流水", "记一笔收支就会出现在这里", "去记一笔", onCompose)
            }
            rows.forEach { row ->
                GlassCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(row.desc.ifBlank { "账单" }, color = palette.textPrimary)
                        Text(
                            (if (row.cents >= 0) "+" else "") + centsToYuan(row.cents) + " 元",
                            color = if (row.cents >= 0) palette.textPrimary else palette.danger,
                        )
                    }
                    Text(
                        "day ${row.day} · 余额 ${centsToYuan(row.balanceAfter)} 元",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** 账户间调拨：写 TYPE_TRANSFER=3，复用 saveWithBalance；不新建表。 */
@Composable
private fun TransferPage(
    repository: AssetRepository,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val palette = LocalPalette.current
    val assets = remember { repository.visible() }
    var fromId by rememberSaveable(stateSaver = nullableLongSaver) { mutableStateOf(assets.firstOrNull()?.id) }
    var toId by rememberSaveable(stateSaver = nullableLongSaver) { mutableStateOf(assets.drop(1).firstOrNull()?.id ?: assets.firstOrNull()?.id) }
    var money by rememberSaveable { mutableStateOf("") }
    var fee by rememberSaveable { mutableStateOf("") }
    var feeFromSource by rememberSaveable { mutableStateOf(true) }
    val bookRepository = remember { BookRepository(AppGraph.database) }
    val books = remember { bookRepository.books() }
    var bookId by rememberSaveable { mutableStateOf(bookRepository.defaultBookId()) }
    var day by rememberSaveable { mutableStateOf(todayText()) }
    var desc by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf(false) }

    BackHeader("调拨", onBack)
    if (assets.isEmpty()) {
        Empty("没有可用账户", "先新建一个资产账户", "去新建", { onOpen("asset-new") })
        return
    }
    if (assets.size < 2) {
        Empty("至少需要两个账户", "再建一个账户才能调拨", "去新建", { onOpen("asset-new") })
        return
    }

    Text("转出账户", color = palette.textSecondary, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        assets.forEach { asset ->
            ChoiceChip(
                "${asset.name} ${centsToYuan(asset.balance_cents)}",
                fromId == asset.id,
            ) { fromId = asset.id }
        }
    }
    Text("转入账户", color = palette.textSecondary, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        assets.forEach { asset ->
            ChoiceChip(
                "${asset.name} ${centsToYuan(asset.balance_cents)}",
                toId == asset.id,
            ) { toId = asset.id }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceChip("互换", false) {
            val from = fromId
            fromId = toId
            toId = from
        }
    }
    Field("金额（元）", money, { money = it }, "例如 100.00")
    Field("手续费（元，可选）", fee, { fee = it }, "0.00")
    if (fee.isNotBlank() && toCents(fee) == null) Text("手续费格式不对，例如 1.50", color = palette.danger, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceChip("手续费从转出账户扣", feeFromSource) { feeFromSource = true }
        ChoiceChip("计入转入账户", !feeFromSource) { feeFromSource = false }
    }
    Field("日期 yyyyMMdd", day, { day = it.filter { c -> c.isDigit() }.take(8) }, "默认今天")
    if (!validStatsDay(day.toLongOrNull() ?: 0L)) Text("日期不是有效日期", color = palette.danger, fontSize = 12.sp)
    if (books.size > 1) {
        Text("账本", color = palette.textSecondary, fontSize = 12.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            books.forEach { book -> ChoiceChip(book.name, bookId == book.id) { bookId = book.id } }
        }
    }
    Field("备注（可选）", desc, { desc = it }, "例如 转存")
    Text("标签和附图暂不支持，本轮只记账户、金额、手续费和日期。", color = palette.textSecondary, fontSize = 12.sp)

    if (!confirm) {
        ActionButton("确认调拨", true) {
            val cents = toCents(money)
            val feeCents = if (fee.isBlank()) 0L else toCents(fee)
            when {
                fromId == null || toId == null -> onNotice("请选择转出和转入账户")
                fromId == toId -> onNotice("转出和转入不能是同一账户")
                cents == null || cents <= 0L -> onNotice("请输入大于 0 的金额")
                feeCents == null -> onNotice("手续费格式不对，例如 1.50")
                !validStatsDay(day.toLongOrNull() ?: 0L) -> onNotice("日期不是有效日期")
                else -> {
                    onNotice("")
                    confirm = true
                }
            }
        }
    } else {
        val fromName = assets.firstOrNull { it.id == fromId }?.name ?: "?"
        val toName = assets.firstOrNull { it.id == toId }?.name ?: "?"
        ConfirmBar(
            text = "将从「$fromName」转 ${money.trim()} 元到「$toName」，确认后立即改余额。",
            onCancel = { confirm = false },
            onConfirm = {
                val cents = toCents(money)
                val feeCents = if (fee.isBlank()) 0L else toCents(fee)
                val from = fromId
                val to = toId
                val billDay = day.toLongOrNull() ?: 0L
                if (from == null || to == null || from == to || cents == null || cents <= 0L ||
                    feeCents == null || !validStatsDay(billDay)
                ) {
                    onNotice("调拨参数无效")
                    confirm = false
                    return@ConfirmBar
                }
                val bill = Bill(
                    member_id = 0,
                    client_id = "transfer-$billDay-${kotlin.random.Random.nextLong()}",
                    money = cents,
                    refund_money = 0,
                    type = TYPE_TRANSFER,
                    exchange = 0,
                    book_id = bookId,
                    member_cate_id = 0,
                    currency = "CNY",
                    day = billDay,
                    desc = desc.trim().ifBlank { "调拨" },
                    not_in_budget = 0,
                    images = "",
                    update_date = billDay,
                    create_date = billDay,
                    status = 0,
                    to_assets_id = to,
                    from_assets_id = from,
                    interest = feeCents,
                    interest_reckon_type = if (feeCents == 0L) 0L else if (feeFromSource) 1L else 2L,
                    tag_ids = "",
                    source = 0,
                    import_id = 0L,
                    repayment_day = 0,
                    local_create_time = billDay,
                    local_update_time = billDay,
                    installment_plan_id = "",
                    installment_num = 0,
                    installment_money = 0,
                    installment_interest = 0,
                )
                BillsRepository(AppGraph.database, AppGraph.sync).saveWithBalance(bill)
                AppGraph.permissionHost?.refreshWidgets()
                onChanged()
                onNotice("已调拨 ${money.trim()} 元")
                onBack()
            },
            confirmLabel = "确认调拨",
        )
    }
}

private fun todayText(): String {
    val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    return (now.year * 10000 + now.monthNumber * 100 + now.dayOfMonth).toString()
}
