package dev.jdtech.mpv

import android.content.Context
import android.view.Surface
import java.util.concurrent.CopyOnWriteArrayList

/**
 * JNI wrapper compatible with libplayer.so from dev.jdtech.mpv:libmpv:1.1.0.
 *
 * The upstream AAR's classes.jar targets Java 17 / Kotlin 2.2 / minSdk 26,
 * whereas this project builds with JDK 11 / Kotlin 1.7 / minSdk 21.
 * Method names and JVM signatures here must match libplayer.so's JNI contract.
 */
@Suppress("unused")
class MPVLib private constructor(private var nativeInstance: Long) {

    companion object {
        @Volatile
        private var librariesLoaded = false

        @Volatile
        private var loadError: Throwable? = null

        private val loadLock = Any()

        /**
         * Loads libmpv.so and libplayer.so once in a thread-safe, non-fatal manner.
         */
        @JvmStatic
        fun ensureLibrariesLoaded(): Boolean {
            if (librariesLoaded) {
                return true
            }
            synchronized(loadLock) {
                if (librariesLoaded) {
                    return true
                }
                return try {
                    System.loadLibrary("mpv")
                    System.loadLibrary("player")
                    loadError = null
                    librariesLoaded = true
                    true
                } catch (t: Throwable) {
                    loadError = t
                    false
                }
            }
        }

        @JvmStatic
        fun getLoadError(): Throwable? = loadError

        @JvmStatic
        fun create(context: Context): MPVLib? {
            if (!ensureLibrariesLoaded()) {
                return null
            }
            val appCtx = context.applicationContext ?: context
            val instance = MPVLib(0L)
            val handle = instance.nativeCreate(instance, appCtx)
            if (handle == 0L) {
                return null
            }
            instance.nativeInstance = handle
            return instance
        }
    }

    private val observers: MutableList<EventObserver> = CopyOnWriteArrayList()
    private val logObservers: MutableList<LogObserver> = CopyOnWriteArrayList()

    private fun isCreated(): Boolean = nativeInstance != 0L

    private external fun nativeCreate(mpvLib: MPVLib, appctx: Context): Long

    fun init() {
        if (!isCreated()) {
            return
        }
        nativeInit(nativeInstance)
    }

    private external fun nativeInit(nativeInstance: Long)

    fun destroy() {
        val handle = nativeInstance
        if (handle == 0L) {
            return
        }
        nativeInstance = 0L
        nativeDestroy(handle)
    }

    private external fun nativeDestroy(nativeInstance: Long)

    fun attachSurface(surface: Surface) {
        if (!isCreated()) {
            return
        }
        nativeAttachSurface(nativeInstance, surface)
    }

    private external fun nativeAttachSurface(nativeInstance: Long, surface: Surface)

    fun detachSurface() {
        if (!isCreated()) {
            return
        }
        nativeDetachSurface(nativeInstance)
    }

    private external fun nativeDetachSurface(nativeInstance: Long)

    fun command(cmd: Array<String>) {
        commandWithResult(cmd)
    }

    fun commandWithResult(cmd: Array<String>): Int {
        if (!isCreated()) {
            return MpvError.MPV_ERROR_UNINITIALIZED
        }
        return nativeCommand(nativeInstance, cmd)
    }

    private external fun nativeCommand(nativeInstance: Long, cmd: Array<String>): Int

    fun requestLogMessages(minLevel: String): Int {
        if (!isCreated()) {
            return MpvError.MPV_ERROR_UNINITIALIZED
        }
        return nativeRequestLogMessages(nativeInstance, minLevel)
    }

    private external fun nativeRequestLogMessages(nativeInstance: Long, minLevel: String): Int

    fun setOptionString(name: String, value: String): Int {
        if (!isCreated()) {
            return MpvError.MPV_ERROR_UNINITIALIZED
        }
        return nativeSetOptionString(nativeInstance, name, value)
    }

    private external fun nativeSetOptionString(
        nativeInstance: Long,
        name: String,
        value: String
    ): Int

    fun getPropertyInt(property: String): Int? {
        if (!isCreated()) {
            return null
        }
        return nativeGetPropertyInt(nativeInstance, property)
    }

    private external fun nativeGetPropertyInt(nativeInstance: Long, property: String): Int?

