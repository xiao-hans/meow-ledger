package com.meow.ledger.shared.manage

import com.meow.ledger.shared.db.Member_remind
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class MemberRemind(
    val id: Long,
    val title: String,
    val content: String,
    val remindTime: String,
    val status: Int,
    val createTime: String,
    val updateTime: String,
)

class Reminds(private val db: MeowDatabase, private val syncQueue: SyncEngine? = null) {
    companion object {
        const val MAX_REMINDERS = 5
        const val TITLE_MAX = 20
        const val CONTENT_MAX = 40
        const val DEFAULT_TIME = "19:00"
        const val STATUS_OFF = 0
        const val STATUS_ON = 1
        const val STATUS_DELETED = -1
        private val timePattern = Regex("""^([01]\d|2[0-3]):(00|30)$""")
        private val timestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }

    private val queries = db.memberRemindQueries

    fun list(): List<MemberRemind> = queries.selectAll().executeAsList().map {
        MemberRemind(it.id, it.title, it.content, it.remind_time, it.status.toInt(), it.create_time, it.update_time)
    }

    fun create(title: String, content: String, remindTime: String = DEFAULT_TIME): Long = db.transactionWithResult {
        validate(title.trim(), content.trim(), remindTime.trim())
        require(queries.countAll().executeAsOne() < MAX_REMINDERS) { "最多 $MAX_REMINDERS 条提醒" }
        val now = nowText()
        queries.insert(null, title.trim(), content.trim(), remindTime.trim(), STATUS_OFF.toLong(), now, now)
        val id = queries.lastId().executeAsOne()
        enqueue(id, create = true)
        id
    }

    fun update(id: Long, title: String, content: String, remindTime: String) = db.transaction {
        val row = existing(id)
        val time = remindTime.trim()
        validate(title.trim(), content.trim(), time)
        if (row.status == STATUS_ON.toLong()) checkTimeAvailable(time, id)
        queries.update(row.reminder_id, title.trim(), content.trim(), time, row.status, nowText(), id)
        enqueue(id, changeContent = true)
    }

    fun setStatus(id: Long, on: Boolean) = db.transaction {
        val row = existing(id)
        if (on) checkTimeAvailable(row.remind_time, id)
        queries.setStatus(if (on) STATUS_ON.toLong() else STATUS_OFF.toLong(), nowText(), id)
        enqueue(id)
    }

    fun delete(id: Long) = db.transaction {
        existing(id)
        require(queries.countAll().executeAsOne() > 1) { "至少保留 1 条提醒" }
        queries.softDelete(nowText(), id)
        enqueue(id)
    }

    private fun existing(id: Long): Member_remind = requireNotNull(
        queries.selectById(id).executeAsOneOrNull()?.takeUnless { it.status == STATUS_DELETED.toLong() },
    ) { "提醒不存在或已删除" }

    private fun validate(title: String, content: String, time: String) {
        require(title.isNotEmpty()) { "请输入提醒标题" }
        require(title.length <= TITLE_MAX) { "标题最多 $TITLE_MAX 字" }
        require(content.length <= CONTENT_MAX) { "内容最多 $CONTENT_MAX 字" }
        require(timePattern.matches(time)) { "提醒时间请选择 00:00 至 23:30 之间的整点或半点" }
    }

    private fun checkTimeAvailable(time: String, id: Long) {
        require(queries.countActiveAtTime(time, id).executeAsOne() == 0L) { "$time 已有开启的提醒" }
    }

    private fun nowText(): String = LocalDateTime.now().format(timestamp)

    private fun enqueue(id: Long, create: Boolean = false, changeContent: Boolean = false) {
        val engine = syncQueue ?: return
        val row = queries.selectById(id).executeAsOne()
        val payload = buildJsonObject {
            if (!create) {
                put("reminderId", row.reminder_id ?: id)
                put("changeContent", changeContent)
            }
            put("title", row.title)
            put("contents", row.content)
            put("reminderTime", row.remind_time)
            put("status", row.status)
        }
        val path = if (create) "Member/CreateReminder" else "Member/UpdateReminder"
        engine.enqueue(path, "POST", payload, "reminder-$id")
    }
}

fun minutesUntilNextTrigger(nowMinuteOfDay: Int, hour: Int, minute: Int): Int {
    val target = hour * 60 + minute
    return if (nowMinuteOfDay < target) target - nowMinuteOfDay else 1440 - nowMinuteOfDay + target
}
