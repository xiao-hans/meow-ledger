package com.meow.ledger.shared.network

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `spec/endpoints.json` 全量契约：112 条注解端点逐条经由 [KtorMeowApi] 发出真实形状的
 * MockEngine 请求，核对 method/path/host/字段/请求体/信封；另加清单结构与错误信封验证。
 *
 * 这里验证的是 **DTO / 路径形状**：生产代码的包装方法只公开了其中一部分端点，其余端点
 * 由通用 [MeowApi.call] 承载；测试按 JSON 中的 Retrofit 声明组装 [EndpointRequest]，
 * 不伪造也不声称存在对应的生产包装方法。
 *
 * 需要读权威清单文件：从测试 cwd 逐级向上寻找 `spec/endpoints.json`（兼容仓库根与
 * `kmp/` 两种 Gradle 工作目录），找不到时直接报出起点路径，避免静默跳过。
 */
class AllEndpointsContractTest {

    private class SpecEntry(
        val method: String,
        val path: String,
        val fields: List<String>,
        val body: String?,
        val ret: String,
        val dynamic: Boolean = false,
    ) {
        val group: String get() = path.substringBefore('/')
    }

    /** 向上找仓库根的权威清单；失败时给出明确的起始目录。 */
    private fun specFile(): File {
        var dir: java.nio.file.Path? = Paths.get("").toAbsolutePath()
        while (dir != null) {
            val candidate = dir.resolve("spec").resolve("endpoints.json").toFile()
            if (candidate.isFile) return candidate
            dir = dir.parent
        }
        error("spec/endpoints.json not found upward from ${Paths.get("").toAbsolutePath()}")
    }

