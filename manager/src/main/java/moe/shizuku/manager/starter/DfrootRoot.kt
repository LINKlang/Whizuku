package moe.shizuku.manager.starter

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Bridge to the DirtyFrag temporary root daemon (dfroot32).
 *
 * The daemon is a uid 0 process started by init after the one-click exploit.
 * It polls /data/local/tmp and has no `su` binary, so libsu's Shell.getShell()
 * can never become root on this device. This helper talks to the daemon
 * directly over its request/response files instead.
 */
object DfrootRoot {
    private const val TAG = "DfrootRoot"
    private const val TMP = "/data/local/tmp"
    private const val RC_PREFIX = "DFROOT_RC="

    private val mutex = Mutex()

    private val devFlag = File("/dev/df")
    private val cmdFile = File(TMP, "dfroot_cmd.sh")
    private val reqFile = File(TMP, "dfroot_req")
    private val doneFile = File(TMP, "dfroot_done")
    private val outFile = File(TMP, "dfroot_out.txt")

    sealed class ExecResult {
        data class Exited(val code: Int) : ExecResult()
        object SetupFailed : ExecResult()
        object Timeout : ExecResult()
        object MissingExitCode : ExecResult()
    }

    /** True when the one-click exploit has run in this boot and the daemon is reachable. */
    fun isAvailable(): Boolean = devFlag.exists() && cmdFile.exists()

    /**
     * Execute [command] as uid 0 through the DirtyFrag daemon.
     */
    suspend fun exec(
        command: String,
        timeoutMs: Long = 30_000L,
        onOutput: ((String) -> Unit)? = null
    ): ExecResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (doneFile.exists() && !doneFile.delete()) {
                    Log.w(TAG, "cannot delete stale done file")
                    return@withContext ExecResult.SetupFailed
                }
                if (reqFile.exists() && !reqFile.delete()) {
                    Log.w(TAG, "cannot delete stale request file")
                    return@withContext ExecResult.SetupFailed
                }
                if (outFile.exists() && !outFile.delete()) {
                    // Fall back to truncating in place if unlinking is restricted.
                    outFile.writeText("")
                }

                // Save exit code and force a leading newline before the marker so output
                // without a trailing newline never merges with the marker line.
                cmdFile.writeText(
                    buildString {
                        append(command)
                        append('\n')
                        append("__dfroot_rc=\$?\n")
                        append("echo \"\"\n")
                        append("echo \"")
                        append(RC_PREFIX)
                        append("\$__dfroot_rc\"\n")
                    }
                )
                if (!reqFile.createNewFile()) {
                    Log.w(TAG, "cannot create request file")
                    return@withContext ExecResult.SetupFailed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "cannot talk to root daemon", t)
                return@withContext ExecResult.SetupFailed
            }

            var lastLen = 0
            val pending = StringBuilder()
            var rc: Int? = null
            var finished = false
            val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)

            fun handleLine(rawLine: String) {
                val line = rawLine.trimEnd('\r')
                if (line.startsWith(RC_PREFIX)) {
                    rc = line.substringAfter('=').trim().toIntOrNull()
                } else if (line.isNotEmpty()) {
                    onOutput?.invoke(line)
                }
            }

            fun consume(text: String) {
                if (text.length < lastLen) {
                    // Daemon truncated/rewrote outFile after an earlier snapshot was read.
                    lastLen = 0
                    pending.setLength(0)
                    rc = null
                }
                if (text.length > lastLen) {
                    val delta = text.substring(lastLen)
                    lastLen = text.length
                    pending.append(delta)
                    while (true) {
                        val idx = pending.indexOf("\n")
                        if (idx < 0) break
                        val line = pending.substring(0, idx)
                        pending.delete(0, idx + 1)
                        handleLine(line)
                    }
                }
            }

            try {
                while (System.nanoTime() < deadlineNanos) {
                    val text = try {
                        if (outFile.exists()) outFile.readText() else ""
                    } catch (_: Throwable) {
                        ""
                    }
                    consume(text)
                    if (doneFile.exists()) {
                        finished = true
                        break
                    }
                    delay(100)
                }
            } catch (e: CancellationException) {
                throw e
            }

            if (!finished) {
                Log.w(TAG, "root daemon timeout")
                return@withContext ExecResult.Timeout
            }

            // Pick up anything written between the last poll and the done flag.
            try {
                if (outFile.exists()) {
                    consume(outFile.readText())
                }
            } catch (_: Throwable) {
                // ignored
            }
            if (pending.isNotEmpty()) {
                handleLine(pending.toString())
                pending.setLength(0)
            }
            doneFile.delete()

            val exitCode = rc
            if (exitCode != null) {
                ExecResult.Exited(exitCode)
            } else {
                ExecResult.MissingExitCode
            }
        }
    }
}
