package com.meow.ledger.ui.manage

import androidx.compose.runtime.saveable.Saver
import com.meow.ledger.shared.manage.ImportDraft
import com.meow.ledger.shared.manage.ImportWizard

internal val ImportDraftSaver: Saver<ImportDraft, String> = Saver(
    save = { ImportWizard.encodeCompact(it) },
    restore = { ImportWizard.decodeCompact(it) },
)
