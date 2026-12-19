package com.meow.ledger.shared.network

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

enum class DiagnosticStatus {
    OK,
    BLOCKED,
    UNRESOLVED,
}

enum class DiagnosticEndpoint(val path: String) {
    BILLS_PAGE_LIST("Bills/PageList"),
    BILLS_BOOK_GET_LIST("BillsBook/GetList"),
    MEMBER_GET_INFO("Member/GetInfo"),
}

/** A read-only summary containing field names, JSON types, and collection sizes only. */
data class DiagnosticSummary(
    val path: String,
    val status: DiagnosticStatus,
    val reason: String = "",
    val fieldTypes: Map<String, String> = emptyMap(),
    val counts: Map<String, Int> = emptyMap(),
)

private fun JsonElement.typeName(): String? = when (this) {
    is JsonObject -> "object"
    is JsonArray -> "array"
    is JsonPrimitive -> when {
        isString -> "string"
        booleanOrNull != null -> "boolean"
        intOrNull != null -> "integer"
        else -> "number"
    }
    JsonNull -> null
}

private fun JsonObject.safeFieldTypes(): Map<String, String> =
    entries.sortedBy { it.key }.mapNotNull { (key, value) ->
        value.typeName()?.let { typeName -> key to typeName }
    }.toMap()

private fun unresolved(path: String, reason: String) =
    DiagnosticSummary(path, DiagnosticStatus.UNRESOLVED, reason)

private fun blocked(path: String, reason: String) =
    DiagnosticSummary(path, DiagnosticStatus.BLOCKED, reason)

private fun JsonElement?.asDataObject(): JsonObject? =
    if (this == null || this === JsonNull) null else this as? JsonObject

/** Summarizes only the shape of a Bills/PageList data object. */
fun summarizeBillsPageList(data: JsonElement?): DiagnosticSummary {
    val path = DiagnosticEndpoint.BILLS_PAGE_LIST.path
    val obj = data.asDataObject() ?: return unresolved(path, "data is not an object")
    val bills = obj["bills"] as? JsonArray
        ?: return unresolved(path, "bills is not an array")
    val isEnd = obj["isEnd"] as? JsonPrimitive
    if (isEnd == null || isEnd.isString || isEnd.booleanOrNull == null) {
        return unresolved(path, "isEnd is not a boolean")
    }

    val optionalCollections = listOf("billsBooks", "cates", "cateExtends", "fundAccounts", "billRefunds")
    val optionalArrays = mutableMapOf<String, JsonArray>()
    optionalCollections.forEach { key ->
        val value = obj[key] ?: return@forEach
        if (value !is JsonArray) return unresolved(path, "$key is not an array")
        optionalArrays[key] = value
    }
    if (bills.any { it !is JsonObject }) return unresolved(path, "bills contains a non-object item")

    val counts = linkedMapOf("bills" to bills.size)
    optionalArrays.forEach { (key, array) -> counts[key] = array.size }
    val fieldTypes = linkedMapOf<String, String>("isEnd" to "boolean")
    (bills.firstOrNull() as? JsonObject)?.safeFieldTypes()?.forEach { (key, type) ->
        fieldTypes["bills.$key"] = type
    }
    return DiagnosticSummary(path, DiagnosticStatus.OK, fieldTypes = fieldTypes, counts = counts)
}

/** Summarizes only the shape of a BillsBook/GetList data array. */
fun summarizeBillsBookGetList(data: JsonElement?): DiagnosticSummary {
    val path = DiagnosticEndpoint.BILLS_BOOK_GET_LIST.path
    val array = data as? JsonArray ?: return unresolved(path, "data is not an array")
    if (array.any { it !is JsonObject }) return unresolved(path, "books contains a non-object item")
    val fieldTypes = linkedMapOf<String, String>()
    (array.firstOrNull() as? JsonObject)?.safeFieldTypes()?.forEach { (key, type) -> fieldTypes[key] = type }
    return DiagnosticSummary(path, DiagnosticStatus.OK, counts = mapOf("books" to array.size), fieldTypes = fieldTypes)
}

/** Summarizes only the shape of a Member/GetInfo data object. */
fun summarizeMemberGetInfo(data: JsonElement?): DiagnosticSummary {
    val path = DiagnosticEndpoint.MEMBER_GET_INFO.path
    val obj = data.asDataObject() ?: return unresolved(path, "data is not an object")
    return DiagnosticSummary(
        path,
        DiagnosticStatus.OK,
        fieldTypes = obj.safeFieldTypes(),
        counts = mapOf("fields" to obj.size),
    )
}

/** Parses a captured envelope without making a request or retaining its message or values. */
fun summarizeEnvelopeResponse(endpoint: DiagnosticEndpoint, rawEnvelopeJson: String): DiagnosticSummary {
    val envelope = try {
        Json.parseToJsonElement(rawEnvelopeJson) as? JsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } ?: return unresolved(endpoint.path, "invalid envelope JSON")

    val code = (envelope["code"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        ?: return unresolved(endpoint.path, "envelope code is missing or invalid")
    if (code == 403) return blocked(endpoint.path, "envelope is blocked")
    if (code != 0) return blocked(endpoint.path, "envelope code is not successful")
    val data = envelope["data"]
    if (data == null || data === JsonNull) return unresolved(endpoint.path, "envelope data is null")

    return when (endpoint) {
        DiagnosticEndpoint.BILLS_PAGE_LIST -> summarizeBillsPageList(data)
        DiagnosticEndpoint.BILLS_BOOK_GET_LIST -> summarizeBillsBookGetList(data)
        DiagnosticEndpoint.MEMBER_GET_INFO -> summarizeMemberGetInfo(data)
    }
}
