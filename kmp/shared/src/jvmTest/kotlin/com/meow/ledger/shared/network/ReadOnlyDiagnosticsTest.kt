package com.meow.ledger.shared.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class ReadOnlyDiagnosticsTest {
    private fun json(value: String) = Json.parseToJsonElement(value)

    @Test
    fun billsSummaryRequiresExactPageStructureAndReportsShapesOnly() {
        val summary = summarizeBillsPageList(
            json("""{"bills":[{"client_id":"secret","money":123}],"billsBooks":[],"isEnd":true}"""),
        )
        assertEquals(DiagnosticStatus.OK, summary.status)
        assertEquals(1, summary.counts["bills"])
        assertEquals(0, summary.counts["billsBooks"])
        assertEquals("boolean", summary.fieldTypes["isEnd"])
        assertEquals("string", summary.fieldTypes["bills.client_id"])
        assertFalse(summary.toString().contains("secret"))

        val emptyPage = summarizeBillsPageList(json("""{"bills":[],"isEnd":false}"""))
        assertEquals(DiagnosticStatus.OK, emptyPage.status)
        assertEquals(0, emptyPage.counts["bills"])
    }

    @Test
    fun billsMalformedRequiredOptionalAndItemShapesAreUnresolved() {
        val invalidPages = listOf(
            JsonNull,
            json("null"),
            json("[]"),
            json("{}"),
            json("""{"isEnd":true}"""),
            json("""{"bills":{},"isEnd":true}"""),
            json("""{"bills":[],"isEnd":"true"}"""),
            json("""{"bills":[]}"""),
            json("""{"bills":[null],"isEnd":false}"""),
        ) + listOf("billsBooks", "cates", "cateExtends", "fundAccounts", "billRefunds").map { key ->
            json("""{"bills":[],"isEnd":false,"$key":{}}""")
        }
        invalidPages.forEach { data ->
            assertNotEquals(DiagnosticStatus.OK, summarizeBillsPageList(data).status, data.toString())
        }
    }

    @Test
    fun booksRequireAnArrayOfObjects() {
        assertEquals(DiagnosticStatus.UNRESOLVED, summarizeBillsBookGetList(JsonNull).status)
        assertEquals(DiagnosticStatus.UNRESOLVED, summarizeBillsBookGetList(json("{} ")).status)
        assertEquals(DiagnosticStatus.UNRESOLVED, summarizeBillsBookGetList(json("[{}, null]")).status)
        assertNotEquals(DiagnosticStatus.OK, summarizeBillsBookGetList(json("[1,2]")).status)
        assertNotEquals(DiagnosticStatus.OK, summarizeBillsBookGetList(json("""[{"id":1},2]""")).status)
        assertEquals(DiagnosticStatus.OK, summarizeBillsBookGetList(json("[{\"id\":1}]")).status)
        assertEquals(DiagnosticStatus.OK, summarizeBillsBookGetList(json("[]")).status)
    }

    @Test
    fun memberSummaryRejectsNonObjectAndContainsNoFieldValues() {
        assertEquals(DiagnosticStatus.UNRESOLVED, summarizeMemberGetInfo(JsonNull).status)
        assertEquals(DiagnosticStatus.UNRESOLVED, summarizeMemberGetInfo(json("[]")).status)
        assertEquals(DiagnosticStatus.UNRESOLVED, summarizeMemberGetInfo(json("null")).status)
        val summary = summarizeMemberGetInfo(json("""{"id":42,"nickname":"private-name"}"""))
        assertEquals(DiagnosticStatus.OK, summary.status)
        assertEquals(2, summary.counts["fields"])
        assertEquals("integer", summary.fieldTypes["id"])
        assertFalse(summary.toString().contains("private-name"))
    }

    @Test
    fun envelopeBlocksForbiddenResponseRejectsNullDataAndUnwrapsSuccessfulData() {
        val blocked = summarizeEnvelopeResponse(
            DiagnosticEndpoint.MEMBER_GET_INFO,
            """{"code":403,"message":"private denial detail","data":{}}""",
        )
        assertEquals(DiagnosticStatus.BLOCKED, blocked.status)
        assertFalse(blocked.toString().contains("private denial detail"))

        assertEquals(
            DiagnosticStatus.UNRESOLVED,
            summarizeEnvelopeResponse(DiagnosticEndpoint.MEMBER_GET_INFO, "{\"code\":0,\"data\":null}").status,
        )
        assertEquals(
            DiagnosticStatus.UNRESOLVED,
            summarizeEnvelopeResponse(DiagnosticEndpoint.MEMBER_GET_INFO, "{\"code\":0}").status,
        )
        assertEquals(
            DiagnosticStatus.OK,
            summarizeEnvelopeResponse(
                DiagnosticEndpoint.BILLS_PAGE_LIST,
                "{\"code\":0,\"message\":\"ignored\",\"data\":{\"bills\":[],\"isEnd\":true}}",
            ).status,
        )
        assertEquals(
            DiagnosticStatus.OK,
            summarizeEnvelopeResponse(DiagnosticEndpoint.BILLS_BOOK_GET_LIST, "{\"code\":0,\"data\":[]}").status,
        )
        assertEquals(
            DiagnosticStatus.OK,
            summarizeEnvelopeResponse(DiagnosticEndpoint.MEMBER_GET_INFO, "{\"code\":0,\"data\":{\"id\":1}}").status,
        )
    }

    @Test
    fun invalidEnvelopeJsonNeverAppearsSuccessful() {
        assertEquals(
            DiagnosticStatus.UNRESOLVED,
            summarizeEnvelopeResponse(DiagnosticEndpoint.BILLS_PAGE_LIST, "not-json").status,
        )
        assertEquals(
            DiagnosticStatus.UNRESOLVED,
            summarizeEnvelopeResponse(DiagnosticEndpoint.BILLS_PAGE_LIST, "{\"code\":\"0\",\"data\":{}}").status,
        )
        assertEquals(
            DiagnosticStatus.BLOCKED,
            summarizeEnvelopeResponse(DiagnosticEndpoint.BILLS_PAGE_LIST, "{\"code\":500,\"data\":{}}").status,
        )
    }
}
