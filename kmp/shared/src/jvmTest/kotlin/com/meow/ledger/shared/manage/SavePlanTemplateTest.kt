package com.meow.ledger.shared.manage

import com.meow.ledger.shared.auto.billDayOf
import kotlin.test.Test
import kotlin.test.assertEquals

class SavePlanTemplateTest {
    @Test
    fun fiveTemplatesHaveSampleTypeAndName() {
        assertEquals(listOf(0L, 1L, 2L, 3L, 4L), SAVE_PLAN_TEMPLATES.map { it.type })
        assertEquals(
            listOf("365天存钱", "12月存钱", "定额存钱", "任意存钱", "灵活存钱"),
            SAVE_PLAN_TEMPLATES.map { it.name },
        )
        assertEquals("12月存钱", saveTemplateName(PLAN_TYPE_MONTH12))
        assertEquals("存钱计划", saveTemplateName(-99L))
    }

    @Test
    fun defaultCycleMoneyFollowsTemplate() {
        assertEquals(100L, defaultCycleMoneyCents(PLAN_TYPE_DAY365))
        assertEquals(10_000L, defaultCycleMoneyCents(PLAN_TYPE_MONTH12))
        assertEquals(10_000L, defaultCycleMoneyCents(PLAN_TYPE_FIXED))
        assertEquals(0L, defaultCycleMoneyCents(PLAN_TYPE_ARBITRARY))
        assertEquals(0L, defaultCycleMoneyCents(PLAN_TYPE_FLEXIBLE))
    }

    @Test
    fun defaultPeriodsFollowTemplateAndCycle() {
        assertEquals(365L, defaultPeriods(PLAN_TYPE_DAY365, PLAN_CYCLE_NONE))
        assertEquals(12L, defaultPeriods(PLAN_TYPE_MONTH12, PLAN_CYCLE_NONE))
        assertEquals(365L, defaultPeriods(PLAN_TYPE_FIXED, PLAN_CYCLE_DAY))
        assertEquals(52L, defaultPeriods(PLAN_TYPE_FIXED, PLAN_CYCLE_WEEK))
        assertEquals(12L, defaultPeriods(PLAN_TYPE_FIXED, PLAN_CYCLE_MONTH))
        assertEquals(0L, defaultPeriods(PLAN_TYPE_ARBITRARY, PLAN_CYCLE_DAY))
        assertEquals(0L, defaultPeriods(PLAN_TYPE_FLEXIBLE, PLAN_CYCLE_MONTH))
    }

    @Test
    fun defaultPlanMoneyUsesArithmeticSeriesAndPeriods() {
        // 365 天：1+2+...+365 = 66795，每格 1 元 → 667.95 元 = 66795 分。
        assertEquals(SUM_1_TO_365 * 100L, defaultPlanMoneyCents(PLAN_TYPE_DAY365))
        assertEquals(66795L, SUM_1_TO_365)
        // 12 月：12 × 100 元 = 1200 元 = 120000 分。
        assertEquals(12L * 10_000L, defaultPlanMoneyCents(PLAN_TYPE_MONTH12))
        // 定额：默认月周期 12 期 × 100 元 = 120000 分。
        assertEquals(12L * 10_000L, defaultPlanMoneyCents(PLAN_TYPE_FIXED))
        // 任意/灵活：固定目标 10000 元。
        assertEquals(1_000_000L, defaultPlanMoneyCents(PLAN_TYPE_ARBITRARY))
        assertEquals(1_000_000L, defaultPlanMoneyCents(PLAN_TYPE_FLEXIBLE))
        // 公式本身按传入值计算。
        assertEquals(SUM_1_TO_365 * 200L, planMoneyCents(PLAN_TYPE_DAY365, 200L, 0L))
        assertEquals(12L * 300L, planMoneyCents(PLAN_TYPE_MONTH12, 300L, 0L))
        assertEquals(7L * 400L, planMoneyCents(PLAN_TYPE_FIXED, 400L, 7L))
        assertEquals(1_000_000L, planMoneyCents(PLAN_TYPE_FLEXIBLE, 0L, 0L))
    }

