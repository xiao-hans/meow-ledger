package com.meow.ledger.shared.bills

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 图片上报必须是 BillImg 对象数组，且 url 为 null 时省略键（样本 Gson 未开启 serializeNulls）。 */
class BillImagesPayloadTest {
    @Test
    fun `empty images produce empty array`() {
        assertTrue(billImagesPayload("").jsonArray.isEmpty())
        assertTrue(billImagesPayload("   ").jsonArray.isEmpty())
        assertTrue(billImagesPayload(",,,").jsonArray.isEmpty())
    }

    @Test
    fun `single image becomes one local only object`() {
        val images = billImagesPayload("/sdcard/x.jpg").jsonArray
        assertEquals(1, images.size)
        val first = images.single().jsonObject
        assertEquals(setOf("local"), first.keys)
        assertEquals("/sdcard/x.jpg", first.getValue("local").jsonPrimitive.content)
    }

    @Test
    fun `multiple comma separated paths become separate objects in order`() {
        val images =
            billImagesPayload("/sdcard/a.jpg, /sdcard/b.png,,/sdcard/c.webp")
                .jsonArray
                .map { it.jsonObject }
        assertEquals(3, images.size)
        assertEquals(
            listOf("/sdcard/a.jpg", "/sdcard/b.png", "/sdcard/c.webp"),
            images.map { it.getValue("local").jsonPrimitive.content },
        )
        assertTrue(images.all { it.keys == setOf("local") })
    }
}
