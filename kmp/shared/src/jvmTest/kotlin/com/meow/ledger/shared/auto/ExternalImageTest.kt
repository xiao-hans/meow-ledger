package com.meow.ledger.shared.auto

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 外部分享/打开图片的 intent 判定：只认图片 MIME + 对应动作的取址位。 */
class ExternalImageTest {

    private companion object {
        const val SEND = "android.intent.action.SEND"
        const val VIEW = "android.intent.action.VIEW"
    }

    @Test
    fun sendWithImageStreamIsAccepted() {
        assertEquals(
            "content://a/1",
            externalImageUriOf(SEND, "image/jpeg", "content://a/1", null),
        )
    }

    @Test
    fun viewWithImageDataIsAccepted() {
        assertEquals(
            "content://a/2",
            externalImageUriOf(VIEW, "image/png", null, "content://a/2"),
        )
    }

    @Test
    fun nonImageMimeIsRejected() {
        assertNull(externalImageUriOf(SEND, "text/plain", "content://a/1", null))
        assertNull(externalImageUriOf(SEND, null, "content://a/1", null))
    }

    @Test
    fun sendWithoutStreamIsRejected() {
        assertNull(externalImageUriOf(SEND, "image/jpeg", null, "content://a/3"))
    }

    @Test
    fun viewWithoutDataIsRejected() {
        assertNull(externalImageUriOf(VIEW, "image/jpeg", "content://a/4", null))
    }

    @Test
    fun otherActionIsRejected() {
        assertNull(externalImageUriOf("android.intent.action.MAIN", "image/jpeg", "content://a/5", "content://a/5"))
        assertNull(externalImageUriOf(null, "image/jpeg", "content://a/5", "content://a/5"))
    }

    @Test
    fun blankUriIsRejected() {
        assertNull(externalImageUriOf(SEND, "image/jpeg", "   ", null))
        assertNull(externalImageUriOf(VIEW, "image/png", null, ""))
    }
}
