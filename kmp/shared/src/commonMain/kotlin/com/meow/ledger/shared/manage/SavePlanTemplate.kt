package com.meow.ledger.shared.manage

import com.meow.ledger.shared.auto.billDayOf
import com.meow.ledger.shared.bills.daysInMonth

/** 样本 SaveMoneyPlan 的五类模板，type 与 save_plan.type_id 一致。 */
const val PLAN_TYPE_DAY365 = 0L
const val PLAN_TYPE_MONTH12 = 1L
const val PLAN_TYPE_FIXED = 2L
const val PLAN_TYPE_ARBITRARY = 3L
const val PLAN_TYPE_FLEXIBLE = 4L

/** 样本 SaveMoneyPlan 的周期：0 天 / 1 周 / 2 月 / 3 无周期。 */
const val PLAN_CYCLE_DAY = 0L
const val PLAN_CYCLE_WEEK = 1L
const val PLAN_CYCLE_MONTH = 2L
const val PLAN_CYCLE_NONE = 3L

/** 1+2+...+365，365 天存钱模板的等差系数。 */
const val SUM_1_TO_365 = 66795L

/** 任意/灵活存钱的默认目标：10000 元（分）。 */
private const val DEFAULT_ARBITRARY_MONEY_CENTS = 1_000_000L

/** 定额存钱未指定周期时按月周期 12 期计算默认目标。 */
private const val DEFAULT_FIXED_PERIODS = 12L

data class SavePlanTemplate(
    val type: Long,
    val name: String,
    val desc: String,
    val icon: String,
)

val SAVE_PLAN_TEMPLATES: List<SavePlanTemplate> =
    listOf(
        SavePlanTemplate(PLAN_TYPE_DAY365, "365天存钱", "从第 1 天存 1 元起，每天递增，一年攒下一笔", "calendar"),
        SavePlanTemplate(PLAN_TYPE_MONTH12, "12月存钱", "每月固定存入，坚持 12 个月", "coin"),
        SavePlanTemplate(PLAN_TYPE_FIXED, "定额存钱", "按天/周/月存入固定金额，期数自由设定", "wallet"),
        SavePlanTemplate(PLAN_TYPE_ARBITRARY, "任意存钱", "目标金额与每笔金额都由你决定", "star"),
        SavePlanTemplate(PLAN_TYPE_FLEXIBLE, "灵活存钱", "不限周期，想存就存", "heart"),
    )

fun saveTemplateName(type: Long): String = SAVE_PLAN_TEMPLATES.firstOrNull { it.type == type }?.name ?: "存钱计划"

/** 每格默认金额：365 天 1 元、12 月与定额 100 元、任意/灵活不预设。 */
fun defaultCycleMoneyCents(type: Long): Long =
    when (type) {
        PLAN_TYPE_DAY365 -> 100L
        PLAN_TYPE_MONTH12, PLAN_TYPE_FIXED -> 10_000L
        else -> 0L
    }

/** 定额模板默认期数：天 365 / 周 52 / 月 12；其余模板不按周期算期数。 */
fun defaultPeriods(
    type: Long,
    cycle: Long,
): Long =
    when (type) {
        PLAN_TYPE_DAY365 -> {
            365L
        }

        PLAN_TYPE_MONTH12 -> {
            12L
        }

        PLAN_TYPE_FIXED -> {
            when (cycle) {
                PLAN_CYCLE_DAY -> 365L
                PLAN_CYCLE_WEEK -> 52L
                PLAN_CYCLE_MONTH -> 12L
                else -> DEFAULT_FIXED_PERIODS
            }
        }

        else -> {
            0L
        }
    }

/**
 * 存钱计划实际期数：新建时写入的 `save_plan.periods` 优先；
 * 老库升级后的行是 0，此时按模板与周期回退推断，仍算不出就退回已打卡期数。
 */
fun effectivePlanPeriods(
    type: Long,
    cycle: Long,
    storedPeriods: Long,
    savedItemCount: Int = 0,
): Long {
    if (storedPeriods > 0L) return storedPeriods
    val fallback = defaultPeriods(type, cycle)
    return if (fallback > 0L) fallback else savedItemCount.toLong()
}

/** 每格金额：365 天模板按 num 等差递增，其余模板每格固定。 */
fun cellAmountCents(
    type: Long,
    cycleMoneyCents: Long,
    num: Long,
): Long = if (type == PLAN_TYPE_DAY365) cycleMoneyCents * num else cycleMoneyCents

/** 目标金额：等差和 / 期数×每格 / 自定义固定目标。 */
fun planMoneyCents(
    type: Long,
    cycleMoneyCents: Long,
    periods: Long,
): Long =
    when (type) {
        PLAN_TYPE_DAY365 -> SUM_1_TO_365 * cycleMoneyCents
        PLAN_TYPE_MONTH12 -> 12L * cycleMoneyCents
        PLAN_TYPE_FIXED -> periods * cycleMoneyCents
        else -> DEFAULT_ARBITRARY_MONEY_CENTS
    }

/** 创建表单的默认值；只给 type，周期、每格金额、期数都按模板推断。 */
fun defaultPlanMoneyCents(type: Long): Long =
    when (type) {
        PLAN_TYPE_DAY365, PLAN_TYPE_MONTH12 -> {
            planMoneyCents(type, defaultCycleMoneyCents(type), defaultPeriods(type, PLAN_CYCLE_NONE))
        }

        PLAN_TYPE_FIXED -> {
            planMoneyCents(type, defaultCycleMoneyCents(type), defaultPeriods(type, PLAN_CYCLE_MONTH))
        }

        else -> {
            DEFAULT_ARBITRARY_MONEY_CENTS
        }
    }

/**
 * 从 [from] 起按周期推进 [steps] 格，全部按 UTC 日历口径。
 * 月推进锚定起始日的「日」，目标月不足该日时夹到月末；1/31 +1 月 → 2/28（闰年 2/29），
 * 再 +1 月回到 3/31，不随月末漂移。无周期（3）返回原时间。
 */
fun planCycleOffsetMillis(
    cycle: Long,
    from: Long,
    steps: Long,
): Long {
    if (steps == 0L) return from
    val dayMillis = 86_400_000L
    when (cycle) {
        PLAN_CYCLE_DAY -> {
            return from + steps * dayMillis
        }

        PLAN_CYCLE_WEEK -> {
            return from + steps * 7L * dayMillis
        }

        PLAN_CYCLE_MONTH -> {
            val anchor = billDayOf(from)
            val anchorDom = (anchor % 100).toInt()
            val totalMonths = (anchor / 10000) * 12L + (anchor / 100 % 100) - 1L + steps
            val year = Math.floorDiv(totalMonths, 12L)
            val mon = Math.floorMod(totalMonths, 12L) + 1L
            val dom = minOf(anchorDom, daysInMonth((year * 100L + mon).toInt()))
            return dayToMillis(year * 10_000L + mon * 100L + dom)
        }

        else -> {
            return from
        }
    }
}

/** 打卡格号：取从 1 开始的最小缺失正整数，空洞优先于末尾追加。 */
fun nextSaveNum(savedNums: Set<Long>): Long {
    var num = 1L
    while (num in savedNums) num++
    return num
}
