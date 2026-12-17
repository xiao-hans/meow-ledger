package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.logicalMonthOf
import com.meow.ledger.shared.bills.netPaid
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.manage.BudgetRepository
import com.meow.ledger.shared.manage.BudgetView
import com.meow.ledger.shared.manage.CategoryBudget
import com.meow.ledger.shared.manage.dailyAvailable
import com.meow.ledger.shared.manage.remainingDays
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.home.BookPicker
import com.meow.ledger.ui.theme.DangerConfirmDialog
import com.meow.ledger.ui.theme.LocalPalette
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * 预算。page 取值：
 * - `budget` 总览
 * - `budget-set` 月预算编辑
 * - `budget-drill` 计入预算的支出明细
 * - `budget-excluded` 不计入预算的支出明细
 * - `budget-cate:<id>` 分类预算详情
 * - `budget-edit:<id>` 分类预算编辑
 *
 * 二级页一律回 `budget`，不掉出「我的」（交互纪律 §6.9）。
 */
@Composable
fun BudgetPage(
    repo: BudgetRepository,
    month: Long,
    bookId: Long,
    books: List<Pair<Long, String>>,
    page: String,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onOpenBill: (String) -> Unit,
    onSelectBook: (Long) -> Unit,
    onMonthDelta: (Int) -> Unit,
    onCompose: () -> Unit = {},
    monthStartDate: Int = 1,
) {
    var budgetRevision by remember { mutableIntStateOf(0) }
    val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    val today = now.date.year * 10000L + now.monthNumber * 100L + now.dayOfMonth
    val currentMonth = logicalMonthOf(today, monthStartDate).toLong()
    // 只在看当月时补跑上月结转：翻历史月份不应该凭空生成新预算行。
    LaunchedEffect(page, month, bookId, monthStartDate) {
        if (page == "budget" && month == currentMonth && repo.ensureCarryOver(month, bookId) != null) {
            budgetRevision++
        }
    }
    val view = remember(page, month, bookId, budgetRevision, monthStartDate) {
        repo.view(month, bookId, monthStartDate)
    }
    val backToBudget: () -> Unit = { onOpen("budget") }
    when {
        page == "budget-set" -> MonthBudgetEdit(
            repo = repo,
            month = month,
            bookId = bookId,
            current = view.budget?.money ?: 0,
            remindOn = view.budget?.is_remind == 1L,
            rate = view.budget?.remind_rate ?: com.meow.ledger.shared.manage.DEFAULT_REMIND_RATE,
            carryDown = view.budget?.carry_down == 1L,
            isCopy = view.budget?.is_copy == 1L,
            readOnly = month != currentMonth,
            onBack = backToBudget,
        )
        page == "budget-drill" -> BudgetDrillPage(
            title = "计入预算的支出",
            hint = "这些支出按分类消耗预算，已扣掉退款",
            bills = view.includedBills,
            refunds = view.refunds,
            emptyAction = "去记一笔",
            onEmptyAction = onCompose,
            onOpenBill = onOpenBill,
            onBack = backToBudget,
        )
        page == "budget-excluded" -> BudgetDrillPage(
            title = "不计入预算的支出",
            hint = "这些支出标了「不计入预算」，不影响预算余额",
            bills = view.excludedBills,
            refunds = view.refunds,
            emptyAction = "返回预算",
            onEmptyAction = backToBudget,
            onOpenBill = onOpenBill,
            onBack = backToBudget,
        )
        page.startsWith("budget-cate") -> {
            val id = page.substringAfter(':').toLongOrNull()
            val category = view.categories.firstOrNull { it.categoryId == id }
            if (category == null) {
                Missing("分类不存在", backToBudget)
            } else {
                CategoryBudgetDetail(
                    category = category,
                    carryIn = view.carryIn,
                    onEdit = { onOpen("budget-edit:${category.categoryId}") },
                    onBack = backToBudget,
                )
            }
        }
        page.startsWith("budget-edit") -> {
            val id = page.substringAfter(':').toLongOrNull()
            val category = view.categories.firstOrNull { it.categoryId == id }
            if (category == null) {
                Missing("分类不存在", backToBudget)
            } else {
                CategoryBudgetEdit(
                    repo = repo,
                    month = month,
                    bookId = bookId,
                    categoryId = category.categoryId,
                    title = category.title,
                    current = category.money,
                    readOnly = month != currentMonth,
                    onBack = backToBudget,
                )
            }
        }
        else -> BudgetHome(
            repo = repo,
            view = view,
            books = books,
            bookId = bookId,
            today = today,
            onSelectBook = onSelectBook,
            onMonthDelta = onMonthDelta,
            onOpen = onOpen,
            onBack = onBack,
        ) { budgetRevision++ }
    }
}

