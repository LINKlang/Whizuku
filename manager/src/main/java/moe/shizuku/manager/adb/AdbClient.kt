package moe.shizuku.manager.adb

import android.util.Log
import moe.shizuku.manager.adb.AdbProtocol.ADB_AUTH_RSAPUBLICKEY
import moe.shizuku.manager.adb.AdbProtocol.ADB_AUTH_SIGNATURE
import moe.shizuku.manager.adb.AdbProtocol.ADB_AUTH_TOKEN
import moe.shizuku.manager.adb.AdbProtocol.A_AUTH
import moe.shizuku.manager.adb.AdbProtocol.A_CLSE
import moe.shizuku.manager.adb.AdbProtocol.A_CNXN
import moe.shizuku.manager.adb.AdbProtocol.A_MAXDATA
import moe.shizuku.manager.adb.AdbProtocol.A_OKAY
import moe.shizuku.manager.adb.AdbProtocol.A_OPEN
import moe.shizuku.manager.adb.AdbProtocol.A_STLS
import moe.shizuku.manager.adb.AdbProtocol.A_STLS_VERSION
import moe.shizuku.manager.adb.AdbProtocol.A_VERSION
import moe.shizuku.manager.adb.AdbProtocol.A_WRTE
import rikka.core.util.BuildUtils
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket

private const val TAG = "AdbClient"
private const val MAX_PAYLOAD = 1024 * 1024

