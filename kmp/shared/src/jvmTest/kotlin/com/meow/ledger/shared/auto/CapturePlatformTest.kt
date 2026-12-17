package com.meow.ledger.shared.auto

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Android 15 起必须显式要「整屏」投影，否则系统可能只给单应用选择器。 */
class CapturePlatformTest {

    @Test
    fun configRequiredFromApi35() {
        assertFalse(needsDefaultDisplayConfig(26))
        assertFalse(needsDefaultDisplayConfig(34))
        assertTrue(needsDefaultDisplayConfig(35))
        assertTrue(needsDefaultDisplayConfig(36))
    }
}
