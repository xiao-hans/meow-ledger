package com.meow.ledger.shared.network

import com.meow.ledger.shared.auto.KEY_AUTH_TOKEN
import com.meow.ledger.shared.auto.SettingsStore
import com.meow.ledger.shared.db.MeowDatabase
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

const val KEY_VIEWER_MEMBER_ID = "viewer_member_id"

enum class ViewerIdentitySource {
    MEMBER_INFO,
}

class ViewerIdentity private constructor(
    val memberId: Long,
    val source: ViewerIdentitySource,
) {
    companion object {
        /** Creates an identity only from the verified Member/GetInfo response shape. */
        fun fromMemberInfo(memberInfo: JsonElement?): ViewerIdentity? {
            if (memberInfo == null || memberInfo === JsonNull) return null
            val obj = memberInfo as? JsonObject ?: return null
            val id = obj["id"] as? JsonPrimitive ?: return null
            if (id.isString) return null
            val memberId = id.content.toLongOrNull()?.takeIf { it > 0 } ?: return null
            return ViewerIdentity(memberId, ViewerIdentitySource.MEMBER_INFO)
        }
    }
}

/** Login response identity is intentionally ignored until its id contract is verified. */
fun resolveViewerIdentity(
    memberInfo: JsonElement?,
    loginResponse: JsonElement? = null,
): ViewerIdentity? {
    @Suppress("UNUSED_PARAMETER")
    val ignoredLoginResponse = loginResponse
    return ViewerIdentity.fromMemberInfo(memberInfo)
}

/** Invalid, unresolved, or unauthenticated identities never overwrite the saved viewer id. */
fun persistViewerIdentity(
    db: MeowDatabase,
    identity: ViewerIdentity?,
    expectedAuthToken: String? = null,
): Boolean {
    if (identity == null || identity.memberId <= 0 || identity.source != ViewerIdentitySource.MEMBER_INFO) {
        return false
    }
    return db.transactionWithResult {
        val settings = SettingsStore(db)
        val currentToken = settings.text(KEY_AUTH_TOKEN).trim()
        if (currentToken.isBlank() || (expectedAuthToken != null && currentToken != expectedAuthToken.trim())) {
            return@transactionWithResult false
        }
        settings.setText(KEY_VIEWER_MEMBER_ID, identity.memberId.toString())
        true
    }
}

fun savedViewerMemberId(db: MeowDatabase): Long? =
    SettingsStore(db).text(KEY_VIEWER_MEMBER_ID).toLongOrNull()?.takeIf { it > 0 }
