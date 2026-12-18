package com.meow.ledger.ui.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.db.Save_plan
import com.meow.ledger.shared.db.Save_plan_item
import com.meow.ledger.shared.manage.PLAN_CYCLE_DAY
import com.meow.ledger.shared.manage.PLAN_CYCLE_MONTH
import com.meow.ledger.shared.manage.PLAN_CYCLE_NONE
import com.meow.ledger.shared.manage.PLAN_CYCLE_WEEK
import com.meow.ledger.shared.manage.PLAN_ICONS
import com.meow.ledger.shared.manage.PLAN_TYPE_DAY365
import com.meow.ledger.shared.manage.PLAN_TYPE_FIXED
import com.meow.ledger.shared.manage.PLAN_TYPE_MONTH12
import com.meow.ledger.shared.manage.PlanRepository
import com.meow.ledger.shared.manage.SAVE_PLAN_DONE
import com.meow.ledger.shared.manage.SAVE_PLAN_TEMPLATES
import com.meow.ledger.shared.manage.SavePlanDraft
import com.meow.ledger.shared.manage.cellAmountCents
import com.meow.ledger.shared.manage.dayToMillis
import com.meow.ledger.shared.manage.defaultCycleMoneyCents
import com.meow.ledger.shared.manage.defaultPeriods
import com.meow.ledger.shared.manage.effectivePlanPeriods
import com.meow.ledger.shared.manage.planMoneyCents
import com.meow.ledger.shared.manage.saveTemplateName
import com.meow.ledger.shared.stats.validStatsDay
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.DangerConfirmDialog
import com.meow.ledger.ui.theme.LocalPalette

@Composable
internal fun SavePlanList(repo: PlanRepository, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    var amountsVisible by rememberSaveable { mutableStateOf(true) }
    var archived by rememberSaveable { mutableStateOf(false) }
    // 0 已是合法模板（365天存钱），「全部」改用一个不与模板或愿望哨兵冲突的负数。
    var typeId by rememberSaveable { mutableStateOf(ALL_TYPES) }
    val plans = remember(version, archived, typeId) {
        val source = if (archived) repo.archivedSavePlans() else repo.savePlans()
        source.filter { typeId == ALL_TYPES || it.type_id == typeId }
    }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("存钱计划", onBack)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceChip("进行中", !archived) { archived = false }
            ChoiceChip("已归档", archived) { archived = true }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceChip("全部", typeId == ALL_TYPES) { typeId = ALL_TYPES }
            SAVE_TYPES.forEach { (id, label) -> ChoiceChip(label, typeId == id) { typeId = id } }
            ChoiceChip("愿望清单", false) { onOpen("wishes") }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SavePlanTotals(plans, amountsVisible) { amountsVisible = !amountsVisible }
            if (plans.isEmpty()) Empty(
                if (archived) "没有归档的计划" else "还没有存钱计划",
                if (archived) "归档后的计划会出现在这里" else "定一个目标，每次存入都有记录",
                if (archived) "查看进行中" else "新建计划",
            ) {
                if (archived) archived = false else onOpen("save-plan-new")
            }
            plans.forEach { plan ->
                GlassCard(onClick = { onOpen("save-plan:${plan.id}") }) {
                    SavePlanSummary(plan, amountsVisible)
                }
            }
        }
        Box(Modifier.padding(16.dp)) { ActionButton("新建存钱计划", true) { onOpen("save-plan-new") } }
    }
}

@Composable
internal fun SavePlanTotals(
    plans: List<Save_plan>,
    visible: Boolean,
    onToggleVisible: () -> Unit,
) {
    val palette = LocalPalette.current
    val target = plans.sumOf { it.target_money }
    val saved = plans.sumOf { it.saved_money }
    val remaining = plans.sumOf { (it.target_money - it.saved_money).coerceAtLeast(0L) }
    val progress = saved.toFloat() / target.coerceAtLeast(1L)
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("汇总", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            ChoiceChip(if (visible) "隐藏金额" else "显示金额", !visible) { onToggleVisible() }
        }
        Spacer(Modifier.height(8.dp))
        Text("目标合计 ${if (visible) centsToYuan(target) else "••••"} 元", color = palette.textSecondary, fontSize = 12.sp)
        Text("已存合计 ${if (visible) centsToYuan(saved) else "••••"} 元", color = palette.textSecondary, fontSize = 12.sp)
        Text("待存合计 ${if (visible) centsToYuan(remaining) else "••••"} 元", color = palette.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        ProgressBar(progress)
    }
}