@Composable
private fun BudgetHome(
    repo: BudgetRepository,
    view: BudgetView,
    books: List<Pair<Long, String>>,
    bookId: Long,
    today: Long,
    onSelectBook: (Long) -> Unit,
    onMonthDelta: (Int) -> Unit,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onDataChanged: () -> Unit,
) {
    val palette = LocalPalette.current
    val budget = view.budget
    var notice by remember { mutableStateOf("") }
    var confirmYearCopy by remember { mutableStateOf(false) }
    val currentYear = (view.yearMonth / 100).toInt()
    val fromYear = currentYear - 1
    val days = remainingDays(view.yearMonth, today, view.monthStartDate)
    val perDay = dailyAvailable(view.remaining, days)
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("预算", onBack)
        BudgetScope(books, bookId, onSelectBook, view.yearMonth, onMonthDelta)
        if (notice.isNotEmpty()) {
            Text(notice, color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassCard(onClick = { onOpen("budget-drill") }) {
                if (budget == null) {
                    Text("这个月还没有预算", color = palette.textPrimary, fontWeight = FontWeight.Medium)
                    Text(
                        "设一个总额，超支时会标红；也可以直接复制上月预算",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                } else {
                    BudgetHeadline(view)
                }
            }
            if (budget != null && view.carryIn > 0) {
                Text(
                    "含上月结转 ${centsToYuan(view.carryIn)} 元，本月可用 ${centsToYuan(view.effectiveTotal)} 元",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                )
            }
            if (budget != null && perDay != null) {
                Text(
                    if (days <= 0) "这个月已过完" else "剩 $days 天，日均可用 ${centsToYuan(perDay)} 元",
                    color = if (view.overspent) palette.danger else palette.textSecondary,
                    fontSize = 12.sp,
                )
            }
            if (view.excludedSpent > 0) {
                GlassCard(onClick = { onOpen("budget-excluded") }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("不计入预算的支出", color = palette.textPrimary, fontSize = 14.sp)
                        Text("${centsToYuan(view.excludedSpent)} 元 ›", color = palette.textSecondary, fontSize = 13.sp)
                    }
                }
            }
            val included = view.categories.filter { it.money > 0 || it.acfMoney > 0 }
            val excluded = view.categories.filter { it.money == 0L && it.acfMoney == 0L }
            if (included.isNotEmpty()) {
                Text(
                    "包含的分类预算（${included.size}）· 合计 ${centsToYuan(view.categoryTotal)} 元",
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                )
                included.forEach { category -> CateCard(category, onOpen) }
            }
            if (excluded.isNotEmpty()) {
                Text(
                    "未设分类预算（${excluded.size}）· 这些分类仍计入总预算",
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                )
                excluded.forEach { category -> CateCard(category, onOpen) }
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (budget == null) {
                ActionButton("复制上月预算", true) {
                    notice = if (repo.copyPrevious(view.yearMonth, view.bookId) == null) "上月没有预算可复制" else "已复制上月预算"
                    onDataChanged()
                }
            }
            ActionButton("设置月预算", true) { onOpen("budget-set") }
            ActionButton("复制年预算", true) { confirmYearCopy = true }
        }
    }
    if (confirmYearCopy) {
        DangerConfirmDialog(
            title = "复制年预算",
            message = "从 $fromYear 年复制到 $currentYear 年，已设置预算的月份会跳过，不会覆盖。",
            confirmLabel = "确认复制",
            onConfirm = {
                val count = repo.copyYear(fromYear, currentYear, view.bookId)
                notice = if (count == 0) "来源年没有预算可复制" else "已复制 $count 个月预算"
                confirmYearCopy = false
                onDataChanged()
            },
            onDismiss = { confirmYearCopy = false },
        )
    }
}

/** 总预算卡：进度条 + 三态色 + 有效总额 / 已用 / 剩余或超支。 */
@Composable
private fun BudgetHeadline(view: BudgetView) {
    val palette = LocalPalette.current
    val ratio = view.usedPercent
    val tone = when {
        view.overspent -> palette.danger
        ratio >= 80 -> palette.sunny
        else -> palette.brand
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("本月预算 ${centsToYuan(view.effectiveTotal)} 元", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text("已用 $ratio%", color = tone, fontSize = 13.sp)
    }
    BudgetProgress(view.spent, view.effectiveTotal, tone)
    Text(
        "已用 ${centsToYuan(view.spent)} 元 · " + if (view.overspent) {
            "超支 ${centsToYuan(-view.remaining)} 元"
        } else {
            "剩余 ${centsToYuan(view.remaining)} 元"
        },
        color = if (view.overspent) palette.danger else palette.textSecondary,
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 6.dp),
    )
    val remindRate = view.budget?.remind_rate
    if (view.budget?.is_remind == 1L && remindRate != null) {
        Text("剩余 $remindRate% 时提醒", color = palette.textSecondary, fontSize = 12.sp)
    }
    Text("点开看计入预算的支出 ›", color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun BudgetProgress(spent: Long, total: Long, tone: androidx.compose.ui.graphics.Color) {
    val palette = LocalPalette.current
    val fraction = if (total <= 0L) 0f else (spent.toFloat() / total).coerceIn(0f, 1f)
    Box(
        Modifier.fillMaxWidth().padding(top = 8.dp).height(6.dp)
            .clip(RoundedCornerShape(3.dp)).background(palette.divider),
    ) {
        Box(Modifier.fillMaxWidth(fraction).height(6.dp).background(tone))
    }
}

@Composable
private fun CateCard(category: CategoryBudget, onOpen: (String) -> Unit) {
    val palette = LocalPalette.current
    val over = category.effective > 0 && category.spent > category.effective
    GlassCard(onClick = { onOpen("budget-cate:${category.categoryId}") }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(category.title, color = palette.textPrimary)
            Text(
                if (category.effective == 0L) "未设预算" else "${centsToYuan(category.spent)} / ${centsToYuan(category.effective)}",
                color = if (over) palette.danger else palette.textSecondary,
                fontSize = 12.sp,
            )
        }
        if (category.acfMoney > 0) {
            Text(
                "本月 ${centsToYuan(category.money)} + 结转 ${centsToYuan(category.acfMoney)}",
                color = palette.textSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** 账本 + 年月选择器，显式展示当前值，切换不丢其它条件（交互纪律 §6.5）。 */
@Composable
private fun BudgetScope(
    books: List<Pair<Long, String>>,
    selectedBookId: Long,
    onSelectBook: (Long) -> Unit,
    month: Long,
    onMonthDelta: (Int) -> Unit,
) {
    val palette = LocalPalette.current
    var picking by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
            .background(palette.searchBg, RoundedCornerShape(6.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (books.firstOrNull { it.first == selectedBookId }?.second ?: "默认账本") + "  ▾",
            Modifier.weight(1f).clickable { picking = true }.padding(12.dp),
            color = palette.textPrimary,
            fontSize = 14.sp,
            maxLines = 1,
        )
        Text("‹", Modifier.clickable { onMonthDelta(-1) }.padding(horizontal = 10.dp, vertical = 8.dp), color = palette.textPrimary)
        Text("${month / 100}.${(month % 100).toString().padStart(2, '0')}", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text("›", Modifier.clickable { onMonthDelta(1) }.padding(horizontal = 10.dp, vertical = 8.dp), color = palette.textPrimary)
    }
    if (picking) {
        BookPicker(books, selectedBookId, onSelectBook, { picking = false })
    }
}

@Composable
private fun CategoryBudgetDetail(
    category: CategoryBudget,
    carryIn: Long,
    onEdit: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(category.title, onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassCard {
                Text("分类可用 ${centsToYuan(category.effective)} 元", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text("本月设定 ${centsToYuan(category.money)} 元", color = palette.textSecondary, fontSize = 12.sp)
                if (category.acfMoney > 0) {
                    Text("上月结转 ${centsToYuan(category.acfMoney)} 元", color = palette.textSecondary, fontSize = 12.sp)
                }
                Text(
                    "已用 ${centsToYuan(category.spent)} 元 · " + if (category.spent > category.effective) {
                        "超支 ${centsToYuan(category.spent - category.effective)} 元"
                    } else {
                        "剩余 ${centsToYuan(category.effective - category.spent)} 元"
                    },
                    color = if (category.spent > category.effective) palette.danger else palette.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (carryIn > 0) {
                Text(
                    "分类结转按分类自身的剩余额度计算，可能与总预算结转不同",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                )
            }
        }
        Box(Modifier.padding(16.dp)) {
            ActionButton("修改这个分类的预算", true, onEdit)
        }
    }
}

/** 钻取：计入/不计入预算的支出明细。点一行进账单详情。 */
@Composable
private fun BudgetDrillPage(
    title: String,
    hint: String,
    bills: List<com.meow.ledger.shared.db.Bill>,
    refunds: Map<String, Long>,
    emptyAction: String,
    onEmptyAction: () -> Unit,
    onOpenBill: (String) -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(title, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(hint, color = palette.textSecondary, fontSize = 12.sp)
            if (bills.isEmpty()) {
                Empty(title = "这个月没有相关支出", hint = "记一笔后就会出现在这里", action = emptyAction, onAction = onEmptyAction)
            } else {
                bills.sortedByDescending { it.day }.forEach { bill ->
                    GlassCard(onClick = { onOpenBill(bill.client_id) }) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(bill.desc.ifBlank { "未填写" }, color = palette.textPrimary, fontSize = 14.sp)
                                Text(dayLabel(bill.day), color = palette.textSecondary, fontSize = 11.sp)
                            }
                            Text("${centsToYuan(netPaid(bill.money, refunds[bill.client_id] ?: 0))} 元", color = palette.danger, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun dayLabel(day: Long): String {
    val text = day.toString()
    return if (text.length == 8) "${text.substring(4, 6)}-${text.substring(6, 8)}" else text
}

/** 月预算。金额留空或填 0 会清掉这个月的预算，必须二次确认。 */
@Composable
private fun MonthBudgetEdit(
    repo: BudgetRepository,
    month: Long,
    bookId: Long,
    current: Long,
    remindOn: Boolean,
    rate: Long,
    carryDown: Boolean,
    isCopy: Boolean,
    readOnly: Boolean,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    var money by rememberSaveable { mutableStateOf(if (current == 0L) "" else centsToYuan(current)) }
    var remind by rememberSaveable { mutableStateOf(remindOn) }
    var remindRate by rememberSaveable { mutableStateOf(rate.toString()) }
    var carry by rememberSaveable { mutableStateOf(carryDown) }
    var copy by rememberSaveable { mutableStateOf(isCopy) }
    var error by rememberSaveable { mutableStateOf("") }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("月预算", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (readOnly) {
                Text("历史月份只读，预算只能在当月修改", color = palette.textSecondary, fontSize = 12.sp)
            }
            Field("预算金额（元）", money, if (readOnly) null else ({ money = it }), "0 表示清除本月预算")
            if (!readOnly) {
                ChoiceChip(if (remind) "已开超支提醒" else "超支提醒关", remind) { remind = !remind }
                if (remind) Field("提醒比例（剩余 %）", remindRate, { remindRate = it.filter { c -> c.isDigit() }.take(3) }, "50")
                ChoiceChip(if (carry) "结余结转下月" else "结余不结转", carry) { carry = !carry }
                ChoiceChip(if (copy) "下月只复制额度" else "下月不自动生成", copy) { copy = !copy }
                Text(
                    "结转：本月没花完的钱加到下月预算；超支不产生负结转。",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                )
            }
            if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 13.sp)
        }
        Box(Modifier.padding(16.dp)) {
            ActionButton(if (readOnly) "返回" else "保存", true) {
                if (readOnly) {
                    onBack()
                    return@ActionButton
                }
                val cents = if (money.isBlank()) 0 else toCents(money)
                if (cents == null) {
                    error = "请输入有效金额（最多两位小数）"
                    return@ActionButton
                }
                if (cents == 0L) {
                    confirmClear = true
                    return@ActionButton
                }
                repo.save(
                    month, cents, remind, remindRate.toLongOrNull() ?: com.meow.ledger.shared.manage.DEFAULT_REMIND_RATE,
                    bookId, carryDown = carry, isCopy = copy,
                )
                onBack()
            }
        }
    }
    if (confirmClear) {
        DangerConfirmDialog(
            title = "清除本月预算",
            message = "会删掉这个月的总预算和全部分类预算，已记录的账单不受影响。",
            confirmLabel = "确认清除",
            onConfirm = {
                repo.clear(month, bookId)
                confirmClear = false
                onBack()
            },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
private fun CategoryBudgetEdit(
    repo: BudgetRepository,
    month: Long,
    bookId: Long,
    categoryId: Long,
    title: String,
    current: Long,
    readOnly: Boolean,
    onBack: () -> Unit,
) {
    val palette = LocalPalette.current
    var money by rememberSaveable { mutableStateOf(if (current == 0L) "" else centsToYuan(current)) }
    var error by rememberSaveable { mutableStateOf("") }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(title, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (readOnly) {
                Text("历史月份只读，分类预算只能在当月修改", color = palette.textSecondary, fontSize = 12.sp)
            }
            Field("预算金额（元）", money, if (readOnly) null else ({ money = it }), "0 表示清除")
            if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 13.sp)
            Text("保存后立即生效，已用金额按本月支出扣掉退款计算", color = palette.textSecondary, fontSize = 12.sp)
        }
        Box(Modifier.padding(16.dp)) {
            ActionButton(if (readOnly) "返回" else "保存", true) {
                if (readOnly) {
                    onBack()
                    return@ActionButton
                }
                val cents = if (money.isBlank()) 0 else toCents(money)
                if (cents == null) {
                    error = "请输入有效金额（最多两位小数）"
                    return@ActionButton
                }
                if (cents == 0L) {
                    confirmClear = true
                    return@ActionButton
                }
                repo.saveCategory(month, categoryId, cents, bookId)
                onBack()
            }
        }
    }
    if (confirmClear) {
        DangerConfirmDialog(
            title = "清除分类预算",
            message = "会删掉「$title」这个月的分类预算，已记录的账单不受影响。",
            confirmLabel = "确认清除",
            onConfirm = {
                repo.removeCategory(month, categoryId, bookId)
                confirmClear = false
                onBack()
            },
            onDismiss = { confirmClear = false },
        )
    }
}
