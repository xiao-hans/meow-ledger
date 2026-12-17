package com.meow.ledger.shared.manage

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.Bill
import com.meow.ledger.shared.db.Bill_book
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Member_book
import com.meow.ledger.shared.network.EndpointRequest
import com.meow.ledger.shared.network.Envelope
import com.meow.ledger.shared.network.JsonEnvelope
import com.meow.ledger.shared.network.MeowApi
import com.meow.ledger.shared.network.SyncEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private data class BookFixture(val repo: BookRepository, val db: MeowDatabase)

private fun bookFixture(): BookFixture {
    val driver: SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    MeowDatabase.Schema.create(driver)
    val db = MeowDatabase(driver)
    val engine = SyncEngine(db, api = object : MeowApi {
        override suspend fun call(request: EndpointRequest): JsonEnvelope = Envelope(data = JsonNull)
    })
    return BookFixture(BookRepository(db, engine), db)
}

private fun BookFixture.pending() =
    db.s2Queries.selectPendingSync(System.currentTimeMillis(), 100L).executeAsList()

private fun BookFixture.pending(path: String) = pending().filter { it.path == path }

private fun BookFixture.payload(path: String) =
    Json.parseToJsonElement(pending(path).single().payload).let { element ->
        check(element is kotlinx.serialization.json.JsonObject) { "payload must be an object: $element" }
        element
    }

private fun BookFixture.insertBill(bookId: Long, clientId: String) {
    db.billQueries.upsert(
        Bill(
            member_id = LOCAL_MEMBER_ID,
            client_id = clientId,
            money = 1200L,
            refund_money = 0L,
            type = 1L,
            exchange = 0L,
            book_id = bookId,
            member_cate_id = 1L,
            currency = "CNY",
            day = 20261217L,
            desc = "差旅",
            not_in_budget = 0L,
            images = "",
            update_date = 0L,
            create_date = 0L,
            status = 0L,
            to_assets_id = 0L,
            from_assets_id = 0L,
            interest = 0L,
            interest_reckon_type = 0L,
            tag_ids = "",
            source = 0L,
            import_id = 0L,
            repayment_day = 0L,
            local_create_time = 0L,
            local_update_time = 0L,
            installment_plan_id = "",
            installment_num = 0L,
            installment_money = 0L,
            installment_interest = 0L,
        ),
    )
}

class BooksSyncEnqueueTest {
    @Test
    fun createEnqueuesBillsBookCreate() {
        val fixture = bookFixture()
        val book = fixture.repo.create("旅行", 3, 15)
        assertEquals(1, fixture.pending().size)
        assertEquals("BillsBook/Create", fixture.pending().single().path)
        val payload = fixture.payload("BillsBook/Create")
        assertEquals("旅行", payload["name"]!!.jsonPrimitive.content)
        assertEquals("3", payload["iconId"]!!.jsonPrimitive.content)
        assertEquals("15", payload["monthStartDate"]!!.jsonPrimitive.content)
    }

    @Test
    fun createCoercesMonthStartDate() {
        val fixture = bookFixture()
        val book = fixture.repo.create("X", 1, 40)
        assertEquals(31L, book.month_start_date)
        assertEquals("31", fixture.payload("BillsBook/Create")["monthStartDate"]!!.jsonPrimitive.content)
    }

    @Test
    fun updateEnqueuesBillsBookUpdate() {
        val fixture = bookFixture()
        val book = fixture.repo.create("旅行", 3, 15)
        fixture.repo.update(book.id, "改名", 2, 5)
        val payload = fixture.payload("BillsBook/Update")
        assertEquals(book.id.toString(), payload["billsBookId"]!!.jsonPrimitive.content)
        assertEquals("改名", payload["name"]!!.jsonPrimitive.content)
        assertEquals("2", payload["iconId"]!!.jsonPrimitive.content)
        assertEquals("5", payload["monthStartDate"]!!.jsonPrimitive.content)
    }

    @Test
    fun updateUnknownBookDoesNotEnqueue() {
        val fixture = bookFixture()
        assertNull(fixture.repo.update(999L, "改名", 2, 5))
        assertTrue(fixture.pending().isEmpty())
    }

    @Test
    fun deleteEnqueuesBillsBookDelete() {
        val fixture = bookFixture()
        fixture.repo.ensureDefault()
        val book = fixture.repo.create("旅行", 3, 15)
        assertTrue(fixture.repo.delete(book.id))
        assertEquals(1, fixture.pending("BillsBook/Delete").size)
        assertEquals(book.id.toString(), fixture.payload("BillsBook/Delete")["billsBookId"]!!.jsonPrimitive.content)
    }

    @Test
    fun deleteDefaultBookDoesNotEnqueue() {
        val fixture = bookFixture()
        assertFalse(fixture.repo.delete(DEFAULT_BOOK_ID))
        assertTrue(fixture.pending().isEmpty())
    }

