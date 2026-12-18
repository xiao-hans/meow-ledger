package com.meow.ledger.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.meow.ledger.shared.db.Bill_remind
import com.meow.ledger.shared.manage.FixedBillRepository
import com.meow.ledger.shared.manage.Reminds
import com.meow.ledger.shared.manage.minutesUntilNextTrigger
import com.meow.ledger.ui.AppGraph
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** App 启动、开机广播和页面保存共用同一个重排入口。 */
object RemindScheduler {
    fun scheduleAll(context: Context) {
        syncMemberReminders(context)
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val reminders: List<Bill_remind> = try {
            FixedBillRepository(AppGraph.database)
                .reminders()
                .filter { it.enabled == 1L }
        } catch (t: Throwable) {
            return
        }
        val today = LocalDate.now()
        reminders.forEach { remind ->
            val day = remind.day.coerceIn(1, today.lengthOfMonth().toLong()).toInt()
            // 已过的日期排到下月同一天；未到的排本月。day 必须落进目标月份，否则固定成 today 会排错日子。
            val fireDate = if (day < today.dayOfMonth) today.plusMonths(1).withDayOfMonth(day) else today.withDayOfMonth(day)
            val fireAt = LocalDateTime.of(fireDate, LocalTime.of(remind.hour.coerceIn(0, 23).toInt(), 0))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val intent = Intent(context, BillAlarmReceiver::class.java)
                .putExtra(BillAlarmReceiver.EXTRA_TITLE, remind.title)
                .putExtra(BillAlarmReceiver.EXTRA_BODY, "今天是 $day 号，打开账本记一笔")
            val pending = PendingIntent.getBroadcast(
                context,
                remind.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                manager.canScheduleExactAlarms()
            if (exact) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
            }
        }
    }

    fun syncMemberReminders(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val prefs = context.getSharedPreferences("member_reminders", Context.MODE_PRIVATE)
        val previous = prefs.getStringSet("scheduled", emptySet()).orEmpty()
        val rows = AppGraph.database.memberRemindQueries.selectAllIncludingDeleted().executeAsList()
        val active = rows.filter { it.status == Reminds.STATUS_ON.toLong() }
        val activeIds = active.mapTo(mutableSetOf()) { it.id.toString() }
        // 恢复备份或清空数据后，旧闹钟的 id 可能已不在表中。
        val cancelled = previous.mapNotNullTo(mutableSetOf()) { it.toLongOrNull() }
        rows.forEach { if (it.status != Reminds.STATUS_ON.toLong()) cancelled.add(it.id) }
        active.forEach { cancelled.remove(it.id) }
        cancelled.forEach { id ->
            val pending = PendingIntent.getBroadcast(
                context, memberAlarmId(id), memberIntent(context, id),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            if (pending != null) {
                manager.cancel(pending)
                pending.cancel()
            }
        }

        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val nowMinute = now.hour * 60 + now.minute
        active.forEach { row ->
            val time = runCatching { LocalTime.parse(row.remind_time) }.getOrNull() ?: return@forEach
            val minutes = minutesUntilNextTrigger(nowMinute, time.hour, time.minute)
            val fireAt = now.plusMinutes(minutes.toLong()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val intent = memberIntent(context, row.id)
                .putExtra("title", row.title)
                .putExtra("content", row.content)
            val pending = PendingIntent.getBroadcast(
                context, memberAlarmId(row.id), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && manager.canScheduleExactAlarms()) {
                try {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
                    return@forEach
                } catch (_: SecurityException) {
                    // 权限可能在检查与设置之间撤销，继续使用非精确闹钟。
                }
            }
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
        }
        prefs.edit().putStringSet("scheduled", activeIds).apply()
    }

    internal fun memberAlarmId(id: Long) = 3000 + id.toInt()

    // 系统比较 PendingIntent 时忽略 extras，用独立 action 区分周期账的哈希请求码。
    private fun memberIntent(context: Context, id: Long) =
        Intent(context, BillAlarmReceiver::class.java)
            .setAction("com.meow.ledger.alarm.MEMBER_REMIND")
            .putExtra("kind", "member_remind")
            .putExtra("remind_id", id)
}