    @Test
    fun cellAmountGrowsArithmeticOnlyForDay365() {
        assertEquals(100L, cellAmountCents(PLAN_TYPE_DAY365, 100L, 1))
        assertEquals(200L, cellAmountCents(PLAN_TYPE_DAY365, 100L, 2))
        assertEquals(36_500L, cellAmountCents(PLAN_TYPE_DAY365, 100L, 365))
        assertEquals(10_000L, cellAmountCents(PLAN_TYPE_MONTH12, 10_000L, 12))
        assertEquals(10_000L, cellAmountCents(PLAN_TYPE_FIXED, 10_000L, 7))
    }

    @Test
    fun monthOffsetClampsToEndOfMonthWithoutAnchorDrift() {
        val jan31 = dayToMillis(20260131)
        assertEquals(20260228L, billDayOf(planCycleOffsetMillis(PLAN_CYCLE_MONTH, jan31, 1)))
        assertEquals(20260331L, billDayOf(planCycleOffsetMillis(PLAN_CYCLE_MONTH, jan31, 2)))
        // 闰年 2/29。
        assertEquals(20240229L, billDayOf(planCycleOffsetMillis(PLAN_CYCLE_MONTH, dayToMillis(20240131), 1)))
        // 小月 30 日夹取。
        assertEquals(20240430L, billDayOf(planCycleOffsetMillis(PLAN_CYCLE_MONTH, dayToMillis(20240331), 1)))
        // 跨年回退。
        assertEquals(20251231L, billDayOf(planCycleOffsetMillis(PLAN_CYCLE_MONTH, dayToMillis(20260131), -1)))
    }

    @Test
    fun dayAndWeekOffsetsAdvanceUtcDaysAndWeek() {
        val from = dayToMillis(20260101)
        assertEquals(20260102L, billDayOf(planCycleOffsetMillis(PLAN_CYCLE_DAY, from, 1)))
        assertEquals(20260108L, billDayOf(planCycleOffsetMillis(PLAN_CYCLE_WEEK, from, 1)))
        assertEquals(from, planCycleOffsetMillis(PLAN_CYCLE_NONE, from, 5))
        assertEquals(from, planCycleOffsetMillis(PLAN_CYCLE_DAY, from, 0))
    }

    @Test
    fun nextSaveNumPicksSmallestGap() {
        assertEquals(1L, nextSaveNum(emptySet()))
        assertEquals(2L, nextSaveNum(setOf(1L, 3L, 4L)))
        assertEquals(1L, nextSaveNum(setOf(2L, 3L)))
        assertEquals(4L, nextSaveNum(setOf(1L, 2L, 3L)))
    }

    @Test
    fun effectivePeriodsFallsBackForLegacyRows() {
        // 老库升级后的存量行 periods = 0，按模板与周期回退。
        assertEquals(365L, effectivePlanPeriods(PLAN_TYPE_DAY365, PLAN_CYCLE_DAY, 0L))
        assertEquals(12L, effectivePlanPeriods(PLAN_TYPE_MONTH12, PLAN_CYCLE_NONE, 0L))
        assertEquals(52L, effectivePlanPeriods(PLAN_TYPE_FIXED, PLAN_CYCLE_WEEK, 0L))
        // 模板本身不按周期算期数时，退回已打卡期数。
        assertEquals(7L, effectivePlanPeriods(PLAN_TYPE_FLEXIBLE, PLAN_CYCLE_NONE, 0L, savedItemCount = 7))
        assertEquals(0L, effectivePlanPeriods(PLAN_TYPE_ARBITRARY, PLAN_CYCLE_NONE, 0L))
        // 已写入的期数优先。
        assertEquals(10L, effectivePlanPeriods(PLAN_TYPE_FLEXIBLE, PLAN_CYCLE_NONE, 10L, savedItemCount = 3))
    }
}