@Composable
internal fun SavePlanSummary(plan: Save_plan, amountsVisible: Boolean = true) {
    val palette = LocalPalette.current
    val target = plan.target_money.coerceAtLeast(1)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(plan.name, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(saveTemplateName(plan.type_id), color = palette.textSecondary, fontSize = 12.sp)
        }
        Text(
            if (amountsVisible) "已存 ${centsToYuan(plan.saved_money)} / ${centsToYuan(plan.target_money)} 元" else "已存 •••• / •••• 元",
            color = palette.textSecondary,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        ProgressBar(plan.saved_money.toFloat() / target)
    }
}

@Composable
internal fun SavePlanEdit(repo: PlanRepository, id: String, onBack: () -> Unit) {
    val palette = LocalPalette.current
    val existing = remember(id) { if (id.isEmpty()) null else repo.savePlan(id) }
    val isNew = id.isEmpty()
    // 新建默认选中 365 天模板；记住 id 作为 key，切到别的计划时草稿不会串。
    val seedType = PLAN_TYPE_DAY365
    val seedCycle = PLAN_CYCLE_DAY
    val seedCm = defaultCycleMoneyCents(seedType)
    val seedPeriods = defaultPeriods(seedType, seedCycle)
    val seedMoney = planMoneyCents(seedType, seedCm, seedPeriods)
    var name by rememberSaveable(id) { mutableStateOf(existing?.name ?: "") }
    var typeId by rememberSaveable(id) { mutableStateOf(existing?.type_id ?: seedType) }
    var cycle by rememberSaveable(id) { mutableStateOf(existing?.plan_cycle ?: seedCycle) }
    var cycleMoney by rememberSaveable(id) {
        mutableStateOf(existing?.cycle_money?.let { if (it > 0L) centsToYuan(it) else "" } ?: centsToYuan(seedCm))
    }
    var periods by rememberSaveable(id) {
        // 老库升级的存量计划 periods 为 0，按模板与周期回退，编辑页不再总是空白。
        mutableStateOf(
            existing?.let {
                val eff = effectivePlanPeriods(it.type_id, it.plan_cycle, it.periods)
                if (eff > 0L) eff.toString() else ""
            } ?: seedPeriods.toString(),
        )
    }
    var money by rememberSaveable(id) {
        mutableStateOf(existing?.let { centsToYuan(it.target_money) } ?: centsToYuan(seedMoney))
    }
    var startDate by rememberSaveable(id) {
        mutableStateOf(existing?.start_date?.let { if (it > 0L) com.meow.ledger.shared.auto.billDayOf(it).toString() else "" } ?: "")
    }
    var endDate by rememberSaveable(id) {
        mutableStateOf(existing?.end_date?.let { if (it > 0L) com.meow.ledger.shared.auto.billDayOf(it).toString() else "" } ?: "")
    }
    var icon by rememberSaveable(id) { mutableStateOf(existing?.icon ?: PLAN_ICONS.first()) }
    var desc by rememberSaveable(id) { mutableStateOf(existing?.desc ?: "") }
    var error by remember { mutableStateOf("") }
    if (!isNew && existing == null) { Missing("计划不存在", onBack); return }

    fun applyTemplate(type: Long) {
        typeId = type
        cycle = when (type) {
            PLAN_TYPE_DAY365 -> PLAN_CYCLE_DAY
            PLAN_TYPE_MONTH12 -> PLAN_CYCLE_MONTH
            PLAN_TYPE_FIXED -> PLAN_CYCLE_MONTH
            else -> PLAN_CYCLE_NONE
        }
        val cm = defaultCycleMoneyCents(type)
        cycleMoney = if (cm == 0L) "" else centsToYuan(cm)
        val p = defaultPeriods(type, cycle)
        periods = if (p == 0L) "" else p.toString()
        money = centsToYuan(planMoneyCents(type, cm, p))
        desc = ""
        error = ""
    }

    // 即时校验：输入照收不吞字符，只在下面标红提示。
    val cycleMoneyInvalid = cycleMoney.isNotBlank() && toCents(cycleMoney) == null
    val periodsInvalid = periods.isNotBlank() && (periods.trim().toLongOrNull() ?: -1L) < 0L
    val moneyInvalid = money.isBlank() || (toCents(money) ?: 0L) <= 0L
    val startDateInvalid = startDate.isNotBlank() && (startDate.toLongOrNull()?.let { !validStatsDay(it) } ?: true)
    val endDateInvalid = endDate.isNotBlank() && (endDate.toLongOrNull()?.let { !validStatsDay(it) } ?: true)
    val cycleMoneyChange: ((String) -> Unit)? = if (isNew) { { v: String -> cycleMoney = v } } else null
    val periodsChange: ((String) -> Unit)? =
        if (isNew) { { v: String -> periods = v.filter { c -> c.isDigit() }.take(4) } } else null
    val moneyChange: ((String) -> Unit)? = if (isNew) { { v: String -> money = v } } else null
    val startDateChange: ((String) -> Unit)? =
        if (isNew) { { v: String -> startDate = v.filter { c -> c.isDigit() }.take(8) } } else null
    val endDateChange: ((String) -> Unit)? =
        if (isNew) { { v: String -> endDate = v.filter { c -> c.isDigit() }.take(8) } } else null
    val descChange: ((String) -> Unit)? = if (isNew) { { v: String -> desc = v } } else null

    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(if (isNew) "新建存钱计划" else "编辑存钱计划", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Field("名称", name, { name = it }, "例如：旅行")
            if (isNew) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("旅行", "买电脑", "换新手机", "应急基金").forEach { wish ->
                        ChoiceChip(wish, name == wish) { name = wish }
                    }
                }
                Text("选择模板（自动带出周期、每格金额、期数与目标）", color = palette.textSecondary, fontSize = 12.sp)
                SAVE_PLAN_TEMPLATES.forEach { tpl ->
                    GlassCard(onClick = { applyTemplate(tpl.type) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(planIconGlyph(tpl.icon), fontSize = 20.sp)
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text(tpl.name, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text(tpl.desc, color = palette.textSecondary, fontSize = 12.sp)
                            }
                            if (typeId == tpl.type) Text("✓", color = palette.brand, fontSize = 18.sp)
                        }
                    }
                }
            } else {
                Text("模板：${saveTemplateName(typeId)}（编辑时模板、周期与期数不可改）", color = palette.textSecondary, fontSize = 12.sp)
            }

            Text("周期", color = palette.textSecondary, fontSize = 12.sp)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(PLAN_CYCLE_DAY to "天", PLAN_CYCLE_WEEK to "周", PLAN_CYCLE_MONTH to "月", PLAN_CYCLE_NONE to "无周期")
                    .forEach { (c, label) ->
                        ChoiceChip(label, cycle == c, if (isNew) { { cycle = c } } else { {} })
                    }
            }

            Field("每格金额（元）", cycleMoney, cycleMoneyChange, "按模板带出，可改")
            if (cycleMoneyInvalid) FieldError("每格金额不是有效金额")
            Field("期数", periods, periodsChange, "0 表示不按周期打卡")
            if (periodsInvalid) FieldError("期数要是不小于 0 的整数")
            Field("目标金额（元）", money, moneyChange, "0.00")
            if (moneyInvalid) FieldError("目标金额要大于 0")
            if (!isNew) Text("编辑时目标金额不可改，避免历史存入与目标口径错位。", color = palette.textSecondary, fontSize = 12.sp)

            Field("开始日期 yyyyMMdd（可空）", startDate, startDateChange, "默认今天")
            if (startDateInvalid) FieldError("开始日期不是有效日期")
            Field("结束日期 yyyyMMdd（可空）", endDate, endDateChange, "可空")
            if (endDateInvalid) FieldError("结束日期不是有效日期")

            Text("封面", color = palette.textSecondary, fontSize = 12.sp)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PLAN_ICONS.forEach { ChoiceChip(it, icon == it) { icon = it } }
            }
            Field("备注", desc, descChange, "可选")

            if (!isNew && existing != null) {
                Text("归档或恢复可随时反悔，删除会一并删掉存入记录。", color = palette.textSecondary, fontSize = 12.sp)
            }
            if (error.isNotEmpty()) FieldError(error)
        }
        Box(Modifier.padding(16.dp)) {
            ActionButton("保存", true) {
                if (name.isBlank()) { error = "请填写名称"; return@ActionButton }
                val cents = toCents(money)
                if (cents == null || cents <= 0L) { error = "请填写大于 0 的目标金额"; return@ActionButton }
                if (cycleMoneyInvalid) { error = "每格金额不是有效金额"; return@ActionButton }
                if (periodsInvalid) { error = "期数要是不小于 0 的整数"; return@ActionButton }
                if (startDateInvalid || endDateInvalid) { error = "日期不是有效日期"; return@ActionButton }
                if (isNew) {
                    val cm = if (cycleMoney.isBlank()) 0L else toCents(cycleMoney)!!
                    val p = if (periods.isBlank()) 0L else periods.trim().toLong()
                    val sd = if (startDate.isBlank()) 0L else dayToMillis(startDate.toLong())
                    val ed = if (endDate.isBlank()) 0L else dayToMillis(endDate.toLong())
                    repo.createSavePlan(
                        SavePlanDraft(
                            name = name.trim(),
                            icon = icon,
                            planType = typeId,
                            planCycle = cycle,
                            cycleMoneyCents = cm,
                            planMoneyCents = cents,
                            startDate = sd,
                            endDate = ed,
                            periods = p,
                            desc = desc.trim(),
                        ),
                    )
                } else {
                    // 编辑只改名字/封面，沿用旧 plan 的模板与新列，saveSavePlan 内部保留这些列。
                    repo.saveSavePlan(name.trim(), cents, existing!!.type_id, existing.icon, id)
                }
                name = ""; money = ""; typeId = seedType; cycle = seedCycle
                cycleMoney = centsToYuan(seedCm); periods = seedPeriods.toString()
                startDate = ""; endDate = ""; icon = PLAN_ICONS.first(); desc = ""; error = ""
                onBack()
            }
        }
    }
    if (!isNew && existing != null) {
        var danger by remember { mutableStateOf("") }
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.weight(1f)) {
                ActionButton(if (existing.archived == 0L) "归档" else "恢复", true) {
                    if (existing.archived == 0L) repo.archiveSavePlan(id) else repo.unarchiveSavePlan(id)
                    onBack()
                }
            }
            Box(Modifier.weight(1f)) { ActionButton("删除", true) { danger = "delete" } }
        }
        if (danger == "delete") {
            DangerConfirmDialog(
                title = "删除存钱计划",
                message = "删除计划会一并删掉全部存入记录，联动账单也会删除。",
                confirmLabel = "删除",
                onConfirm = {
                    repo.deleteSavePlan(id)
                    danger = ""
                    onBack()
                },
                onDismiss = { danger = "" },
            )
        }
    }
}

