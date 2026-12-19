package com.meow.ledger.shared.network

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.auto.KEY_AUTH_TOKEN
import com.meow.ledger.shared.auto.SettingsStore
import com.meow.ledger.shared.db.MeowDatabase
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ViewerIdentityTest {
    private fun database(): MeowDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return MeowDatabase(driver)
    }

    private fun forgedIdentity(memberId: Long, source: ViewerIdentitySource): ViewerIdentity {
        val constructor = ViewerIdentity::class.java.getDeclaredConstructor(
            Long::class.javaPrimitiveType,
            ViewerIdentitySource::class.java,
        )
        constructor.isAccessible = true
        return constructor.newInstance(memberId, source)
    }

    @Test
    fun viewerIdentityComesOnlyFromPositiveMemberInfoId() {
        val identity = ViewerIdentity.fromMemberInfo(Json.parseToJsonElement("""{"id":42,"isMaster":true}"""))
        assertEquals(42L, identity?.memberId)
        assertEquals(ViewerIdentitySource.MEMBER_INFO, identity?.source)
        assertNull(ViewerIdentity.fromMemberInfo(Json.parseToJsonElement("""{"isMaster":true,"is_master":true}""")))
        assertNull(ViewerIdentity.fromMemberInfo(Json.parseToJsonElement("""{"id":0}""")))
        assertNull(ViewerIdentity.fromMemberInfo(Json.parseToJsonElement("""{"id":-1}""")))
        assertNull(ViewerIdentity.fromMemberInfo(Json.parseToJsonElement("""{"id":"42"}""")))
        assertNull(ViewerIdentity.fromMemberInfo(Json.parseToJsonElement("[]")))
        assertNull(resolveViewerIdentity(null, Json.parseToJsonElement("""{"id":42}""")))
        assertEquals(listOf(ViewerIdentitySource.MEMBER_INFO), ViewerIdentitySource.entries)
    }

    @Test
    fun invalidSourceZeroIdAndMissingTokenPreserveCachedIdentity() {
        val db = database()
        val settings = SettingsStore(db)
        settings.setText(KEY_AUTH_TOKEN, "token")
        val verified = ViewerIdentity.fromMemberInfo(Json.parseToJsonElement("""{"id":42}"""))!!
        assertTrue(persistViewerIdentity(db, verified))
        assertEquals(42L, savedViewerMemberId(db))

        assertFalse(persistViewerIdentity(db, null))
        assertFalse(persistViewerIdentity(db, forgedIdentity(0, ViewerIdentitySource.MEMBER_INFO)))
        assertFalse(persistViewerIdentity(db, forgedIdentity(-1, ViewerIdentitySource.MEMBER_INFO)))
        assertEquals(42L, savedViewerMemberId(db))

        settings.setText(KEY_AUTH_TOKEN, " ")
        assertFalse(persistViewerIdentity(db, ViewerIdentity.fromMemberInfo(Json.parseToJsonElement("""{"id":99}"""))))
        assertEquals(42L, savedViewerMemberId(db))
    }
}
