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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.LocalPalette

@Composable
internal fun SavePlanList(repo: PlanRepository, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    var archived by remember { mutableStateOf(false) }
    var typeId by remember { mutableStateOf(0L) }
    val plans = remember(version, archived, typeId) {
        val source = if (archived) repo.archivedSavePlans() else repo.savePlans()
        source.filter { typeId == 0L || it.type_id == typeId }
    }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader("存钱计划", onBack)
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            if (plans.isEmpty()) Empty(
                if (archived) "没有归档的计划" else "还没有存钱计划",
                if (archived) "归档后的计划会出现在这里" else "定一个目标，每次存入都有记录",
                if (archived) "" else "新建计划",
            ) { onOpen("save-plan-new") }
            plans.forEach { plan ->
                GlassCard(onClick = { onOpen("save-plan:${plan.id}") }) {
                    SavePlanSummary(plan)
                }
            }
        }
        Box(Modifier.padding(16.dp)) { ActionButton("新建存钱计划", true) { onOpen("save-plan-new") } }
    }
}

@Composable
internal fun SavePlanSummary(plan: Save_plan) {
    val palette = LocalPalette.current
    val target = plan.target_money.coerceAtLeast(1)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(plan.name, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(SAVE_TYPES[plan.type_id] ?: "计划", color = palette.textSecondary, fontSize = 12.sp)
        }
        Text("已存 ${centsToYuan(plan.saved_money)} / ${centsToYuan(plan.target_money)} 元", color = palette.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        ProgressBar(plan.saved_money.toFloat() / target)
    }
}

@Composable
internal fun SavePlanEdit(repo: PlanRepository, id: String, onBack: () -> Unit) {
    val palette = LocalPalette.current
    val existing = remember { if (id.isEmpty()) null else repo.savePlan(id) }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var money by remember { mutableStateOf(existing?.let { centsToYuan(it.target_money) } ?: "") }
    var typeId by remember { mutableStateOf(existing?.type_id ?: 1L) }
    var icon by remember { mutableStateOf(existing?.icon ?: PLAN_ICONS.first()) }
    var error by remember { mutableStateOf("") }
    if (id.isNotEmpty() && existing == null) { Missing("计划不存在", onBack); return }
    Column(Modifier.fillMaxSize().background(palette.appBg)) {
        BackHeader(if (id.isEmpty()) "新建存钱计划" else "编辑存钱计划", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Field("名称", name, { name = it }, "例如：旅行")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("旅行", "买电脑", "换新手机", "应急基金").forEach { wish ->
                    ChoiceChip(wish, name == wish) { name = wish }
                }
            }
            Field("目标金额（元）", money, { money = it }, "0.00")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SAVE_TYPES.forEach { (tid, label) -> ChoiceChip(label, typeId == tid) { typeId = tid } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PLAN_ICONS.forEach { ChoiceChip(it, icon == it) { icon = it } }
            }
            if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 12.sp)
        }
        Box(Modifier.padding(16.dp)) {
            ActionButton("保存", true) {
                val cents = toCents(money)
                if (name.isBlank()) { error = "请填写名称"; return@ActionButton }
                if (cents == null || cents <= 0) { error = "请填写大于 0 的目标金额"; return@ActionButton }
                repo.saveSavePlan(name, cents, typeId, icon, id)
                onBack()
            }
        }
    }
}

@Composable
internal fun SavePlanDetail(repo: PlanRepository, id: String, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    val plan = remember(version) { repo.savePlan(id) }
    var adding by remember { mutableStateOf(false) }
    var money by remember { mutableStateOf("") }
    var remark by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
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
            if (items.isEmpty()) Empty("还没有存入记录", "填一笔金额，记到这个计划里")
            items.forEach { SaveItemRow(it) }
            if (adding) {
                Field("存入金额（元）", money, { money = it }, "0.00")
                Field("备注", remark, { remark = it }, "可选")
                if (error.isNotEmpty()) Text(error, color = palette.danger, fontSize = 12.sp)
            }
        }
        when {
            confirm.isNotEmpty() -> ConfirmBar(
                text = when (confirm) {
                    "archive" -> "归档后不再出现在进行中。"
                    "restore" -> "恢复后计划会重新出现在进行中。"
                    else -> "删除计划会一并删掉存入记录。"
                },
                onCancel = { confirm = "" },
                onConfirm = {
                    when (confirm) {
                        "archive" -> repo.archiveSavePlan(id)
                        "restore" -> repo.unarchiveSavePlan(id)
                        else -> repo.deleteSavePlan(id)
                    }
                    // 归档与恢复留在本页刷新，删除后计划已不存在，回列表。
                    if (confirm == "delete") onBack() else version += 1
                    confirm = ""
                },
                // 归档与恢复都可逆，只有删除是真危险操作。
                danger = confirm != "archive" && confirm != "restore",
            )
            adding -> Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { ActionButton("取消", true) { adding = false } }
                Box(Modifier.weight(1f)) {
                    ActionButton("记一笔", true) {
                        val cents = toCents(money)
                        if (cents == null || cents <= 0) { error = "请填写大于 0 的金额"; return@ActionButton }
                        repo.addSaveItem(id, cents, remark)
                        money = ""; remark = ""; error = ""; adding = false; version += 1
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
                if (plan.archived != 0L) ActionButton("删除", true) { confirm = "delete" }
            }
        }
    }
}

@Composable
internal fun SaveItemRow(item: Save_plan_item) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("第 ${item.num} 笔", color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (item.remark.isNotEmpty()) Text(item.remark, color = palette.textSecondary, fontSize = 12.sp, modifier = Modifier.weight(2f))
        Text("${centsToYuan(item.money)} 元", color = palette.textPrimary, fontSize = 14.sp)
    }
}

internal val SAVE_TYPES = mapOf(1L to "目标计划", 2L to "定额储蓄", 3L to "自由储蓄")

/** 愿望清单：许愿-攒钱-达成，type_id = 0 的存钱计划。 */
@Composable
internal fun WishList(repo: PlanRepository, onBack: () -> Unit) {
    val palette = LocalPalette.current
    var version by remember { mutableStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }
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
