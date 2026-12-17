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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meow.ledger.shared.bills.centsToYuan
import com.meow.ledger.shared.bills.toCents
import com.meow.ledger.shared.db.Save_plan
import com.meow.ledger.shared.db.Save_plan_item
import com.meow.ledger.shared.manage.PLAN_ICONS
import com.meow.ledger.shared.manage.PlanRepository
import com.meow.ledger.shared.manage.SAVE_PLAN_DONE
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
    var typeId by rememberSaveable { mutableStateOf(0L) }
    val plans = remember(version, archived, typeId) {
        val source = if (archived) repo.archivedSavePlans() else repo.savePlans()
        source.filter { typeId == 0L || it.type_id == typeId }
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
            ChoiceChip("全部", typeId == 0L) { typeId = 0 }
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
            Text(SAVE_TYPES[plan.type_id] ?: "计划", color = palette.textSecondary, fontSize = 12.sp)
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
    val existing = remember { if (id.isEmpty()) null else repo.savePlan(id) }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var money by rememberSaveable { mutableStateOf(existing?.let { centsToYuan(it.target_money) } ?: "") }
    var typeId by rememberSaveable { mutableStateOf(existing?.type_id ?: 1L) }
    var icon by rememberSaveable { mutableStateOf(existing?.icon ?: PLAN_ICONS.first()) }
    var error by remember { mutableStateOf("") }
    if (id.isNotEmpty() && existing == null) { Missing("计划不存在", onBack); return }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(if (id.isEmpty()) "新建存钱计划" else "编辑存钱计划", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Field("名称", name, { name = it }, "例如：旅行")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("旅行", "买电脑", "换新手机", "应急基金").forEach { wish ->
                    ChoiceChip(wish, name == wish) { name = wish }
                }
            }
            if (id.isEmpty()) {
                Field("目标金额（元）", money, { money = it }, "0.00")
            } else {
                Field("目标金额（元）", money, null, "")
                Text("编辑时目标金额不可改，避免历史存入与目标口径错位。", color = palette.textSecondary, fontSize = 12.sp)
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (id.isEmpty()) {
                    SAVE_TYPES.forEach { (tid, label) -> ChoiceChip(label, typeId == tid) { typeId = tid } }
                } else {
                    ChoiceChip(SAVE_TYPES[typeId] ?: "计划", true) {}
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PLAN_ICONS.forEach { ChoiceChip(it, icon == it) { icon = it } }
            }
            if (id.isNotEmpty() && existing != null) {
                Text("归档或恢复可随时反悔，删除会一并删掉存入记录。", color = palette.textSecondary, fontSize = 12.sp)
            }
            if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 12.sp)
        }
        Box(Modifier.padding(16.dp)) {
            ActionButton("保存", true) {
                val cents = toCents(money)
                if (name.isBlank()) { error = "请填写名称"; return@ActionButton }
                if (cents == null || cents <= 0) { error = "请填写大于 0 的目标金额"; return@ActionButton }
                repo.saveSavePlan(name, cents, typeId, icon, id)
                name = ""; money = ""; typeId = 1L; icon = PLAN_ICONS.first(); error = ""
                onBack()
            }
        }
    }
    if (id.isNotEmpty() && existing != null) {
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
    var choosing by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var dangerItemId by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val assets = remember { repo.assets() }
    if (plan == null) { Missing("计划不存在", onBack); return }
    val items = remember(version) { repo.saveItems(id) }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(plan.name, onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassCard { SavePlanSummary(plan) }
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
                Box(Modifier.weight(1f)) { ActionButton("取消", true) { adding = false } }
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
                        repo.addSaveItem(id, cents, remark, fromId, toId, dayValue)
                        if (linkedBill) onLedgerChanged()
                        money = ""; remark = ""; day = ""; fromId = 0L; toId = 0L
                        error = ""; adding = false; version += 1
                    }
                }
            }
            else -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton("记一笔存入", plan.archived == 0L) { adding = true }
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

internal val SAVE_TYPES = mapOf(1L to "目标计划", 2L to "定额储蓄", 3L to "自由储蓄")

/** 愿望清单：许愿-攒钱-达成，type_id = 0 的存钱计划。 */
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
