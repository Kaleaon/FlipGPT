package org.webgpt.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadErrorsTest {

    @Test
    fun connectionFailuresAreExplained() {
        // ERROR_UNKNOWN, ERROR_HOST_LOOKUP, ERROR_CONNECT,
        // ERROR_IO, ERROR_TIMEOUT.
        for (code in listOf(-1, -2, -6, -7, -8)) {
            assertTrue("$code", LoadErrors.shouldExplain(code, true))
        }
    }

    @Test
    fun retryableRefusalsAreExplained() {
        // ERROR_REDIRECT_LOOP, ERROR_TOO_MANY_REQUESTS.
        assertTrue(LoadErrors.shouldExplain(-9, true))
        assertTrue(LoadErrors.shouldExplain(-15, true))
    }

    @Test
    fun nonConnectionFailuresStayQuiet() {
        // Unsupported auth scheme, authentication, proxy
        // authentication, unsupported scheme, SSL handshake (the
        // certificate dialog explains that one), bad URL, file,
        // file not found, unsafe resource.
        for (code in listOf(-3, -4, -5, -10, -11, -12, -13, -14, -16)) {
            assertFalse("$code", LoadErrors.shouldExplain(code, true))
        }
    }

    @Test
    fun subresourcesNeverRaiseTheDialog() {
        for (code in listOf(-1, -2, -6, -7, -8, -9, -15)) {
            assertFalse("$code", LoadErrors.shouldExplain(code, false))
        }
    }

    @Test
    fun unknownCodesAreNotGuessedAt() {
        assertFalse(LoadErrors.shouldExplain(0, true))
        assertFalse(LoadErrors.shouldExplain(-17, true))
        assertFalse(LoadErrors.shouldExplain(99, true))
    }
}
