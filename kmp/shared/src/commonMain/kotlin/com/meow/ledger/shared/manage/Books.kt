package com.meow.ledger.shared.manage

import com.meow.ledger.shared.db.Bill_book
import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.db.Member_book
import com.meow.ledger.shared.bills.normalizeMonthStartDate
import com.meow.ledger.shared.network.SyncEngine
import kotlin.math.abs
import com.meow.ledger.shared.db.User_setting
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

private fun currentTimeMillis(): Long = System.currentTimeMillis()

/** 本地登录用户。样本没有独立成员表，成员名一律显示为「成员 #id」。 */
const val LOCAL_MEMBER_ID = 0L

const val DEFAULT_BOOK_ID = 1L

const val ROLE_MEMBER = 0L
const val ROLE_OWNER = 1L

/** 与 React 版 FALLBACK 图标一致：1 账簿 / 2 钱包 / 3 餐饮 / 4 旅行 / 5 家庭 / 6 心愿。 */
data class BookIcon(val id: Long, val name: String)

val BOOK_ICONS = listOf(
    BookIcon(1, "账簿"),
    BookIcon(2, "钱包"),
    BookIcon(3, "餐饮"),
    BookIcon(4, "旅行"),
    BookIcon(5, "家庭"),
    BookIcon(6, "心愿"),
)

/** 邀请码指向的账本。本地版不做真实远程协作，加入只在本机生成一本共享账本副本。 */
data class SharedBook(val id: Long, val name: String, val code: String)

class BookRepository(private val db: MeowDatabase, private val sync: SyncEngine? = null) {

    /** 只返回本机用户仍是成员的账本；退出后账本行保留，但不再出现在列表与选择器里。 */
    fun books(): List<Bill_book> =
        db.bookQueries.selectAll().executeAsList().filter { roleOfOrNull(it.id) != null }

    fun book(id: Long): Bill_book? = db.bookQueries.selectOne(id).executeAsOneOrNull()

    /** bookId<=0 或账本不存在 → 1（自然月）。 */
    fun monthStartDate(bookId: Long): Int {
        if (bookId <= 0) return 1
        val row = db.bookQueries.selectOne(bookId).executeAsOneOrNull() ?: return 1
        return normalizeMonthStartDate(row.month_start_date.toInt())
    }

    /** 默认账本的月起始日；默认账本也不存在时回退 1。 */
    fun defaultMonthStartDate(): Int = monthStartDate(defaultBookId())

    fun members(bookId: Long): List<Member_book> = db.memberQueries.selectMembers(bookId).executeAsList()

    /** 没有账本时补一本默认账本，保证新账单始终有本地归属。 */
    fun ensureDefault() {
        if (book(DEFAULT_BOOK_ID) != null && roleOfOrNull(DEFAULT_BOOK_ID) != null) return
        if (book(DEFAULT_BOOK_ID) != null && roleOfOrNull(DEFAULT_BOOK_ID) == null) {
            db.memberQueries.upsertMember(Member_book(LOCAL_MEMBER_ID, DEFAULT_BOOK_ID, ROLE_OWNER))
            return
        }
        createInternal(
            id = DEFAULT_BOOK_ID,
            name = "日常账本",
            iconId = 1,
            monthStartDate = 1,
            enqueue = false,
        )
    }

    /** 指定 id 时用该 id（默认账本、按邀请码加入的账本），否则取当前最大 id + 1。 */
    fun create(name: String, iconId: Long, monthStartDate: Int, id: Long = 0): Bill_book =
        createInternal(name = name, iconId = iconId, monthStartDate = monthStartDate, id = id, enqueue = true)

    /**
     * enqueue = false 只给 [ensureDefault] 用：开机补默认账本是本地引导动作，
     * 不是用户的「新建账本」，入队会让 ClearLocalDataTest 的 countPending()==0 变红。
     */
    private fun createInternal(
        name: String,
        iconId: Long,
        monthStartDate: Int,
        id: Long,
        enqueue: Boolean,
    ): Bill_book {
        val bookId = if (id > 0) id else (books().maxOfOrNull { it.id } ?: 0L) + 1
        val role = roleOfOrNull(bookId) ?: ROLE_OWNER
        val row = Bill_book(
            id = bookId,
            name = name.ifBlank { "新账本" },
            icon_id = iconId,
            icon = "book",
            tag = "",
            create_date = currentTimeMillis(),
            month_start_date = monthStartDate.coerceIn(1, 31).toLong(),
        )
        db.bookQueries.upsert(row)
        if (db.memberQueries.selectMember(LOCAL_MEMBER_ID, bookId).executeAsOneOrNull() == null) {
            db.memberQueries.upsertMember(Member_book(LOCAL_MEMBER_ID, bookId, role))
        }
        if (enqueue) {
            enqueueWrite("BillsBook/Create", buildJsonObject {
                put("name", JsonPrimitive(row.name))
                put("iconId", JsonPrimitive(row.icon_id.toString()))
                put("monthStartDate", JsonPrimitive(row.month_start_date.toString()))
            }, "book-${row.id}")
        }
        return row
    }

    fun update(id: Long, name: String, iconId: Long, monthStartDate: Int): Bill_book? {
        val old = book(id) ?: return null
        val row = old.copy(
            name = name.ifBlank { old.name },
            icon_id = iconId,
            month_start_date = monthStartDate.coerceIn(1, 31).toLong(),
        )
        db.bookQueries.upsert(row)
        enqueueWrite("BillsBook/Update", buildJsonObject {
            put("billsBookId", JsonPrimitive(row.id.toString()))
            put("name", JsonPrimitive(row.name))
            put("iconId", JsonPrimitive(row.icon_id.toString()))
            put("monthStartDate", JsonPrimitive(row.month_start_date.toString()))
        }, "book-${row.id}")
        return row
    }

