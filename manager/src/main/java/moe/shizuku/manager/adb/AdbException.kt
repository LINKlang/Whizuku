package moe.shizuku.manager.adb

@Suppress("NOTHING_TO_INLINE")
inline fun adbError(message: Any): Nothing = throw AdbException(message.toString())

open class AdbException : Exception {

    constructor(message: String, cause: Throwable?) : super(message, cause)
    constructor(message: String) : super(message)
    constructor(cause: Throwable) : super(cause)
    constructor()
}

class AdbInvalidPairingCodeException : AdbException()

class AdbKeyException(cause: Throwable) : AdbException(cause)

class AdbAuthorizationRequiredException(
    message: String = "ADB authorization required",
    cause: Throwable? = null
) : AdbException(message, cause)

class AdbPairingRequiredException(
    message: String = "Wireless ADB pairing required",
    cause: Throwable? = null
) : AdbException(message, cause)

class AdbServiceUnavailableException(
    message: String = "ADB service unavailable",
    cause: Throwable? = null
) : AdbException(message, cause)
