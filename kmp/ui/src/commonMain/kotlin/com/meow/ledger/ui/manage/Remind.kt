package com.meow.ledger.ui.manage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meow.ledger.shared.manage.MemberRemind
import com.meow.ledger.shared.manage.Reminds
import com.meow.ledger.ui.AppGraph
import com.meow.ledger.ui.auto.ActionButton
import com.meow.ledger.ui.auto.BackHeader
import com.meow.ledger.ui.theme.AppTypography
import com.meow.ledger.ui.theme.DangerConfirmDialog
import com.meow.ledger.ui.theme.LocalPalette

private const val NEW_REMINDER = 0L

@Composable
fun RemindScreen(onBack: () -> Unit, onEnabled: () -> Unit = {}) {
    val palette = LocalPalette.current
    val repo = remember { Reminds(AppGraph.database, AppGraph.sync) }
    val drafts = rememberSaveableStateHolder()
    var editorId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var rows by remember { mutableStateOf<List<MemberRemind>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }

    fun reload() {
        loadError = null
        rows = runCatching { repo.list() }.getOrElse {
            loadError = it.message ?: "读取提醒失败"
            null
        }
    }

    fun save(write: () -> Unit): String? {
        val error = runCatching(write).exceptionOrNull()
        if (error != null) return error.message ?: "保存失败，请重试"
        AppGraph.permissionHost?.rescheduleReminders()
        reload()
        return null
    }

    LaunchedEffect(repo) { reload() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackHeader("记账提醒", onBack)
        val items = rows
        if (items == null) {
            if (loadError == null) {
                Text("正在读取提醒…", color = palette.textSecondary, style = AppTypography.bodyMedium)
            } else {
                Text(loadError.orEmpty(), color = palette.danger, style = AppTypography.bodyMedium)
                ActionButton("重试", true, ::reload)
            }
            return@Column
        }
        Text("每天到点发通知，点开就能记一笔。", style = AppTypography.bodyMedium, color = palette.textSecondary)
        actionError?.let { Text(it, color = palette.danger, style = AppTypography.bodyMedium) }
        items.forEach { row ->
            GlassCard(onClick = { actionError = null; editorId = row.id }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.remindTime, style = AppTypography.titleLarge, color = palette.textPrimary)
                        Text(row.title, style = AppTypography.bodyLarge, color = palette.textPrimary)
                        if (row.content.isNotEmpty()) {
                            Text(
                                row.content, style = AppTypography.bodySmall, color = palette.textSecondary,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Switch(
                            checked = row.status == Reminds.STATUS_ON,
                            onCheckedChange = { on ->
                                actionError = save { repo.setStatus(row.id, on) }
                                if (on && actionError == null) onEnabled()
                            },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = palette.brand, checkedThumbColor = palette.cardBg,
                                uncheckedTrackColor = palette.searchBg, uncheckedThumbColor = palette.textSecondary,
                                uncheckedBorderColor = palette.divider,
                            ),
                            modifier = Modifier.semantics { contentDescription = "${row.remindTime} ${row.title}" },
                        )
                        TextButton(
                            enabled = items.size > 1,
                            onClick = { actionError = null; deleteId = row.id },
                        ) {
                            Text("删除", color = if (items.size > 1) palette.danger else palette.textSecondary)
                        }
                    }
                }
            }
        }
        val full = items.size >= Reminds.MAX_REMINDERS
        val hint = when {
            full -> "最多 ${Reminds.MAX_REMINDERS} 条提醒"
            items.size == 1 -> "至少保留 1 条提醒，不需要时可以关闭。"
            items.isEmpty() -> "还没有提醒，新建一条试试。"
            else -> null
        }
        if (hint != null) Text(hint, color = palette.textSecondary, style = AppTypography.bodySmall)
        ActionButton("新建提醒", !full) { actionError = null; editorId = NEW_REMINDER }

        items.firstOrNull { it.id == deleteId }?.let { row ->
            DangerConfirmDialog(
                title = "删除「${row.title}」？",
                message = "删除后该提醒不再触发，且无法恢复。",
                confirmLabel = "删除",
                onConfirm = {
                    actionError = save { repo.delete(row.id) }
                    if (actionError == null) drafts.removeState(row.id)
                    deleteId = null
                },
                onDismiss = { deleteId = null },
            )
        }
        editorId?.let { id ->
            val item = items.firstOrNull { it.id == id }
            if (id != NEW_REMINDER && item == null) return@let
            drafts.SaveableStateProvider(id) {
                ReminderEditor(item, onDismiss = { editorId = null }) { title, content, time ->
                    val error = save {
                        if (item == null) repo.create(title, content, time)
                        else repo.update(id, title, content, time)
                    }
                    if (error == null) {
                        drafts.removeState(id)
                        editorId = null
                    }
                    error
                }
            }
        }
    }
}

@Composable
private fun ReminderEditor(
    item: MemberRemind?,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> String?,
) {
    val palette = LocalPalette.current
    var title by rememberSaveable { mutableStateOf(item?.title.orEmpty()) }
    var content by rememberSaveable { mutableStateOf(item?.content.orEmpty()) }
    var time by rememberSaveable { mutableStateOf(item?.remindTime ?: Reminds.DEFAULT_TIME) }
    var error by remember { mutableStateOf<String?>(null) }
    var hoursOpen by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        title = {
            Text(if (item == null) "新建提醒" else "编辑提醒", style = AppTypography.titleSmall, color = palette.textPrimary)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("标题  ${title.length}/${Reminds.TITLE_MAX}", title, { title = it; error = null }, "提醒自己做什么？")
                Field("内容  ${content.length}/${Reminds.CONTENT_MAX}", content, { content = it; error = null }, "选填")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("每天 $time", style = AppTypography.titleMedium, color = palette.textPrimary)
                    Box {
                        ChoiceChip("${time.take(2)} 时 ▾", true) { hoursOpen = true }
                        DropdownMenu(
                            expanded = hoursOpen, onDismissRequest = { hoursOpen = false },
                            containerColor = palette.cardBg,
                        ) {
                            repeat(24) { hour ->
                                val value = hour.toString().padStart(2, '0')
                                DropdownMenuItem(
                                    text = { Text("$value 时", color = palette.textPrimary) },
                                    onClick = { time = "$value:${time.takeLast(2)}"; error = null; hoursOpen = false },
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("00", "30").forEach { minute ->
                        ChoiceChip("$minute 分", time.endsWith(minute)) {
                            time = "${time.take(2)}:$minute"
                            error = null
                        }
                    }
                }
                if (item == null) {
                    Text("新提醒默认关闭，保存后可在列表开启。", color = palette.textSecondary, style = AppTypography.bodySmall)
                }
                error?.let { Text(it, color = palette.danger, style = AppTypography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(onClick = { error = onSave(title, content, time) }) { Text("保存", color = palette.brand) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = palette.textSecondary) } },
    )
}