    @Test
    fun deleteWithForeignMemberDoesNotEnqueue() {
        val fixture = bookFixture()
        val book = fixture.repo.create("家庭", 5, 1)
        fixture.db.memberQueries.upsertMember(Member_book(7L, book.id, ROLE_MEMBER))
        val before = fixture.pending().size
        assertFalse(fixture.repo.delete(book.id))
        assertNotNull(fixture.repo.book(book.id))
        assertEquals(before, fixture.pending().size)
        assertTrue(fixture.pending("BillsBook/Delete").isEmpty())
    }

    @Test
    fun exitEnqueuesBillsBookExitAndKeepsBills() {
        val fixture = bookFixture()
        fixture.repo.ensureDefault()
        val book = fixture.repo.create("旅行", 4, 5)
        fixture.insertBill(book.id, "exit-book-bill")
        assertTrue(fixture.repo.exit(book.id))
        assertEquals(1, fixture.pending("BillsBook/Exit").size)
        assertEquals(book.id.toString(), fixture.payload("BillsBook/Exit")["billsBookId"]!!.jsonPrimitive.content)
        assertNotNull(fixture.repo.book(book.id))
        assertNotNull(fixture.db.billQueries.selectOne(LOCAL_MEMBER_ID, "exit-book-bill").executeAsOneOrNull())
    }

    @Test
    fun exitDefaultBookDoesNotEnqueue() {
        val fixture = bookFixture()
        fixture.repo.ensureDefault()
        assertFalse(fixture.repo.exit(DEFAULT_BOOK_ID))
        assertTrue(fixture.pending().isEmpty())
    }

    @Test
    fun joinEnqueuesJoinNotCreate() {
        val fixture = bookFixture()
        fixture.repo.join("DY2")
        assertEquals(1, fixture.pending().size)
        assertEquals("BillsBook/Join", fixture.pending().single().path)
        assertEquals("2", fixture.payload("BillsBook/Join")["billsBookId"]!!.jsonPrimitive.content)
        assertTrue(fixture.pending().none { it.path == "BillsBook/Create" })
    }

    @Test
    fun removeMemberEnqueuesBothIds() {
        val fixture = bookFixture()
        val book = fixture.repo.create("家庭", 5, 1)
        fixture.db.memberQueries.upsertMember(Member_book(7L, book.id, ROLE_MEMBER))
        assertTrue(fixture.repo.removeMember(book.id, 7L))
        val payload = fixture.payload("BillsBook/RemoveMember")
        assertEquals("7", payload["memberId"]!!.jsonPrimitive.content)
        assertEquals(book.id.toString(), payload["billsBookId"]!!.jsonPrimitive.content)
    }

    @Test
    fun removeMemberRejectedCasesDoNotEnqueue() {
        val fixture = bookFixture()
        val book = fixture.repo.create("家庭", 5, 1)
        fixture.db.memberQueries.upsertMember(Member_book(7L, book.id, ROLE_OWNER))
        val foreignBookId = 9L
        fixture.db.bookQueries.upsert(Bill_book(foreignBookId, "共享", 1, "book", "", 0L, 1))
        fixture.db.memberQueries.upsertMember(Member_book(LOCAL_MEMBER_ID, foreignBookId, ROLE_MEMBER))
        fixture.db.memberQueries.upsertMember(Member_book(7L, foreignBookId, ROLE_MEMBER))
        val before = fixture.pending().size
        assertFalse(fixture.repo.removeMember(book.id, LOCAL_MEMBER_ID))
        assertFalse(fixture.repo.removeMember(book.id, 7L))
        assertFalse(fixture.repo.removeMember(foreignBookId, 7L))
        assertEquals(before, fixture.pending().size)
        assertTrue(fixture.pending("BillsBook/RemoveMember").isEmpty())
    }

    @Test
    fun ensureDefaultWithSyncNeverEnqueues() {
        val fixture = bookFixture()
        fixture.repo.ensureDefault()
        fixture.repo.ensureDefault()
        assertEquals(0, fixture.db.s2Queries.countPending().executeAsOne().toInt())
        assertEquals(1, fixture.repo.books().size)
    }

    @Test
    fun nullSyncWritesLocalOnly() {
        val driver: SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val db = MeowDatabase(driver)
        val repo = BookRepository(db)
        repo.ensureDefault()
        val book = repo.create("家庭", 5, 1)
        assertNotNull(repo.update(book.id, "旅行", 3, 15))
        repo.join("DY9")
        assertTrue(repo.exit(book.id))
        assertTrue(repo.delete(book.id))
        assertEquals(0, db.s2Queries.countPending().executeAsOne().toInt())
    }
}
