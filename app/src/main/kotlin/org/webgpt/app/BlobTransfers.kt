package org.webgpt.app

import android.os.SystemClock
import android.util.Log

/**
 * Reassembles large downloads that the page sends to the bridge in base64 pieces.
 *
 * The accumulator is bounded because the bridge is callable from web content:
 * without limits, a page could grow memory without end. The caps are the number
 * of concurrent transfers, the size of one chunk, the total size of a transfer,
 * the size of every transfer held at once, and an idle timeout that drops
 * abandoned transfers.
 *
 * The held-at-once cap matters as much as the per-transfer one: four transfers
 * each just under the per-transfer cap would otherwise hold four times that
 * much base64 text in memory at once, on a Go-edition phone whose heap has to
 * share room with the WebView. The aggregate cap is the same as one full
 * transfer, so a single large export still fits whole and smaller concurrent
 * exports share the same budget; the transfer that would push the total past
 * the cap is the one dropped, never an earlier one already in flight.
 *
 * Chunks must arrive in order, starting at 0. The real sender is a synchronous
 * loop in the injected JavaScript, so anything else is a replay or a splice and
 * ends the transfer.
 *
 * The caps are constructor parameters (with the production values as defaults)
 * so the rules can be checked on the JVM with small numbers instead of
 * allocating hundreds of megabytes of test strings.
 */
internal class BlobTransfers(
    private val maxTransfers: Int = MAX_TRANSFERS,
    private val maxChunkChars: Int = MAX_CHUNK_CHARS,
    private val maxB64Chars: Int = MAX_B64_CHARS,
    private val maxHeldChars: Int = MAX_HELD_CHARS,
    private val idleMs: Long = TRANSFER_IDLE_MS,
    private val logDrop: (String) -> Unit = { reason ->
        if (BuildConfig.EXPERIMENTAL) Log.d(TAG, "blob transfer dropped: $reason")
    },
) {

    private class Transfer(var lastAtMs: Long) {
        val buffer = StringBuilder()
        var received = 0
    }

    private val lock = Any()
    private val transfers = HashMap<String, Transfer>()

    /**
     * Adds one chunk.
     *
     * @return the complete base64 payload once the last chunk has arrived, otherwise null.
     *   Invalid or rejected chunks also return null and are dropped without throwing.
     */
    fun append(
        name: String?,
        index: Int,
        total: Int,
        data: String?,
        nowMs: Long = SystemClock.elapsedRealtime(),
    ): String? {
        if (name.isNullOrEmpty() || name.length > MAX_NAME_CHARS) return null
        if (total < 1 || index < 0 || index >= total) return null
        if (data == null || data.length > maxChunkChars) return null

        synchronized(lock) {
            transfers.values.removeAll { nowMs - it.lastAtMs > idleMs }

            var transfer = transfers[name]
            if (transfer == null) {
                if (index != 0) return null
                if (transfers.size >= maxTransfers) return reject("too many concurrent transfers")
                transfer = Transfer(nowMs)
                transfers[name] = transfer
            } else if (index != transfer.received) {
                transfers.remove(name)
                return reject("out-of-order chunk")
            }

            if (transfer.buffer.length + data.length > maxB64Chars) {
                transfers.remove(name)
                return reject("size cap reached")
            }
            // Every transfer held at once shares one budget, so concurrent
            // transfers cannot multiply the memory a single one may take.
            // At most maxTransfers buffers exist, so summing them is cheap.
            var heldChars = 0
            for (held in transfers.values) heldChars += held.buffer.length
            if (heldChars + data.length > maxHeldChars) {
                transfers.remove(name)
                return reject("held-size cap reached")
            }

            transfer.buffer.append(data)
            transfer.received = index + 1
            transfer.lastAtMs = nowMs
            if (index != total - 1) return null

            transfers.remove(name)
            return transfer.buffer.toString()
        }
    }

    private fun reject(reason: String): String? {
        logDrop(reason)
        return null
    }

    private companion object {
        const val TAG = SiteConfig.LOG_TAG
        const val MAX_NAME_CHARS = 256

        /** Real use is one or two exports at a time. */
        const val MAX_TRANSFERS = 4

        /** The injected JavaScript sends 256 KB pieces. */
        const val MAX_CHUNK_CHARS = 262_144

        /** About 120 MB once decoded. */
        const val MAX_B64_CHARS = 160 * 1000 * 1000

        /**
         * The same budget shared by every transfer held at once: one full
         * transfer fits, four near-full ones do not.
         */
        const val MAX_HELD_CHARS = MAX_B64_CHARS
        const val TRANSFER_IDLE_MS = 60_000L
    }
}
