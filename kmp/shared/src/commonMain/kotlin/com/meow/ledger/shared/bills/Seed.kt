package com.meow.ledger.shared.bills

import com.meow.ledger.shared.db.MeowDatabase
import com.meow.ledger.shared.manage.AssetRepository
import com.meow.ledger.shared.manage.BookRepository
import com.meow.ledger.shared.manage.Reminds

fun ensureLedgerDefaults(db: MeowDatabase) {
    BookRepository(db).ensureDefault()
    AssetRepository(db).ensureDefault()
    seedCategoriesIfEmpty(db)
    ensureDefaultReminder(db)
}

internal fun ensureDefaultReminder(db: MeowDatabase) {
    db.transaction {
        if (db.memberRemindQueries.countAll().executeAsOne() == 0L) {
            Reminds(db).create("记账提醒", "今天记账了吗？打开账本记一笔", Reminds.DEFAULT_TIME)
        }
    }
}

/**
 * 清空本机全部用户数据：账单、账本、分类、资产、预算、标签、规则、周期账、计划、
 * 小组件、账号、待确认队列、设置与同步队列等，逐表删除且不可恢复。
 * 只保留表结构；删完重建内置默认值（默认账本、现金账户、内置分类），
 * 让 App 仍处于可记账状态。整批在一个事务里完成。
 * 仅由设置页「清空本机数据」的二次确认回调调用，绝不自动执行。
 */
fun clearLocalData(db: MeowDatabase) {
    db.transaction {
        val q = db.clearQueries
        q.deleteAllBills()
        q.deleteAllRefunds()
        q.deleteAllBooks()
        q.deleteAllMembers()
        q.deleteAllCategories()
        q.deleteAllCateExtend()
        q.deleteAllBudgets()
        q.deleteAllCateBudgets()
        q.deleteAllAssets()
        q.deleteAllMemberAssets()
        q.deleteAllTags()
        q.deleteAllBillTags()
        q.deleteAllBillRemarks()
        q.deleteAllRules()
        q.deleteAllAutoEvents()
        q.deleteAllTicketImages()
        q.deleteAllSettings()
        q.deleteAllRemoteConfig()
        q.deleteAllFixedBills()
        q.deleteAllReminds()
        q.deleteMemberRemind()
        q.deleteAllImages()
        q.deleteAllWidgetBase()
        q.deleteAllWidgetDesktop()
        q.deleteAllWidgetHot()
        q.deleteAllWidgetUser()
        q.deleteAllSyncQueue()
        q.deleteAllInstallmentPlans()
        q.deleteAllInstallmentItems()
        q.deleteAllSavePlans()
        q.deleteAllSavePlanItems()
        q.deleteAllProfiles()
        q.deleteAllSmsCodes()
        q.deleteAllImports()
        q.deleteAllOrders()
        q.deleteAllContracts()
        q.deleteAllBehaviorEvents()
        q.deleteAllGroups()
        q.deleteAllQqSessions()
        ensureLedgerDefaults(db)
    }
}
