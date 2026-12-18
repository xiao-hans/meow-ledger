package com.meow.ledger.shared.bills

import com.meow.ledger.shared.db.Bill
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 上报 payload 的字段名与金额单位必须与样本 BillItem / BillDelInfo 一致。 */
class BillItemPayloadTest {

    private fun bill(
        money: Long = 1000,
        interest: Long = 0,
        tagIds: String = "",
        notInBudget: Long = 0,
        images: String = "",
    ) = Bill(
        member_id = 0, client_id = "c1", money = money, refund_money = 0, type = TYPE_EXPENSE,
        exchange = 0, book_id = 1, member_cate_id = 1, currency = "CNY", day = 20261101, desc = "备注",
        not_in_budget = notInBudget, images = images, update_date = 0, create_date = 0, status = 0,
        to_assets_id = 0, from_assets_id = 0, interest = interest, interest_reckon_type = 0, tag_ids = tagIds,
        source = 0, import_id = 0L, repayment_day = 0, local_create_time = 20261101000,
        local_update_time = 20261101000, installment_plan_id = "", installment_num = 0,
        installment_money = 0, installment_interest = 0,
    )

    private fun itemOf(bill: Bill) =
        billItemPayload(bill).getValue("items").jsonArray.single().jsonObject

    @Test
    fun `bill item has exactly the 20 sample fields`() {
        val item = itemOf(bill())
        assertEquals(
            setOf(
                "clientId", "money", "type", "exchange", "billsBookId", "memberCateId", "currency",
                "day", "desc", "notInBudget", "images", "fromFundAccountId", "toFundAccountId",
                "interest", "interestReckonType", "tagIds", "source", "repaymentDay",
                "localCreateTime", "localUpdateTime",
            ),
            item.keys,
        )
        assertFalse("memberId" in item)
        assertFalse("billType" in item)
        assertFalse("billBookId" in item)
    }

    @Test
    fun `money and interest are yuan strings`() {
        val item = itemOf(bill(money = 3556, interest = 120))
        assertEquals("35.56", item.getValue("money").jsonPrimitive.content)
        assertEquals("1.2", item.getValue("interest").jsonPrimitive.content)
        assertEquals("35", itemOf(bill(money = 3500)).getValue("money").jsonPrimitive.content)
    }

    @Test
    fun `tag ids use sample leading and trailing comma`() {
        assertEquals(",1,2,", itemOf(bill(tagIds = "1,2")).getValue("tagIds").jsonPrimitive.content)
        assertEquals("", itemOf(bill(tagIds = "")).getValue("tagIds").jsonPrimitive.content)
        assertEquals("", sampleTagIds("   "))
    }

    @Test
    fun `images are a json array of objects with local only`() {
        val empty = itemOf(bill()).getValue("images").jsonArray
        assertTrue(empty.isEmpty())

        val images = itemOf(bill(images = "/sdcard/a.jpg,/sdcard/b.jpg"))
            .getValue("images").jsonArray.map { it.jsonObject }
        assertEquals(2, images.size)
        assertEquals("/sdcard/a.jpg", images[0].getValue("local").jsonPrimitive.content)
        assertEquals("/sdcard/b.jpg", images[1].getValue("local").jsonPrimitive.content)
        assertTrue(images.all { it.keys == setOf("local") })
    }

    @Test
    fun `not in budget is a true false string`() {
        assertEquals("true", itemOf(bill(notInBudget = 1)).getValue("notInBudget").jsonPrimitive.content)
        assertEquals("false", itemOf(bill(notInBudget = 0)).getValue("notInBudget").jsonPrimitive.content)
    }

    @Test
    fun `delete item has only billsBookId and clientId`() {
        val item = billDeletePayload(7L, "c1").getValue("items").jsonArray.single().jsonObject
        assertEquals(setOf("billsBookId", "clientId"), item.keys)
        assertEquals("7", item.getValue("billsBookId").jsonPrimitive.content)
        assertEquals("c1", item.getValue("clientId").jsonPrimitive.content)
        assertFalse("memberId" in item)
        assertTrue(item.keys.size == 2)
    }
}