    private val sourceFile = specFile()
    private val json = Json.parseToJsonElement(sourceFile.readText()).jsonArray
    private val entries = json.map { element ->
        val obj = element.jsonObject
        val bodyElement = obj["body"]
        SpecEntry(
            method = obj.getValue("method").jsonPrimitive.content,
            path = obj.getValue("path").jsonPrimitive.content,
            fields = obj.getValue("fields").jsonArray.map { it.jsonPrimitive.content },
            body = if (bodyElement == null || bodyElement is JsonNull) null else bodyElement.jsonPrimitive.content,
            ret = obj.getValue("ret").jsonPrimitive.content,
            dynamic = obj["dynamic"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }
    private val annotated: List<SpecEntry> get() = entries.filterNot { it.dynamic }
    private val dynamic: List<SpecEntry> get() = entries.filter { it.dynamic }

    private class Harness(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        headerProvider: HeaderProvider = DefaultHeaderProvider(
            token = { "tk-all" },
            deviceId = { "device-all" },
            appVersion = { "1.8.1" },
            clock = { 1_700_000_000_000L },
        ),
    ) {
        val requests = mutableListOf<HttpRequestData>()
        val api = KtorMeowApi(
            client = io.ktor.client.HttpClient(MockEngine { request ->
                requests += request
                handler(request)
            }),
            headerProvider = headerProvider,
        )
    }

    private fun respondOk(text: String): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
        { respond(text, headers = headersOf(HttpHeaders.ContentType, "application/json")) }

    companion object {
        private const val SUCCESS = """{"code":0,"message":"","data":{"ok":true},"trace_id":"tr-all-ok"}"""

        /**
         * 按 Retrofit 声明构造占位值。字段值不进入任何业务解析，只用于验证「字段名 ->
         * JSON/query」的搬运；body 用占位对象验证 passthrough，不模拟具体 DTO 语义。
         */
        private fun requestFor(entry: SpecEntry): EndpointRequest = EndpointRequest(
            path = entry.path,
            method = entry.method,
            fields = entry.fields.associateWith { "v-$it" },
            body = entry.body?.let { buildJsonObject { put("dto", it) } },
            urlType = if (entry.path == "Config/GetV2") "configManage" else null,
        )
    }

    @Test
    fun `registry has 112 annotated and 2 dynamic entries with stable structure`() {
        assertEquals(114, entries.size, "from ${sourceFile.absolutePath}")
        assertEquals(112, annotated.size)
        assertEquals(2, dynamic.size)
        assertEquals(setOf("GET", "POST"), annotated.map { it.method }.toSet())
        assertEquals(9, annotated.count { it.method == "GET" })
        assertEquals(103, annotated.count { it.method == "POST" })
        assertTrue(annotated.all { it.path.count { c -> c == '/' } in 1..2 })
        assertTrue(annotated.all { it.fields.all(String::isNotBlank) })
        assertTrue(annotated.all { it.ret.isNotBlank() })
        // GET 在 Retrofit 声明里不带 @Field / @Body；body 的 POST 不与 @Field 混用。
        assertTrue(annotated.filter { it.method == "GET" }.all { it.fields.isEmpty() && it.body == null })
        assertTrue(annotated.none { it.fields.isNotEmpty() && it.body != null })
        assertEquals(DynamicEndpoints.ids, dynamic.map { it.path }.toSet())
        assertEquals(
            setOf("GET" to "ResponseBody", "POST" to "UploadOssData"),
            dynamic.map { it.method to it.ret }.toSet(),
        )
        assertEquals(setOf(null, "MultipartBody"), dynamic.map { it.body }.toSet())
    }

    @Test
    fun `registry keeps 111 unique paths and 20 group counts`() {
        assertEquals(111, annotated.map { it.path }.toSet().size)
        // 唯一重复路径是 Bills/ImportBills 的两个 @Body 重载，不能被压成一条。
        assertEquals(
            listOf("ImportBillsReq", "ImportOcrBillsReq"),
            annotated.filter { it.path == "Bills/ImportBills" }.map { it.body },
        )
        val expectedGroups = mapOf(
            "Account" to 10, "Member" to 10, "Bills" to 12, "BillsBook" to 10,
            "Budget" to 9, "Cate" to 6, "FundAccount" to 6,
            "ConsumptionInstallment" to 6, "SavePlan" to 14,
            "KeyWordMatchingRule" to 4, "MemberTag" to 4,
            "MemberImportBillFile" to 2, "BillRefund" to 3, "Order" to 5,
            "VipGroupBuy" to 3, "Upload" to 3, "Operation" to 2,
            "Behavior" to 1, "Config" to 1, "PersonCenter" to 1,
        )
        assertEquals(expectedGroups, annotated.groupingBy { it.group }.eachCount())
        assertEquals(20, expectedGroups.size)
        assertEquals(20, annotated.map { it.group }.toSet().size)
    }

    @Test
    fun `all 112 registry entries match EndpointCatalog declarations`() {
        // 与已有注册表测试相互独立：此处逐条核对字段、body、ret 与 method，防 JSON 或目录单边漂移。
        val catalog = EndpointCatalog.associateBy { "${it.method} ${it.path} ${it.body}" }
        assertEquals(annotated.size, catalog.size)
        annotated.forEach { entry ->
            val key = "${entry.method} ${entry.path} ${entry.body}"
            val spec = catalog.getValue(key)
            assertEquals(entry.method, spec.method, entry.path)
            assertEquals(entry.path, spec.path)
            assertEquals(entry.fields, spec.fields, "fields for ${entry.path}")
            assertEquals(entry.body, spec.body, "body for ${entry.path}")
            assertEquals(entry.ret, spec.ret, "ret for ${entry.path}")
        }
    }

    @Test
    fun `every annotated endpoint sends declared method path host fields and body`() {
        val harness = Harness(respondOk(SUCCESS))
        val requests = annotated.map(::requestFor)
        runBlocking { requests.forEach { harness.api.call(it) } }

        assertEquals(annotated.size, harness.requests.size)
        requests.zip(harness.requests).forEach { (request, sent) ->
            val label = request.path
            assertEquals(HttpMethod.parse(request.method), sent.method, "method for $label")
            val expectedBase = if (request.path == "Config/GetV2") HttpConfig.CONFIG_BASE else HttpConfig.MAIN_BASE
            assertEquals(expectedBase + request.path, sent.url.toString(), "url for $label")
            assertEquals("Bearer tk-all", sent.headers[ApiHeaderNames.AUTHORIZATION], "auth for $label")
            assertEquals("device-all", sent.headers[ApiHeaderNames.DEVICE_ID], "device for $label")
            assertEquals("1.8.1", sent.headers[ApiHeaderNames.APP_VERSION], "app version for $label")

            val bodyText = (sent.body as? io.ktor.http.content.TextContent)?.text
            val parsed = bodyText?.let { Json.parseToJsonElement(it) as? JsonObject }
            if (request.method == "GET") {
                // GET：字段全部进 query，且不带请求体 / Content-Type。
                assertNull(bodyText, "GET $label must not send a body")
                request.fields.forEach { (key, value) ->
                    assertEquals(value, sent.url.parameters[key], "query $key for $label")
                }
            } else {
                assertEquals(ContentType.Application.Json.toString(), sent.body.contentType?.toString(), label)
                assertNotNull(parsed, "POST $label must send a JSON object")
                if (request.body != null) {
                    assertEquals(request.body.toString(), parsed.toString(), "@Body passthrough for $label")
                } else {
                    assertEquals(request.fields.size, parsed.size, "@Field count for $label")
                    request.fields.forEach { (key, value) ->
                        assertEquals(JsonPrimitive(value), parsed[key], "@Field $key for $label")
                    }
                }
            }
        }
    }

    @Test
    fun `Config GetV2 carries the config urlType header contract`() {
        // spec/endpoints.json 只记录 Retrofit 字段；configManage 头来自 a.java:204 的 @Headers，
        // 由生产包装 PlatformContracts.configGetV2 显式传入，此处验证该显式为配置域。
        val harness = Harness(respondOk(SUCCESS))
        val entry = annotated.single { it.path == "Config/GetV2" }
        val request = requestFor(entry)
        assertEquals(10, request.fields.size)
        assertEquals(
            listOf("appVersion", "brand", "rom", "romVersion", "channel", "reChannel", "discountType",
                "androidVersion", "registrationTime", "memberId"),
            entry.fields,
        )
        runBlocking { harness.api.call(request) }
        val sent = harness.requests.single()
        assertTrue(sent.url.toString().startsWith(HttpConfig.CONFIG_BASE + "Config/GetV2"), sent.url.toString())
        assertTrue(HttpConfig.isConfigRequest(sent.url.encodedPath.takeLast("Config/GetV2".length), request.urlType))
    }

    @Test
    fun `success envelopes decode data and trace id for every group`() {
        annotated.groupBy { it.group }.values.forEach { groupEntries ->
            val harness = Harness(respondOk(SUCCESS))
            val envelopes = runBlocking { groupEntries.map { harness.api.call(requestFor(it)) } }
            assertEquals(groupEntries.size, envelopes.size)
            envelopes.forEach { envelope ->
                assertEquals(0, envelope.code)
                assertEquals("tr-all-ok", envelope.traceId)
                assertEquals("true", envelope.data?.jsonObject?.get("ok")?.jsonPrimitive?.content)
            }
        }
        val harness = Harness(respondOk(SUCCESS))
        val envelope = runBlocking { harness.api.call(requestFor(annotated.first())) }
        assertEquals(0, envelope.code)
        assertEquals("tr-all-ok", envelope.traceId)
        assertEquals("true", envelope.data?.jsonObject?.get("ok")?.jsonPrimitive?.content)
    }

    @Test
    fun `business error keeps message and trace id on every endpoint kind`() {
        val errors = listOf(
            Triple("Bills/Create", "", """{"code":42,"message":"denied","data":null,"trace_id":"tr-err-field"}"""),
            Triple("Config/GetV2", "configManage", """{"code":7,"message":"bad config","data":null,"trace_id":"tr-err-config"}"""),
            Triple("Budget/GetBudgetList", "GET", """{"code":9,"message":"forbidden","data":null,"trace_id":"tr-err-get"}"""),
        )
        errors.forEach { (path, marker, body) ->
            val harness = Harness(respondOk(body))
            val request = if (marker == "GET") {
                EndpointRequest(path, method = "GET")
            } else {
                requestFor(annotated.first { it.path == path }).copy(
                    urlType = if (marker == "configManage") marker else null,
                )
            }
            val error = assertFailsWith<ApiException> { runBlocking { harness.api.call(request) } }
            assertEquals(path, error.path)
            assertEquals(if (path == "Bills/Create") 42 else if (path == "Config/GetV2") 7 else 9, error.code)
            assertTrue(error.message.contains("denied") || error.message.contains("config") || error.message.contains("forbidden"))
            assertTrue(error.traceId.startsWith("tr-err"))
        }
    }

    @Test
    fun `non 2xx and malformed envelopes fail without being swallowed`() {
        val httpFailure = Harness(
            handler = { respond("ignored", status = HttpStatusCode.InternalServerError) },
        )
        val statusError = assertFailsWith<HttpStatusCodeException> {
            runBlocking { httpFailure.api.call(requestFor(annotated.first())) }
        }
        assertEquals("KeyWordMatchingRule/Create", statusError.path)
        assertEquals(500, statusError.statusCode)

        listOf(
            "not json",
            """{"code":0,"message":"","data":{""", // 截断的 JSON
        ).forEach { text ->
            val harness = Harness(respondOk(text))
            assertFailsWith<IllegalArgumentException>("for body: $text") {
                runBlocking { harness.api.call(requestFor(annotated.first())) }
            }
        }

        // 缺省字段走 Envelope 的默认值（code=0 / trace_id=""），这里显式记录该行为，
        // 避免误以为解码器会强制要求 trace_id 字段存在。
        val defaults = Harness(respondOk("""{"message":"","data":{}}"""))
        val decoded = runBlocking { defaults.api.call(requestFor(annotated.first())) }
        assertEquals(0, decoded.code)
        assertEquals("", decoded.traceId)
    }
}
