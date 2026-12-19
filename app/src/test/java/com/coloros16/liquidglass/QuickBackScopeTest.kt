package com.coloros16.liquidglass

import com.coloros16.liquidglass.engine.QuickBackScope
import java.util.concurrent.FutureTask
import org.junit.Assert.*
import org.junit.Test

class QuickBackScopeTest {
    private val scope = QuickBackScope()

    @Test fun bothLaunchRoutesChooseAppEvenAtZeroProgress() {
        var delivered = 0
        for (route in listOf("runner", "recents")) {
            scope.dispatch(route) {
                assertEquals(route, scope.current())
                if (0f > QuickBackScope.APP_THRESHOLD) delivered++
            }
            assertNull(scope.current())
        }
        assertEquals(2, delivered)
    }

    @Test fun exceptionAndNestedCallbackRestoreOriginalDecision() {
        scope.dispatch("runner") {
            val result = runCatching {
                scope.dispatch("recents") {
                    assertEquals("recents", scope.current())
                    error("cancel")
                }
            }
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals("runner", scope.current())
        }
        assertNull(scope.current())
    }

    @Test fun otherThreadsCannotObserveBackOverride() {
        scope.dispatch("runner") {
            val task = FutureTask<String?> { scope.current() }
            Thread(task).start()
            assertNull(task.get())
        }
    }
}