class AdbClient(
    private val host: String,
    private val port: Int,
    private val key: AdbKey,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val authTimeoutMs: Int = DEFAULT_AUTH_TIMEOUT_MS,
    private val allowPublicKeyOffer: Boolean = true,
    private val onAuthorizationRequired: (() -> Unit)? = null
) : Closeable {

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 5000
        const val DEFAULT_READ_TIMEOUT_MS = 15000
        const val DEFAULT_AUTH_TIMEOUT_MS = 45000
    }

    @Volatile
    private var socket: Socket? = null
    @Volatile
    private var plainInputStream: DataInputStream? = null
    @Volatile
    private var plainOutputStream: DataOutputStream? = null

    @Volatile
    private var useTls = false

    @Volatile
    private var tlsSocket: SSLSocket? = null
    @Volatile
    private var tlsInputStream: DataInputStream? = null
    @Volatile
    private var tlsOutputStream: DataOutputStream? = null

    private val nextLocalId = AtomicInteger(1)

    val isTls: Boolean get() = useTls

    private val inputStream: DataInputStream
        get() = (if (useTls) tlsInputStream else plainInputStream)
            ?: throw IllegalStateException("AdbClient is not connected or already closed")

    private val outputStream: DataOutputStream
        get() = (if (useTls) tlsOutputStream else plainOutputStream)
            ?: throw IllegalStateException("AdbClient is not connected or already closed")

    fun connect() {
        require(port in 1..65535) { "Invalid ADB port: $port" }
        useTls = false
        val plainSocket = Socket()
        socket = plainSocket

        try {
            plainSocket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            plainSocket.tcpNoDelay = true
            plainSocket.soTimeout = readTimeoutMs

            plainInputStream = DataInputStream(plainSocket.getInputStream())
            plainOutputStream = DataOutputStream(plainSocket.getOutputStream())

            write(A_CNXN, A_VERSION, A_MAXDATA, "host::")

            var message = read()
            if (message.command == A_STLS) {
                if (!BuildUtils.atLeast29) {
                    error("Connect to adb with TLS is not supported before Android 9")
                }
                write(A_STLS, A_STLS_VERSION, 0)

                val sslContext = key.sslContext
                val sslSocket = sslContext.socketFactory.createSocket(plainSocket, host, port, true) as SSLSocket
                tlsSocket = sslSocket
                sslSocket.soTimeout = readTimeoutMs
                sslSocket.startHandshake()
                Log.d(TAG, "TLS handshake succeeded.")

                tlsInputStream = DataInputStream(sslSocket.inputStream)
                tlsOutputStream = DataOutputStream(sslSocket.outputStream)
                useTls = true

                message = try {
                    read()
                } catch (e: EOFException) {
                    throw AdbPairingRequiredException("Wireless ADB closed TLS session before A_CNXN (pairing required)", e)
                }
            } else if (message.command == A_AUTH) {
                if (message.arg0 != ADB_AUTH_TOKEN) {
                    error("Expected ADB_AUTH_TOKEN, got ${message.arg0}")
                }
                write(A_AUTH, ADB_AUTH_SIGNATURE, 0, key.sign(message.data))

                message = read()
                if (message.command != A_CNXN) {
                    if (!allowPublicKeyOffer) {
                        throw AdbAuthorizationRequiredException("ADB key is not yet authorized on $host:$port")
                    }
                    onAuthorizationRequired?.invoke()
                    val previousTimeout = plainSocket.soTimeout
                    try {
                        plainSocket.soTimeout = authTimeoutMs
                        write(A_AUTH, ADB_AUTH_RSAPUBLICKEY, 0, key.adbPublicKey)
                        message = read()
                    } catch (e: SocketTimeoutException) {
                        throw AdbAuthorizationRequiredException("Timed out waiting for ADB authorization", e)
                    } catch (e: EOFException) {
                        throw AdbAuthorizationRequiredException("ADB closed connection while awaiting authorization", e)
                    } catch (e: SocketException) {
                        throw AdbAuthorizationRequiredException("ADB connection dropped while awaiting authorization", e)
                    } finally {
                        runCatching { plainSocket.soTimeout = previousTimeout }
                    }
                }
            }

            if (message.command != A_CNXN) {
                throw AdbAuthorizationRequiredException("Expected A_CNXN, got ${message.toStringShort()}")
            }
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    /**
     * Opens an arbitrary ADB protocol service stream (e.g. `shell:...`, `tcpip:5555`, `usb:`).
     */
    fun openService(service: String, listener: ((ByteArray) -> Unit)? = null) {
        val localId = nextLocalId.getAndIncrement()
        write(A_OPEN, localId, 0, service)

        var message = read()
        when (message.command) {
            A_OKAY -> {
                while (true) {
                    message = read()
                    val remoteId = message.arg0
                    if (message.command == A_WRTE) {
                        if (message.data_length > 0 && message.data != null) {
                            listener?.invoke(message.data)
                        }
                        write(A_OKAY, localId, remoteId)
                    } else if (message.command == A_CLSE) {
                        runCatching { write(A_CLSE, localId, remoteId) }
                        break
                    } else {
                        error("Unexpected ADB message in stream: ${message.toStringShort()}")
                    }
                }
            }
            A_CLSE -> {
                val remoteId = message.arg0
                runCatching { write(A_CLSE, localId, remoteId) }
            }
            else -> {
                error("Expected A_OKAY or A_CLSE, got ${message.toStringShort()}")
            }
        }
    }

    fun shellCommand(command: String, listener: ((ByteArray) -> Unit)? = null) {
        openService("shell:$command", listener)
    }

    /**
     * Opens an ADB service and returns its UTF-8 text response.
     * When [tolerateDisconnectAfterSend] is true (used for `tcpip:<port>` and `usb:` which restart `adbd`),
     * disconnects occurring after the `A_OPEN` packet is flushed are treated as the expected `adbd` restart.
     */
    fun openServiceForText(service: String, tolerateDisconnectAfterSend: Boolean = false): String {
        val output = StringBuilder()
        val localId = nextLocalId.getAndIncrement()
        write(A_OPEN, localId, 0, service)

        try {
            var message = read()
            when (message.command) {
                A_OKAY -> {
                    while (true) {
                        message = read()
                        val remoteId = message.arg0
                        if (message.command == A_WRTE) {
                            if (message.data_length > 0 && message.data != null) {
                                output.append(String(message.data, Charsets.UTF_8))
                            }
                            write(A_OKAY, localId, remoteId)
                        } else if (message.command == A_CLSE) {
                            runCatching { write(A_CLSE, localId, remoteId) }
                            break
                        } else {
                            error("Unexpected ADB message in stream: ${message.toStringShort()}")
                        }
                    }
                }
                A_CLSE -> {
                    val remoteId = message.arg0
                    runCatching { write(A_CLSE, localId, remoteId) }
                }
                else -> {
                    error("Expected A_OKAY or A_CLSE, got ${message.toStringShort()}")
                }
            }
        } catch (e: EOFException) {
            if (!tolerateDisconnectAfterSend) throw e
            Log.d(TAG, "ADB disconnected after '$service' (expected adbd restart): ${e.message}")
        } catch (e: SocketException) {
            if (!tolerateDisconnectAfterSend) throw e
            Log.d(TAG, "ADB socket closed after '$service' (expected adbd restart): ${e.message}")
        } catch (e: SSLException) {
            if (!tolerateDisconnectAfterSend) throw e
            Log.d(TAG, "ADB TLS stream closed after '$service' (expected adbd restart): ${e.message}")
        }
        return output.toString().trim()
    }

    /**
     * Sends the ADB protocol `tcpip:<port>` service request (equivalent to `adb tcpip <port>`).
     * Note that `adbd` restarts itself immediately after accepting this request.
     */
    fun switchToTcpIp(tcpPort: Int): String {
        require(tcpPort in 1..65535) { "Invalid TCP port: $tcpPort" }
        return openServiceForText("tcpip:$tcpPort", tolerateDisconnectAfterSend = true)
    }

    /**
     * Sends the ADB protocol `usb:` service request (equivalent to `adb usb`) to disable TCP listening.
     */
    fun switchToUsb(): String {
        return openServiceForText("usb:", tolerateDisconnectAfterSend = true)
    }

    private fun write(command: Int, arg0: Int, arg1: Int, data: ByteArray? = null) = write(AdbMessage(command, arg0, arg1, data))

    private fun write(command: Int, arg0: Int, arg1: Int, data: String) = write(AdbMessage(command, arg0, arg1, data))

    private fun write(message: AdbMessage) {
        val os = outputStream
        os.write(message.toByteArray())
        os.flush()
        Log.d(TAG, "write ${message.toStringShort()}")
    }

    private fun read(): AdbMessage {
        val buffer = ByteBuffer.allocate(AdbMessage.HEADER_LENGTH).order(ByteOrder.LITTLE_ENDIAN)

        inputStream.readFully(buffer.array(), 0, AdbMessage.HEADER_LENGTH)

        val command = buffer.int
        val arg0 = buffer.int
        val arg1 = buffer.int
        val dataLength = buffer.int
        val checksum = buffer.int
        val magic = buffer.int
        if (magic != (command xor -1) || dataLength < 0 || dataLength > MAX_PAYLOAD) {
            throw IllegalArgumentException("Invalid ADB header (command=$command, dataLength=$dataLength)")
        }
        val data = if (dataLength > 0) {
            ByteArray(dataLength).also { inputStream.readFully(it, 0, dataLength) }
        } else {
            ByteArray(0)
        }
        val message = AdbMessage(command, arg0, arg1, dataLength, checksum, magic, data)
        message.validateOrThrow()
        Log.d(TAG, "read ${message.toStringShort()}")
        return message
    }

    override fun close() {
        val wasTls = useTls
        runCatching { plainInputStream?.close() }
        plainInputStream = null
        runCatching { plainOutputStream?.close() }
        plainOutputStream = null
        runCatching { socket?.close() }
        socket = null

        if (wasTls || tlsSocket != null) {
            runCatching { tlsInputStream?.close() }
            tlsInputStream = null
            runCatching { tlsOutputStream?.close() }
            tlsOutputStream = null
            runCatching { tlsSocket?.close() }
            tlsSocket = null
        }
    }
}