    fun getPropertyLong(property: String): Long? {
        if (!isCreated()) {
            return null
        }
        return nativeGetPropertyLong(nativeInstance, property)
    }

    private external fun nativeGetPropertyLong(nativeInstance: Long, property: String): Long?

    fun setPropertyInt(property: String, value: Int) {
        if (!isCreated()) {
            return
        }
        nativeSetPropertyInt(nativeInstance, property, value)
    }

    private external fun nativeSetPropertyInt(nativeInstance: Long, property: String, value: Int)

    fun getPropertyDouble(property: String): Double? {
        if (!isCreated()) {
            return null
        }
        return nativeGetPropertyDouble(nativeInstance, property)
    }

    private external fun nativeGetPropertyDouble(nativeInstance: Long, property: String): Double?

    fun setPropertyDouble(property: String, value: Double) {
        if (!isCreated()) {
            return
        }
        nativeSetPropertyDouble(nativeInstance, property, value)
    }

    private external fun nativeSetPropertyDouble(
        nativeInstance: Long,
        property: String,
        value: Double
    )

    fun getPropertyBoolean(property: String): Boolean? {
        if (!isCreated()) {
            return null
        }
        return nativeGetPropertyBoolean(nativeInstance, property)
    }

    private external fun nativeGetPropertyBoolean(nativeInstance: Long, property: String): Boolean?

    fun setPropertyBoolean(property: String, value: Boolean) {
        if (!isCreated()) {
            return
        }
        nativeSetPropertyBoolean(nativeInstance, property, value)
    }

    private external fun nativeSetPropertyBoolean(
        nativeInstance: Long,
        property: String,
        value: Boolean
    )

    fun getPropertyString(property: String): String? {
        if (!isCreated()) {
            return null
        }
        return nativeGetPropertyString(nativeInstance, property)
    }

    private external fun nativeGetPropertyString(nativeInstance: Long, property: String): String?

    fun setPropertyString(property: String, value: String) {
        if (!isCreated()) {
            return
        }
        nativeSetPropertyString(nativeInstance, property, value)
    }

    private external fun nativeSetPropertyString(
        nativeInstance: Long,
        property: String,
        value: String
    )

    fun observeProperty(property: String, format: Int) {
        if (!isCreated()) {
            return
        }
        nativeObserveProperty(nativeInstance, property, format)
    }

    private external fun nativeObserveProperty(
        nativeInstance: Long,
        property: String,
        format: Int
    )

    fun addObserver(o: EventObserver) {
        observers.add(o)
    }

    fun removeObserver(o: EventObserver) {
        observers.remove(o)
    }

    fun event(eventId: Int) {
        for (o in observers) {
            o.event(eventId)
        }
    }

    fun eventEndFile(reason: Int, error: Int) {
        for (o in observers) {
            o.eventEndFile(reason, error)
        }
    }

    fun eventProperty(property: String) {
        for (o in observers) {
            o.eventProperty(property)
        }
    }

    fun eventProperty(property: String, value: Long) {
        for (o in observers) {
            o.eventProperty(property, value)
        }
    }

    fun eventProperty(property: String, value: Double) {
        for (o in observers) {
            o.eventProperty(property, value)
        }
    }

    fun eventProperty(property: String, value: Boolean) {
        for (o in observers) {
            o.eventProperty(property, value)
        }
    }

    fun eventProperty(property: String, value: String) {
        for (o in observers) {
            o.eventProperty(property, value)
        }
    }

    fun addLogObserver(o: LogObserver) {
        logObservers.add(o)
    }

    fun removeLogObserver(o: LogObserver) {
        logObservers.remove(o)
    }

    fun logMessage(prefix: String, level: Int, text: String) {
        for (o in logObservers) {
            o.logMessage(prefix, level, text)
        }
    }

    private fun onPropertyChange(id: Long, value: Any?) {}

    private fun onReply(id: Long, error: Int, result: ByteArray?) {}

    private fun onEvent(
        eventId: Int,
        entryId: Long,
        reason: Int,
        error: Int,
        insertId: Long,
        insertCount: Int,
        args: Array<String>?
    ) {}

    interface EventObserver {
        fun event(eventId: Int) {}
        fun eventEndFile(reason: Int, error: Int) {}
        fun eventProperty(property: String) {}
        fun eventProperty(property: String, value: Long) {}
        fun eventProperty(property: String, value: Double) {}
        fun eventProperty(property: String, value: Boolean) {}
        fun eventProperty(property: String, value: String) {}
    }

