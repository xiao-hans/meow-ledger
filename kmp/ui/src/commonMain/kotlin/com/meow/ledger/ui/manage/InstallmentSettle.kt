package com.meow.ledger.ui.manage

import androidx.compose.runtime.Composable
import com.meow.ledger.shared.manage.PlanRepository

// TODO(B/C 阶段)：实现分期逐期结算页面；A 阶段只保留路由骨架。
@Composable
internal fun InstallmentSettle(
    repo: PlanRepository,
    planId: String,
    onBack: () -> Unit,
    onLedgerChanged: () -> Unit,
) {
}
