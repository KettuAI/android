package sh.kettu.android.system

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NotificationAccessTest {
    @Test
    fun `the settings open only when Android no longer asks`() {
        // Refused twice before, or turned off in the settings: answered at once, by nobody.
        assertTrue(refusedUnasked(explainedBefore = false, explainedAfter = false, tookMs = 120))
        // The question was shown and put away.
        assertFalse(refusedUnasked(explainedBefore = false, explainedAfter = false, tookMs = 2_400))
        // The first and the second refusal.
        assertFalse(refusedUnasked(explainedBefore = false, explainedAfter = true, tookMs = 900))
        assertFalse(refusedUnasked(explainedBefore = true, explainedAfter = false, tookMs = 900))
    }
}
