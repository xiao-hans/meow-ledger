package com.meow.ledger.shared.network

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.auto.KEY_AUTH_TOKEN
import com.meow.ledger.shared.auto.KEY_SYNC_BASE_URL
import com.meow.ledger.shared.auto.SettingsStore
import com.meow.ledger.shared.db.MeowDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith

class ViewerIdentityRefreshTest {
    private fun database(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return MeowDatabase(driver)
    }

    private fun seedCachedIdentity(db: MeowDatabase) {
        SettingsStore(db).setText(KEY_VIEWER_MEMBER_ID, "7")
    }

    private class FakeApi(
        private val respond: suspend (EndpointRequest) -> JsonEnvelope,
    ) : MeowApi {
        val requests = mutableListOf<EndpointRequest>()

        override suspend fun call(request: EndpointRequest): JsonEnvelope {
            requests += request
            return respond(request)
        }
    }

    @Test
    fun disabledRemoteSyncMakesNoRequestAndPreservesCachedIdentity() {
        val db = database()
        val settings = SettingsStore(db)
        settings.setText(KEY_AUTH_TOKEN, "token-a")
        seedCachedIdentity(db)
        val api = FakeApi { error("API must not be called while remote sync is disabled") }

        val result = runBlocking { refreshViewerIdentity(db, api) }

        assertEquals(ViewerIdentityRefreshResult.SKIPPED_REMOTE_DISABLED, result)
        assertEquals(emptyList(), api.requests)
        assertEquals(7L, savedViewerMemberId(db))
        assertEquals("", settings.text(KEY_SYNC_BASE_URL))
    }

    @Test
    fun missingTokenMakesNoRequestAndPreservesCachedIdentity() {
        val db = database()
        SettingsStore(db).setText(KEY_SYNC_BASE_URL, "https://self.test/api")
        seedCachedIdentity(db)
        val api = FakeApi { error("API must not be called without an auth token") }

        val result = runBlocking { refreshViewerIdentity(db, api) }

        assertEquals(ViewerIdentityRefreshResult.SKIPPED_NO_TOKEN, result)
        assertEquals(emptyList(), api.requests)
        assertEquals(7L, savedViewerMemberId(db))
    }

    @Test
    fun blankTokenMakesNoRequestAndPreservesCachedIdentity() {
        val db = database()
        val settings = SettingsStore(db)
        settings.setText(KEY_SYNC_BASE_URL, "https://self.test/api")
        settings.setText(KEY_AUTH_TOKEN, "  ")
        seedCachedIdentity(db)
        val api = FakeApi { error("API must not be called with a blank auth token") }

        val result = runBlocking { refreshViewerIdentity(db, api) }

        assertEquals(ViewerIdentityRefreshResult.SKIPPED_NO_TOKEN, result)
        assertEquals(emptyList(), api.requests)
        assertEquals(7L, savedViewerMemberId(db))
    }

    @Test
    fun validMemberInfoIdIsPersistedOnlyFromGetInfo() {
        val db = database()
        val settings = SettingsStore(db)
        settings.setText(KEY_SYNC_BASE_URL, "https://self.test/api")
        settings.setText(KEY_AUTH_TOKEN, "token-a")
        seedCachedIdentity(db)
        val api = FakeApi { request ->
            assertEquals("Member/GetInfo", request.path)
            JsonEnvelope(data = Json.parseToJsonElement("""{"id":42,"isMaster":true}"""))
        }

        val result = runBlocking { refreshViewerIdentity(db, api) }

        assertEquals(ViewerIdentityRefreshResult.UPDATED, result)
        assertEquals(listOf(EndpointRequest("Member/GetInfo")), api.requests)
        assertEquals(42L, savedViewerMemberId(db))
        assertEquals("token-a", settings.text(KEY_AUTH_TOKEN))
    }

    @Test
    fun nonzeroEnvelopeCodeDoesNotReplaceCachedIdentity() {
        val db = database()
        SettingsStore(db).apply {
            setText(KEY_SYNC_BASE_URL, "https://self.test/api")
            setText(KEY_AUTH_TOKEN, "token-a")
        }
        seedCachedIdentity(db)
        val api = FakeApi {
            JsonEnvelope(code = 401, data = Json.parseToJsonElement("""{"id":42}"""))
        }

        val result = runBlocking { refreshViewerIdentity(db, api) }

        assertEquals(ViewerIdentityRefreshResult.INVALID_RESPONSE, result)
        assertEquals(1, api.requests.size)
        assertEquals(7L, savedViewerMemberId(db))
    }