    /** 默认账本不可删除，避免误删全部账单；删除账本不删除其账单。 */
    fun delete(id: Long): Boolean {
        if (id == DEFAULT_BOOK_ID || book(id) == null) return false
        if (members(id).any { it.member_id != LOCAL_MEMBER_ID }) return false
        db.transaction {
            db.memberQueries.deleteMember(LOCAL_MEMBER_ID, id)
            db.bookQueries.deleteOne(id)
        }
        enqueueWrite("BillsBook/Delete", buildJsonObject {
            put("billsBookId", JsonPrimitive(id.toString()))
        }, "book-$id")
        return true
    }

    /** 邀请码稳定可复现：`DY` + 账本 id 的 36 进制。本地版不需要随机段也能互认。 */
    fun inviteCode(bookId: Long): String = "DY" + bookId.toString(36).uppercase()

    /** 解析邀请码。解不出 id 时按码的哈希生成一个新账本 id，行为对齐 React 的 hashCode 兜底。 */
    fun infoByCode(code: String): SharedBook {
        val body = code.trim().removePrefix("DY").removePrefix("dy")
        val parsed = body.takeWhile { it.isDigit() || it in 'a'..'z' || it in 'A'..'Z' }.toLongOrNull(36)
        val id = if (parsed != null && parsed > 0) parsed else (abs(code.hashCode().toLong()) % 100000).coerceAtLeast(2)
        return SharedBook(id, book(id)?.name ?: "共享账本", code.trim())
    }

    /** 扫码/粘贴后的只读预览：空码和超长码直接拒绝，不创建任何本地行。 */
    fun previewJoin(code: String): SharedBook? {
        val trimmed = code.trim()
        if (trimmed.isEmpty() || trimmed.length > 32) return null
        return infoByCode(trimmed)
    }

    /** 加入共享账本：账本不存在就建一本副本，并把本地用户记为成员。 */
    fun join(code: String): Bill_book {
        val info = infoByCode(code)
        val existing = book(info.id)
        if (existing == null) {
            db.bookQueries.upsert(
                Bill_book(info.id, info.name, 1, "book", "", currentTimeMillis(), 1),
            )
        }
        db.memberQueries.upsertMember(Member_book(LOCAL_MEMBER_ID, info.id, ROLE_MEMBER))
        enqueueWrite("BillsBook/Join", buildJsonObject {
            put("billsBookId", JsonPrimitive(info.id.toString()))
        }, "book-${info.id}")
        return book(info.id)!!
    }

    /** 默认账本不能退出。 */
    fun exit(bookId: Long): Boolean {
        if (bookId == DEFAULT_BOOK_ID) return false
        if (roleOfOrNull(bookId) == null) return false
        db.memberQueries.deleteMember(LOCAL_MEMBER_ID, bookId)
        if (defaultBookIdRaw() == bookId) setDefault(DEFAULT_BOOK_ID)
        enqueueWrite("BillsBook/Exit", buildJsonObject {
            put("billsBookId", JsonPrimitive(bookId.toString()))
        }, "book-$bookId")
        return true
    }

    /** 创建者与本地用户本人不能被移除。 */
    fun removeMember(bookId: Long, memberId: Long): Boolean {
        if (roleOfOrNull(bookId) != ROLE_OWNER) return false
        val row = db.memberQueries.selectMember(memberId, bookId).executeAsOneOrNull() ?: return false
        if (row.role == ROLE_OWNER || memberId == LOCAL_MEMBER_ID) return false
        db.memberQueries.deleteMember(memberId, bookId)
        enqueueWrite("BillsBook/RemoveMember", buildJsonObject {
            put("memberId", JsonPrimitive(memberId.toString()))
            put("billsBookId", JsonPrimitive(bookId.toString()))
        }, "book-$bookId")
        return true
    }

    fun roleOfOrNull(bookId: Long): Long? =
        db.memberQueries.selectMember(LOCAL_MEMBER_ID, bookId).executeAsOneOrNull()?.role

    fun roleOf(bookId: Long): Long =
        roleOfOrNull(bookId) ?: if (bookId == DEFAULT_BOOK_ID) ROLE_OWNER else ROLE_MEMBER

    /** 默认账本：记账与统计页的初始账本。 */
    fun setDefault(bookId: Long) {
        db.configQueries.upsertSetting(User_setting("default_book_id", bookId.toString()))
    }

    private fun defaultBookIdRaw(): Long =
        db.configQueries.selectSetting("default_book_id").executeAsOneOrNull()?.toLongOrNull()
            ?: DEFAULT_BOOK_ID

    fun defaultBookId(): Long {
        val stored = defaultBookIdRaw()
        if (stored == DEFAULT_BOOK_ID) return stored
        return if (book(stored) != null && roleOfOrNull(stored) != null) stored else DEFAULT_BOOK_ID
    }

    /** 账本详情 + 当前成员角色（BillsBook/GetDetail 与 GetMembers 的本地口径）。 */
    fun detailWithRole(bookId: Long): Pair<Bill_book, Long>? {
        val book = book(bookId) ?: return null
        return book to roleOf(bookId)
    }

    private fun enqueueWrite(path: String, payload: JsonObject, clientId: String) {
        val engine = sync ?: return
        engine.enqueue(path = path, method = "POST", payload = payload, clientId = clientId)
    }
}