@Composable
private fun FieldError(text: String) {
    Text(text, color = LocalPalette.current.danger, fontSize = 12.sp)
}

private fun planIconGlyph(icon: String): String = when (icon) {
    "calendar" -> "📅"
    "coin" -> "🪙"
    "wallet" -> "👛"
    "star" -> "⭐"
    "heart" -> "💗"
    "book" -> "📖"
    "note" -> "📝"
    else -> "💰"
}

@Composable
internal fun SavePlanDetail(
    repo: PlanRepository,
    id: String,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onLedgerChanged: () -> Unit = {},
) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    val plan = remember(version) { repo.savePlan(id) }
    var adding by remember { mutableStateOf(false) }
    var money by rememberSaveable { mutableStateOf("") }
    var remark by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf("") }
    var fromId by rememberSaveable { mutableStateOf(0L) }
    var toId by rememberSaveable { mutableStateOf(0L) }
    // 0 表示让仓储自动挑最小缺失格；>0 表示从打卡格点进来，提交时指定该期号。
    var pendingNum by rememberSaveable { mutableStateOf(0L) }
    var choosing by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var dangerItemId by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val assets = remember { repo.assets() }
    if (plan == null) { Missing("计划不存在", onBack); return }
    val items = remember(version) { repo.saveItems(id) }
    // 期数为 0 的存量计划按模板与周期回退，否则老库永远看不到打卡网格。
    val gridPeriods = effectivePlanPeriods(plan.type_id, plan.plan_cycle, plan.periods, items.size)
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(plan.name, onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassCard { SavePlanSummary(plan) }
            if (gridPeriods > 0L) {
                SaveCheckinGrid(
                    plan = plan,
                    periods = gridPeriods,
                    items = items,
                    onSaved = { item -> dangerItemId = item.id },
                    onUnsaved = { num, amount ->
                        pendingNum = num
                        money = centsToYuan(amount)
                        adding = true
                    },
                    onAdd = {
                        pendingNum = 0L
                        money = ""
                        adding = true
                    },
                )
            }
            Text("存入记录", color = palette.textSecondary, fontSize = 12.sp)
            if (items.isEmpty()) Empty("还没有存入记录", "填一笔金额，记到这个计划里", "记一笔存入") { adding = true }
            items.forEach { item ->
                SaveItemRow(
                    item = item,
                    onCancel = { dangerItemId = item.id },
                    onSaveRemark = { repo.updateSaveItemRemark(id, item.id, it); version += 1 },
                )
            }
            if (adding) {
                Field("存入金额（元）", money, { money = it }, "0.00")
                Field("备注", remark, { remark = it }, "可选")
                ChoiceChip("转出账户：${assetName(assets, fromId)}", false) { choosing = "from" }
                ChoiceChip("转入账户：${assetName(assets, toId)}", false) { choosing = "to" }
                Field("日期 yyyyMMdd", day, { day = it.filter { c -> c.isDigit() }.take(8) }, "默认今天")
                if (day.isNotEmpty() && !validStatsDay(day.toLongOrNull() ?: 0L)) {
                    Text("日期不是有效日期", color = palette.danger, fontSize = 12.sp)
                }
                Text(
                    "转出与转入账户不同，才会生成联动账单；只填一边则只记计划。",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                )
                if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 12.sp)
            }
        }
        when {
            dangerItemId.isNotEmpty() -> DangerConfirmDialog(
                title = "取消这笔存入",
                message = "取消后这笔金额会从已存里扣回，联动账单也会删除。",
                confirmLabel = "取消存入",
                onConfirm = {
                    if (repo.cancelSaveItem(id, dangerItemId)) onLedgerChanged()
                    dangerItemId = ""
                    version += 1
                },
                onDismiss = { dangerItemId = "" },
            )
            choosing.isNotEmpty() -> ChoiceSheet(
                title = if (choosing == "from") "转出账户" else "转入账户",
                options = listOf("不关联账户") + assets.map { it.name },
                onChoose = { index ->
                    val chosen = if (index == 0) 0L else assets.getOrNull(index - 1)?.id ?: 0L
                    if (choosing == "from") fromId = chosen else toId = chosen
                    choosing = ""
                },
                onDismiss = { choosing = "" },
            )
            confirm.isNotEmpty() -> ConfirmBar(
                text = when (confirm) {
                    "archive" -> "归档后不再出现在进行中。"
                    "restore" -> "恢复后计划会重新出现在进行中。"
                    "done" -> "标记达成后计划会保留，但不再提示继续存入。"
                    else -> "删除计划会一并删掉全部存入记录，联动账单也会删除。确定删除吗？"
                },
                onCancel = { confirm = "" },
                onConfirm = {
                    when (confirm) {
                        "archive" -> repo.archiveSavePlan(id)
                        "restore" -> repo.unarchiveSavePlan(id)
                        "done" -> repo.grantSavePlan(id)
                        else -> repo.deleteSavePlan(id)
                    }
                    // 归档与恢复留在本页刷新，删除后计划已不存在，回列表。
                    if (confirm == "delete") onBack() else version += 1
                    confirm = ""
                },
                // 归档和恢复可逆；删除与标记达成都要明确确认，确认键用 danger token。
                danger = confirm != "archive" && confirm != "restore",
            )
            adding -> Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { ActionButton("取消", true) { adding = false; pendingNum = 0L } }
                Box(Modifier.weight(1f)) {
                    ActionButton("记一笔", true) {
                        val cents = toCents(money)
                        if (cents == null || cents <= 0) { error = "请填写大于 0 的金额"; return@ActionButton }
                        val dayValue = if (day.isEmpty()) 0L else day.toLongOrNull()
                        if (dayValue == null || !validStatsDay(dayValue)) {
                            error = "日期不是有效日期"
                            return@ActionButton
                        }
                        val linkedBill = fromId > 0L && toId > 0L && fromId != toId
                        repo.addSaveItem(id, cents, remark, fromId, toId, dayValue, num = pendingNum)
                        if (linkedBill) onLedgerChanged()
                        money = ""; remark = ""; day = ""; fromId = 0L; toId = 0L; pendingNum = 0L
                        error = ""; adding = false; version += 1
                    }
                }
            }
            else -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton("记一笔存入", plan.archived == 0L) { pendingNum = 0L; adding = true }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { ActionButton("编辑", true) { onOpen("save-plan-edit:$id") } }
                    Box(Modifier.weight(1f)) {
                        ActionButton(if (plan.archived == 0L) "归档" else "恢复", true) {
                            confirm = if (plan.archived == 0L) "archive" else "restore"
                        }
                    }
                }
                ActionButton("删除", true) { confirm = "delete" }
                if (plan.status != SAVE_PLAN_DONE) ActionButton("标记达成", true) { confirm = "done" }
            }
        }
    }
}