    interface LogObserver {
        fun logMessage(prefix: String, level: Int, text: String) {}
    }

    object MpvFormat {
        const val MPV_FORMAT_NONE = 0
        const val MPV_FORMAT_STRING = 1
        const val MPV_FORMAT_OSD_STRING = 2
        const val MPV_FORMAT_FLAG = 3
        const val MPV_FORMAT_INT64 = 4
        const val MPV_FORMAT_DOUBLE = 5
        const val MPV_FORMAT_NODE = 6
        const val MPV_FORMAT_NODE_ARRAY = 7
        const val MPV_FORMAT_NODE_MAP = 8
        const val MPV_FORMAT_BYTE_ARRAY = 9
    }

    object MpvEvent {
        const val MPV_EVENT_NONE = 0
        const val MPV_EVENT_SHUTDOWN = 1
        const val MPV_EVENT_LOG_MESSAGE = 2
        const val MPV_EVENT_GET_PROPERTY_REPLY = 3
        const val MPV_EVENT_SET_PROPERTY_REPLY = 4
        const val MPV_EVENT_COMMAND_REPLY = 5
        const val MPV_EVENT_START_FILE = 6
        const val MPV_EVENT_END_FILE = 7
        const val MPV_EVENT_FILE_LOADED = 8
        const val MPV_EVENT_IDLE = 11
        const val MPV_EVENT_TICK = 14
        const val MPV_EVENT_CLIENT_MESSAGE = 16
        const val MPV_EVENT_VIDEO_RECONFIG = 17
        const val MPV_EVENT_AUDIO_RECONFIG = 18
        const val MPV_EVENT_SEEK = 20
        const val MPV_EVENT_PLAYBACK_RESTART = 21
        const val MPV_EVENT_PROPERTY_CHANGE = 22
        const val MPV_EVENT_QUEUE_OVERFLOW = 24
        const val MPV_EVENT_HOOK = 25
    }

    object MpvEndFileReason {
        const val MPV_END_FILE_REASON_EOF = 0
        const val MPV_END_FILE_REASON_STOP = 2
        const val MPV_END_FILE_REASON_QUIT = 3
        const val MPV_END_FILE_REASON_ERROR = 4
        const val MPV_END_FILE_REASON_REDIRECT = 5
    }

    object MpvError {
        const val MPV_ERROR_SUCCESS = 0
        const val MPV_ERROR_EVENT_QUEUE_FULL = -1
        const val MPV_ERROR_NOMEM = -2
        const val MPV_ERROR_UNINITIALIZED = -3
        const val MPV_ERROR_INVALID_PARAMETER = -4
        const val MPV_ERROR_OPTION_NOT_FOUND = -5
        const val MPV_ERROR_OPTION_FORMAT = -6
        const val MPV_ERROR_OPTION_ERROR = -7
        const val MPV_ERROR_PROPERTY_NOT_FOUND = -8
        const val MPV_ERROR_PROPERTY_FORMAT = -9
        const val MPV_ERROR_PROPERTY_UNAVAILABLE = -10
        const val MPV_ERROR_PROPERTY_ERROR = -11
        const val MPV_ERROR_COMMAND = -12
        const val MPV_ERROR_LOADING_FAILED = -13
        const val MPV_ERROR_AO_INIT_FAILED = -14
        const val MPV_ERROR_VO_INIT_FAILED = -15
        const val MPV_ERROR_NOTHING_TO_PLAY = -16
        const val MPV_ERROR_UNKNOWN_FORMAT = -17
        const val MPV_ERROR_UNSUPPORTED = -18
        const val MPV_ERROR_NOT_IMPLEMENTED = -19
        const val MPV_ERROR_GENERIC = -20
    }

    object MpvLogLevel {
        const val MPV_LOG_LEVEL_NONE = 0
        const val MPV_LOG_LEVEL_FATAL = 10
        const val MPV_LOG_LEVEL_ERROR = 20
        const val MPV_LOG_LEVEL_WARN = 30
        const val MPV_LOG_LEVEL_INFO = 40
        const val MPV_LOG_LEVEL_V = 50
        const val MPV_LOG_LEVEL_DEBUG = 60
        const val MPV_LOG_LEVEL_TRACE = 70
    }
}
