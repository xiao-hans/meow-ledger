package com.meow.ledger.shared.network

import com.meow.ledger.shared.db.MeowDatabase
import kotlin.coroutines.cancellation.CancellationException

enum class ViewerIdentityRefreshResult {
    UPDATED,
    SKIPPED_REMOTE_DISABLED,
    SKIPPED_NO_TOKEN,
    TOKEN_CHANGED,
    INVALID_RESPONSE,
    FAILED,
}

/** Refreshes the locally cached viewer identity from Member/GetInfo when remote sync is enabled. */
suspend fun refreshViewerIdentity(
    db: MeowDatabase,
    api: MeowApi,
): ViewerIdentityRefreshResult {
    if (!remoteSyncEnabled(db)) return ViewerIdentityRefreshResult.SKIPPED_REMOTE_DISABLED

    val tokenBefore = serverToken(db)
    if (tokenBefore.isBlank()) return ViewerIdentityRefreshResult.SKIPPED_NO_TOKEN

    val envelope = try {
        MemberContracts(api).getInfo()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return ViewerIdentityRefreshResult.FAILED
    }

    if (envelope.code != 0) return ViewerIdentityRefreshResult.INVALID_RESPONSE
    val identity = resolveViewerIdentity(envelope.data)
        ?: return ViewerIdentityRefreshResult.INVALID_RESPONSE

    val tokenAfter = serverToken(db)
    if (tokenAfter.isBlank() || tokenAfter != tokenBefore) {
        return ViewerIdentityRefreshResult.TOKEN_CHANGED
    }

    return if (persistViewerIdentity(db, identity, expectedAuthToken = tokenBefore)) {
        ViewerIdentityRefreshResult.UPDATED
    } else {
        ViewerIdentityRefreshResult.TOKEN_CHANGED
    }
}
