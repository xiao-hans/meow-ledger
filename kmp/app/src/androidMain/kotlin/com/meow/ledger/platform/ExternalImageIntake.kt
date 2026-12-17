package com.meow.ledger.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.meow.ledger.shared.auto.AutoRepository
import com.meow.ledger.shared.auto.SOURCE_OCR
import com.meow.ledger.shared.auto.externalImageUriOf
import com.meow.ledger.ui.AppGraph
import com.meow.ledger.ui.importTicketImage
import com.meow.ledger.ui.recognizeTicketImage
import com.meow.ledger.ui.ticketThumbOf

/**
 * 外部分享/打开的图片入口：相册、文件管理器、浏览器长按图片都能直接送到这里。
 * 与相册选图走同一条链（复制 → ML Kit → 待确认队列），不静默入账。
 */
object ExternalImageIntake {
    /** 只认图片 MIME 的 SEND/VIEW；其它分享内容返回 null，交回普通深链解析。 */
    fun extract(intent: Intent?): String? {
        if (intent == null) return null
        val stream = runCatching {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        }.getOrNull()
        return externalImageUriOf(
            action = intent.action,
            type = intent.type,
            streamUri = stream?.toString(),
            dataUri = intent.data?.toString(),
        )
    }

    /**
     * 复制图片并识别，结果进待确认队列。
     * 主线程只做 Intent 取值；IO 与 ML Kit 都在各自线程，回调里再落库。
     */
    fun handle(context: Context, uriString: String, onDone: (String) -> Unit) {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
        if (uri == null) {
            onDone("图片地址无法解析，已打开待确认队列。")
            return
        }
        val copied = runCatching { importTicketImage(context, uri) }.getOrNull()
        if (copied.isNullOrBlank()) {
            onDone("没有读取到图片，请换一张或改用「票据识别」。")
            return
        }
        recognizeTicketImage(context, copied) { text ->
            val raw = text?.trim().orEmpty()
            if (raw.isEmpty()) {
                onDone("图片里没识别到文字，可改用「票据识别」手动填写。")
                return@recognizeTicketImage
            }
            val result = runCatching {
                AutoRepository(AppGraph.database, AppGraph.sync).captureTicket(
                    rawText = raw,
                    source = SOURCE_OCR,
                    sourceApp = "外部分享",
                    imagePath = copied,
                    thumbPath = ticketThumbOf(copied),
                )
            }.getOrNull()
            val message = when {
                result == null -> "识别结果没解析成账单，已打开待确认队列。"
                result.created > 0 -> "已识别 1 条，进入待确认队列。"
                result.duplicate > 0 -> "这张图之前识别过，已打开待确认队列。"
                else -> "没从图里认出金额，可改用「票据识别」手动填写。"
            }
            onDone(message)
        }
    }
}
