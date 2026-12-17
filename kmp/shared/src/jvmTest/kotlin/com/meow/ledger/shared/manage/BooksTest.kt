package com.meow.ledger.shared.manage

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BooksTest {
    private fun repoWithDatabase(): Pair<BookRepository, MeowDatabase> {
        val driver: SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        val database = MeowDatabase(driver)
        return BookRepository(database) to database
    }

    private fun repo(): BookRepository = repoWithDatabase().first

    @Test
    fun ensureDefaultCreatesTheDailyBookOnce() {
        val repo = repo()
        repo.ensureDefault()
        repo.ensureDefault()
        val books = repo.books()
        assertEquals(1, books.size)
        assertEquals("日常账本", books.single().name)
        assertEquals(DEFAULT_BOOK_ID, books.single().id)
    }

    @Test
    fun createUpdateAndDeleteKeepTheDefaultBook() {
        val repo = repo()
        repo.ensureDefault()
        val created = repo.create("旅行", 4, 5)
        assertEquals(2L, created.id)
        assertEquals(5L, created.month_start_date)

        val updated = repo.update(created.id, "日本行", 4, 99)
        assertNotNull(updated)
        assertEquals("日本行", updated.name)
        assertEquals(31L, updated.month_start_date)

        assertFalse(repo.delete(DEFAULT_BOOK_ID))
        assertTrue(repo.delete(created.id))
        assertNull(repo.book(created.id))
        assertEquals(1, repo.books().size)
    }

    @Test
    fun inviteCodeRoundTripsAndJoinCopiesTheBook() {
        val repo = repo()
        repo.ensureDefault()
        val code = repo.inviteCode(DEFAULT_BOOK_ID)
        assertEquals(DEFAULT_BOOK_ID, repo.infoByCode(code).id)

        val joined = repo.join("DYtravel")
        assertEquals("共享账本", joined.name)
        assertEquals(ROLE_MEMBER, repo.members(joined.id).single { it.member_id == LOCAL_MEMBER_ID }.role)
        assertEquals(joined.id, repo.join("DYtravel").id)
        assertEquals(2, repo.books().size)
    }

    @Test
    fun ownerAndSelfCannotBeRemovedAndDefaultCannotExit() {
        val repo = repo()
        repo.ensureDefault()
        assertFalse(repo.exit(DEFAULT_BOOK_ID))
        assertFalse(repo.removeMember(DEFAULT_BOOK_ID, LOCAL_MEMBER_ID))

        val book = repo.create("家庭", 5, 1)
        repo.members(book.id)
        val db = repo
        assertFalse(db.removeMember(book.id, LOCAL_MEMBER_ID))
        assertTrue(repo.exit(book.id))
        assertTrue(repo.members(book.id).none { it.member_id == LOCAL_MEMBER_ID })
    }

    @Test
    fun exitedBookDisappearsFromListButRowsRemain() {
        val (repo, database) = repoWithDatabase()
        repo.ensureDefault()
        val book = repo.create("旅行", 4, 5)
        database.billQueries.upsert(
            com.meow.ledger.shared.db.Bill(
                member_id = LOCAL_MEMBER_ID,
                client_id = "exit-book-bill",
                money = 1200L,
                refund_money = 0L,
                type = 1L,
                exchange = 0L,
                book_id = book.id,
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
        assertTrue(repo.exit(book.id))
        assertTrue(repo.books().none { it.id == book.id })
        assertNotNull(repo.book(book.id))
        assertNotNull(database.billQueries.selectOne(LOCAL_MEMBER_ID, "exit-book-bill").executeAsOneOrNull())
    }

    @Test
    fun exitDefaultBookIsRejected() {
        val repo = repo()
        repo.ensureDefault()
        assertFalse(repo.exit(DEFAULT_BOOK_ID))
    }

    @Test
    fun defaultRoleNeverFallsBackToOwnerForForeignBook() {
        val (_, database) = repoWithDatabase()
        val foreign = com.meow.ledger.shared.db.Bill_book(9L, "共享", 1L, "book", "", 0L, 1L)
        database.bookQueries.upsert(foreign)
        database.memberQueries.upsertMember(
            com.meow.ledger.shared.db.Member_book(LOCAL_MEMBER_ID, foreign.id, ROLE_MEMBER),
        )
        val foreignRepo = BookRepository(database)
        assertEquals(ROLE_MEMBER, foreignRepo.roleOf(foreign.id))
        assertEquals(ROLE_MEMBER, foreignRepo.roleOfOrNull(foreign.id))
    }

    @Test
    fun deleteRejectsBookWithOtherMembers() {
        val (repo, database) = repoWithDatabase()
        repo.ensureDefault()
        val book = repo.create("家庭", 5, 1)
        repo.members(book.id)
        database.memberQueries.upsertMember(
            com.meow.ledger.shared.db.Member_book(7L, book.id, ROLE_MEMBER),
        )
        assertFalse(repo.delete(book.id))
        assertNotNull(repo.book(book.id))
    }

    @Test
    fun deleteRemovesMemberRow() {
        val (repo, database) = repoWithDatabase()
        repo.ensureDefault()
        val book = repo.create("旅行", 4, 5)
        assertTrue(repo.delete(book.id))
        assertNull(database.memberQueries.selectMember(LOCAL_MEMBER_ID, book.id).executeAsOneOrNull())
    }

    @Test
    fun removeMemberRequiresOwner() {
        val (_, database) = repoWithDatabase()
        database.bookQueries.upsert(com.meow.ledger.shared.db.Bill_book(9L, "共享", 1L, "book", "", 0L, 1L))
        database.memberQueries.upsertMember(
            com.meow.ledger.shared.db.Member_book(LOCAL_MEMBER_ID, 9L, ROLE_MEMBER),
        )
        database.memberQueries.upsertMember(
            com.meow.ledger.shared.db.Member_book(7L, 9L, ROLE_MEMBER),
        )
        assertFalse(BookRepository(database).removeMember(9L, 7L))
    }

    @Test
    fun previewJoinRejectsBlankAndLongCode() {
        val repo = repo()
        repo.ensureDefault()
        assertNull(repo.previewJoin(""))
        assertNull(repo.previewJoin("x".repeat(33)))
        assertNotNull(repo.previewJoin(repo.inviteCode(DEFAULT_BOOK_ID)))
    }
}
