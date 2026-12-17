package com.meow.ledger.shared.imports

import com.meow.ledger.shared.bills.TYPE_EXPENSE
import com.meow.ledger.shared.bills.TYPE_INCOME
import com.meow.ledger.shared.manage.ImportPlatform
import com.meow.ledger.shared.manage.needsLegacyDecode
import com.meow.ledger.shared.manage.parseCsvFor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlatformCsvTest {
    @Test
    fun alipayCsvMapsByHeaderAlias() {
        val text = "交易时间,交易分类,金额(元),收/支,商品说明,交易对方\n" +
            "2026-11-10 12:30:00,餐饮,45.90,支出,午餐,超市\n" +
            "2026-11-01 09:00:00,工资,20000.00,收入,十一月工资,公司\n"
        val result = parseCsvFor(ImportPlatform.ALIPAY, text)
        assertTrue(result.error.isEmpty())
        assertEquals(2, result.rows.size)
        assertEquals(TYPE_EXPENSE, result.rows[0].type)
        assertEquals(TYPE_INCOME, result.rows[1].type)
    }

    @Test
    fun alipayCsvWithoutTimeColumnReportsError() {
        val text = "交易分类,金额(元),收/支\n餐饮,45.90,支出\n"
        val result = parseCsvFor(ImportPlatform.ALIPAY, text)
        assertTrue(result.error.isNotEmpty())
        assertTrue(result.rows.isEmpty())
    }

    @Test
    fun wechatCsvMapsByHeaderAlias() {
        val text = "交易时间,交易类型,交易对方,商品,收/支,金额(元),备注\n" +
            "2026-11-10 12:30:00,商户消费,超市,水果,支出,12.00,晚餐\n"
        val result = parseCsvFor(ImportPlatform.WECHAT, text)
        assertTrue(result.error.isEmpty())
        assertEquals(1, result.rows.size)
        assertEquals("12.00", result.rows.single().money)
    }

    @Test
    fun unsupportedPlatformReturnsEmptyWithReason() {
        val result = parseCsvFor(ImportPlatform.SUISHOUJI, "任意文本")
        assertTrue(result.error.isNotEmpty())
        assertTrue(result.rows.isEmpty())
    }

    @Test
    fun needsLegacyDecodeDetectsReplacementChar() {
        assertTrue(needsLegacyDecode("餐饮\uFFFD"))
        assertFalse(needsLegacyDecode("餐饮"))
    }

    @Test
    fun genericPlatformAutoDetectsSampleFormat() {
        val text = "类型,分类,时间,金额,账户,账本,标签,记账人,备注\n" +
            "支出,餐饮,2026/11/10 12:30,45.90,现金,日常账本,,本机,午餐\n"
        val result = parseCsvFor(ImportPlatform.GENERIC, text)
        assertEquals("餐饮", result.rows.single().category)
    }
}
