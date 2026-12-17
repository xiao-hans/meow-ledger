package com.meow.ledger.shared.manage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.meow.ledger.shared.db.MeowDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImportBatchTest {
    private fun repo(): AccountRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MeowDatabase.Schema.create(driver)
        return AccountRepository(MeowDatabase(driver))
    }

    @Test
    fun nextImportBatchIdIsMonotonic() {
        val repo = repo()
        val first = repo.nextImportBatchId()
        val second = repo.nextImportBatchId()
        val third = repo.nextImportBatchId()
        assertTrue(first > 0L && first < second && second < third)
    }

    @Test
    fun recordImportUsesGivenBatchIdAsCreateTime() {
        val repo = repo()
        repo.recordImport("a.csv", 3, "x", batchId = 12345L)
        assertEquals(12345L, repo.imports().single().create_time)
    }

    @Test
    fun recordImportKeepsFullContent() {
        val repo = repo()
        val content = "x".repeat(100_000)
        assertEquals(100_000, repo.recordImport("a.csv", 1, content).content.length)
    }
}