/**
 * 打卡网格：对齐样本 SaveMoneyDetailsActivity 的 3 列 GridLayoutManager。
 * 已存格高亮且点击取消存入，未存格点击带出该格金额，末尾「+」自动选下一格。
 */
@Composable
private fun SaveCheckinGrid(
    plan: Save_plan,
    periods: Long,
    items: List<Save_plan_item>,
    onSaved: (Save_plan_item) -> Unit,
    onUnsaved: (num: Long, amountCents: Long) -> Unit,
    onAdd: () -> Unit,
) {
    val palette = LocalPalette.current
    val savedByNum = items.associateBy { it.num }
    val total = periods.coerceIn(1L, 1000L).toInt()
    Text("打卡（共 $periods 期，已存 ${items.size} 期）", color = palette.textSecondary, fontSize = 12.sp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..total).chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { num ->
                    val saved = savedByNum[num.toLong()]
                    val amount = cellAmountCents(plan.type_id, plan.cycle_money, num.toLong())
                    Box(
                        Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (saved != null) palette.brand else palette.searchBg)
                            .clickable {
                                if (saved != null) onSaved(saved) else onUnsaved(num.toLong(), amount)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$num\n${centsToYuan(amount)}",
                            color = if (saved != null) palette.paper else palette.textPrimary,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(10.dp))
                .background(palette.mint)
                .clickable(onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) {
            Text("+ 另存一期（自动选下一格）", color = palette.ink, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun SaveItemRow(
    item: Save_plan_item,
    onCancel: () -> Unit,
    onSaveRemark: (String) -> Unit,
) {
    val palette = LocalPalette.current
    var editing by remember { mutableStateOf(false) }
    var remark by rememberSaveable { mutableStateOf(item.remark) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "第 ${item.num} 笔${if (item.remark.isEmpty()) "" else " · ${item.remark}"}",
                color = palette.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f),
            )
            Text("${centsToYuan(item.money)} 元", color = palette.textPrimary, fontSize = 14.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { editing = !editing },
                colors = ButtonDefaults.textButtonColors(contentColor = palette.brand),
            ) { Text("改备注", fontSize = 12.sp) }
            TextButton(
                onClick = onCancel,
                colors = ButtonDefaults.textButtonColors(contentColor = palette.danger),
            ) { Text("取消", fontSize = 12.sp) }
        }
        if (editing) {
            Field("备注", remark, { remark = it }, "可选")
            TextButton(
                onClick = { onSaveRemark(remark); editing = false },
                colors = ButtonDefaults.textButtonColors(contentColor = palette.brand),
            ) { Text("保存备注", fontSize = 12.sp) }
        }
    }
}

private fun assetName(assets: List<com.meow.ledger.shared.db.Assets>, id: Long): String =
    if (id == 0L) "不关联账户" else assets.firstOrNull { it.id == id }?.name ?: "未知账户"

/** 「全部」筛选哨兵：0 已是合法模板，愿望哨兵是 -1，这里取 -2 避开两者。 */
private const val ALL_TYPES = -2L

/** 五个模板，type 与 save_plan.type_id 一致。 */
internal val SAVE_TYPES: Map<Long, String> = SAVE_PLAN_TEMPLATES.associate { it.type to it.name }

/** 愿望清单：许愿-攒钱-达成，type_id = -1（WISH_TYPE）的存钱计划。 */
@Composable
internal fun WishList(repo: PlanRepository, onBack: () -> Unit) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var confirmId by remember { mutableStateOf<String?>(null) }
    val wishes = remember(version) { repo.wishes() }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("愿望清单", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (wishes.isEmpty()) Empty("还没有愿望", "许一个愿，慢慢攒", "许个愿") { adding = true }
            wishes.forEach { wish ->
                GlassCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(wish.name, color = palette.textPrimary, fontWeight = FontWeight.Medium)
                        Text(
                            "${centsToYuan(wish.saved_money)} / ${centsToYuan(wish.target_money)} 元",
                            color = palette.textPrimary,
                        )
                    }
                    val done = wish.status == SAVE_PLAN_DONE
                    Text(
                        if (done) "已达成" else "还差 ${centsToYuan((wish.target_money - wish.saved_money).coerceAtLeast(0))} 元",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (!done) {
                        Text(
                            "标记达成 ›",
                            color = palette.textPrimary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp).clickable { confirmId = wish.id },
                        )
                    }
                }
            }
            if (adding) {
                Field("愿望（必填）", name, { name = it }, "比如：新手机")
                Field("目标金额（元）", target, { target = it }, "0.00")
                if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 12.sp)
            }
        }
        when {
            confirmId != null -> ConfirmBar(
                text = "标记达成后，这个愿望会显示已达成。",
                onCancel = { confirmId = null },
                onConfirm = {
                    repo.grantSavePlan(confirmId ?: return@ConfirmBar)
                    confirmId = null
                    version++
                },
            )
            adding -> Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { ActionButton("取消", true) { adding = false; error = "" } }
                Box(Modifier.weight(1f)) {
                    ActionButton("许愿", true) {
                        val cents = toCents(target)
                        if (name.isBlank()) { error = "先给愿望起个名字"; return@ActionButton }
                        if (cents == null || cents <= 0) { error = "目标金额要大于 0"; return@ActionButton }
                        repo.addWish(name, cents)
                        name = ""; target = ""; error = ""; adding = false; version++
                    }
                }
            }
        }
    }
}
