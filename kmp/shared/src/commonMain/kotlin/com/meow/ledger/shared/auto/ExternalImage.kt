package com.meow.ledger.shared.auto

/** `:shared` 不依赖 Android，这里用字面量常量代替 `Intent.ACTION_*`。 */
private const val ACTION_SEND = "android.intent.action.SEND"
private const val ACTION_VIEW = "android.intent.action.VIEW"

/**
 * 外部图片 intent 的判定与取址。只接受图片 MIME，且必须是
 * SEND 带 `EXTRA_STREAM` 或 VIEW 带 `data`；其余一律返回 null，
 * 避免把文本分享、网页链接误当成票据图。
 */
fun externalImageUriOf(
    action: String?,
    type: String?,
    streamUri: String?,
    dataUri: String?,
): String? {
    if (type?.startsWith("image/") != true) return null
    val uri = when (action) {
        ACTION_SEND -> streamUri
        ACTION_VIEW -> dataUri
        else -> null
    }
    return uri?.takeIf { it.isNotBlank() }
}