    @Test
    fun invalidMemberInfoShapesDoNotReplaceCachedIdentity() {
        val invalidPayloads = listOf("{}", "{\"id\":0}", "{\"id\":-1}", "{\"id\":\"42\"}", "[]", "null")
        for (payload in invalidPayloads) {
            val db = database()
            SettingsStore(db).apply {
                setText(KEY_SYNC_BASE_URL, "https://self.test/api")
                setText(KEY_AUTH_TOKEN, "token-a")
            }
            seedCachedIdentity(db)
            val api = FakeApi { JsonEnvelope(data = Json.parseToJsonElement(payload)) }

            val result = runBlocking { refreshViewerIdentity(db, api) }

            assertEquals(ViewerIdentityRefreshResult.INVALID_RESPONSE, result, payload)
            assertEquals(7L, savedViewerMemberId(db), payload)
        }

        val db = database()
        SettingsStore(db).apply {
            setText(KEY_SYNC_BASE_URL, "https://self.test/api")
            setText(KEY_AUTH_TOKEN, "token-a")
        }
        seedCachedIdentity(db)
        val result = runBlocking { refreshViewerIdentity(db, FakeApi { JsonEnvelope() }) }
        assertEquals(ViewerIdentityRefreshResult.INVALID_RESPONSE, result)
        assertEquals(7L, savedViewerMemberId(db))
    }

    @Test
    fun apiFailureReturnsFailedAndPreservesCachedIdentity() {
        val db = database()
        SettingsStore(db).apply {
            setText(KEY_SYNC_BASE_URL, "https://self.test/api")
            setText(KEY_AUTH_TOKEN, "token-a")
        }
        seedCachedIdentity(db)
        val api = FakeApi { throw IllegalStateException("simulated transport failure") }

        val result = runBlocking { refreshViewerIdentity(db, api) }

        assertEquals(ViewerIdentityRefreshResult.FAILED, result)
        assertEquals(1, api.requests.size)
        assertEquals(7L, savedViewerMemberId(db))
    }

    @Test
    fun cancellationIsRethrownAndPreservesCachedIdentity() {
        val db = database()
        SettingsStore(db).apply {
            setText(KEY_SYNC_BASE_URL, "https://self.test/api")
            setText(KEY_AUTH_TOKEN, "token-a")
        }
        seedCachedIdentity(db)
        val api = FakeApi { throw CancellationException("cancelled") }

        assertFailsWith<CancellationException> {
            runBlocking { refreshViewerIdentity(db, api) }
        }

        assertEquals(1, api.requests.size)
        assertEquals(7L, savedViewerMemberId(db))
    }

    @Test
    fun tokenChangeDuringRequestDoesNotPersistResponseIdentity() {
        val db = database()
        val settings = SettingsStore(db)
        settings.setText(KEY_SYNC_BASE_URL, "https://self.test/api")
        settings.setText(KEY_AUTH_TOKEN, "token-a")
        seedCachedIdentity(db)
        val api = FakeApi {
            settings.setText(KEY_AUTH_TOKEN, "token-b")
            JsonEnvelope(data = Json.parseToJsonElement("""{"id":42}"""))
        }

        val result = runBlocking { refreshViewerIdentity(db, api) }

        assertEquals(ViewerIdentityRefreshResult.TOKEN_CHANGED, result)
        assertEquals("token-b", settings.text(KEY_AUTH_TOKEN))
        assertEquals(7L, savedViewerMemberId(db))
    }

    @Test
    fun persistenceRechecksExpectedTokenAtomicallyAndPreservesCachedIdentity() {
        val db = database()
        val settings = SettingsStore(db)
        settings.setText(KEY_AUTH_TOKEN, "token-b")
        seedCachedIdentity(db)
        val identity = ViewerIdentity.fromMemberInfo(Json.parseToJsonElement("""{"id":42}"""))!!

        assertFalse(persistViewerIdentity(db, identity, expectedAuthToken = "token-a"))
        assertEquals(7L, savedViewerMemberId(db))
    }
}
