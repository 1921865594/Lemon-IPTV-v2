package top.yogiczy.mytv.utils

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import android.os.Process
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 应用内部崩溃与运行日志收集器。
 *
 * 日志只写入 Context.filesDir/crash-reports，不需要外部存储权限。
 * 捕获内容包括：
 * 1. 所有通过本项目 Logger 记录的日志；
 * 2. 未捕获的 Java/Kotlin 线程异常；
 * 3. Application / Activity 启动时间线；
 * 4. 崩溃时的系统、设备、版本和 ABI 信息。
 *
 * Android 原生 SIGSEGV 等进程级 native crash 不一定会进入 Java 异常处理器，
 * 这类崩溃仍需系统 tombstone 或 logcat 配合分析。
 */
object CrashReporter {
    private const val TAG = "LemonTVCrashReporter"
    private const val DIRECTORY_NAME = "crash-reports"
    private const val MAX_DAILY_LOG_BYTES = 2L * 1024L * 1024L
    private const val LAST_EXIT_MARKER_FILE = "crash-reports-last-process-exit-timestamp.txt"

    private val lock = Any()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var previousHandler: Thread.UncaughtExceptionHandler? = null


    /** 必须尽可能在 Application.onCreate() 开始时调用。 */
    fun initialize(application: Application) {
        if (initialized) return

        synchronized(lock) {
            if (initialized) return

            appContext = application.applicationContext

            // 每次启动都清空上一次运行留下的日志，当前进程从全新的日志文件开始记录。
            // 进程退出时间戳单独保存在 filesDir 根目录，避免清理时丢失历史退出游标。
            runCatching { clearPreviousSessionLogs(application) }
                .onFailure { Log.e(TAG, "清理上次运行的私有崩溃日志失败", it) }

            previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            runCatching {
                Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                    handleUncaughtException(thread, throwable)
                }
            }.onFailure {
                Log.e(TAG, "安装全局未捕获异常处理器失败", it)
            }

            initialized = true
            record("INFO", TAG, "========== PROCESS START ==========")
            record("INFO", TAG, "日志目录: ${getLogDirectory() ?: "不可用"}")
            record("INFO", TAG, environmentSummary(application))
            collectPreviousProcessExits(application)

            ensureLogDirectoryOrNull()?.let { directory ->
                val previousCrash = File(directory, "crash-latest.txt")
                if (previousCrash.isFile) {
                    record("WARN", TAG, "检测到上一次运行留下的崩溃报告: ${previousCrash.absolutePath}")
                }
            }

            application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {
                    mark("Activity.onCreate: ${activity.javaClass.name}")
                }

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) {
                    mark("Activity.onResume: ${activity.javaClass.name}")
                }

                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) {
                    mark("Activity.onDestroy: ${activity.javaClass.name}")
                }
            })
        }
    }

    /** 写入普通日志。Logger 的 DEBUG/INFO/WARN/ERROR 都会进入此处。 */
    fun record(
        level: String,
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        val context = appContext ?: return
        runCatching {
            val threadName = Thread.currentThread().name
            val header = "${now()} [$level] pid=${Process.myPid()} thread=$threadName [$tag] $message\n"
            val exceptionText = throwable?.let { throwableToString(it) }.orEmpty()
            synchronized(lock) {
                val directory = ensureLogDirectory(context)
                appendDailyLog(directory, header + exceptionText)
            }
        }.onFailure {
            // 日志系统自身绝不能反过来导致应用崩溃。
            Log.e(TAG, "写入运行日志失败: $message", it)
        }
    }

    fun mark(message: String) = record("LIFECYCLE", TAG, message)

    fun recordException(tag: String, message: String, throwable: Throwable) {
        record("ERROR", tag, message, throwable)
    }

    /** 私有日志目录的绝对路径，便于设置页或调试工具展示。 */
    fun getLogDirectory(): String? = runCatching {
        (ensureLogDirectoryOrNull() ?: return null).absolutePath
    }.getOrNull()

    /** 最新一次未捕获异常报告；正常运行时可能不存在。 */
    fun getLatestCrashReport(): File? = runCatching {
        val directory = ensureLogDirectoryOrNull() ?: return null
        File(directory, "crash-latest.txt").takeIf { it.isFile }
    }.getOrNull()


    /**
     * Android 11+ 可在下一次启动时读取系统保留的上次进程退出原因，
     * 包括 Java crash、native crash 和 ANR。native trace 若由系统提供，会一并保存。
     */
    private fun collectPreviousProcessExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return

        runCatching {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return
            val directory = ensureLogDirectory(context)
            val marker = File(context.filesDir, LAST_EXIT_MARKER_FILE)
            val lastTimestamp = marker.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: 0L
            val exitInfos = activityManager.getHistoricalProcessExitReasons(context.packageName, 0, 16)
                .orEmpty()
                .filter { it.timestamp > lastTimestamp }
                .sortedBy { it.timestamp }

            var newestTimestamp = lastTimestamp
            for (exitInfo in exitInfos) {
                newestTimestamp = maxOf(newestTimestamp, exitInfo.timestamp)
                val reason = exitReasonName(exitInfo.reason)
                val traceFile = runCatching {
                    exitInfo.traceInputStream?.use { input ->
                        val file = File(directory, "system-trace-${exitInfo.timestamp}.txt")
                        val output = FileOutputStream(file, false)
                        try {
                            input.copyTo(output)
                            output.fd.sync()
                        } finally {
                            output.close()
                        }
                        file.name
                    }
                }.getOrNull()

                val report = buildString {
                    appendLine("========== LEMON TV PREVIOUS PROCESS EXIT ==========")
                    appendLine("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date(exitInfo.timestamp))}")
                    appendLine("Package: ${context.packageName}")
                    appendLine("Process: ${exitInfo.processName}")
                    appendLine("Reason: $reason (${exitInfo.reason})")
                    appendLine("Status: ${exitInfo.status}; importance=${exitInfo.importance}")
                    appendLine("Description: ${exitInfo.description ?: "(none)"}")
                    appendLine("PSS: ${exitInfo.pss} KB; RSS: ${exitInfo.rss} KB")
                    appendLine("Trace: ${traceFile ?: "system did not provide a trace"}")
                    appendLine("========== END PROCESS EXIT REPORT ==========")
                }

                val reportFile = File(directory, "process-exit-${exitInfo.timestamp}.txt")
                writeTextSync(reportFile, report)
                record("WARN", TAG, "检测到上次进程退出：$reason；报告=${reportFile.name}；trace=${traceFile ?: "无"}")

                if (exitInfo.reason == ApplicationExitInfo.REASON_CRASH ||
                    exitInfo.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
                    exitInfo.reason == ApplicationExitInfo.REASON_ANR ||
                    exitInfo.reason == ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
                ) {
                    writeTextSync(File(directory, "crash-latest.txt"), report)
                }
            }

            if (newestTimestamp > lastTimestamp) {
                writeTextSync(marker, newestTimestamp.toString())
            }
        }.onFailure {
            record("WARN", TAG, "读取 Android 历史进程退出信息失败", it)
        }
    }

    private fun exitReasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_UNKNOWN -> "UNKNOWN"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "JAVA_CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVE_CRASH"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "REASON_$reason"
    }

    private fun handleUncaughtException(thread: Thread, throwable: Throwable) {
        // 此处尽量使用同步文件写入，确保进程退出前报告已落盘。
        runCatching { writeFatalCrashReport(thread, throwable) }
            .onFailure { Log.e(TAG, "落盘崩溃报告失败", it) }

        val delegate = previousHandler
        if (delegate != null) {
            try {
                delegate.uncaughtException(thread, throwable)
                return
            } catch (handlerFailure: Throwable) {
                runCatching {
                    writeFatalCrashReport(thread, handlerFailure, "系统异常处理器自身发生异常")
                }
            }
        }

        // 极少数 ROM 没有默认 Handler 时，确保进程仍按崩溃语义退出。
        Process.killProcess(Process.myPid())
        kotlin.system.exitProcess(10)
    }

    private fun writeFatalCrashReport(
        thread: Thread,
        throwable: Throwable,
        additionalMessage: String? = null,
    ) {
        val context = appContext ?: return
        val report = buildString {
            appendLine("========== LEMON TV FATAL CRASH ==========")
            appendLine("Time: ${now()}")
            appendLine("Process: ${context.packageName} (pid=${Process.myPid()})")
            appendLine("Thread: ${thread.name} (id=${thread.id})")
            if (!additionalMessage.isNullOrBlank()) appendLine("Additional: $additionalMessage")
            appendLine(environmentSummary(context))
            appendLine("---------- STACK TRACE ----------")
            appendLine(throwableToString(throwable))
            appendLine("========== END CRASH REPORT ==========")
        }

        synchronized(lock) {
            val directory = ensureLogDirectory(context)
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())
            val namedCrash = File(directory, "crash-$timestamp.txt")
            writeTextSync(namedCrash, report)
            writeTextSync(File(directory, "crash-latest.txt"), report)
            appendDailyLog(
                directory,
                "${now()} [FATAL] pid=${Process.myPid()} thread=${thread.name} [UncaughtException] 未捕获异常，详细报告见 ${namedCrash.name}\n$report\n",
                sync = true,
            )
        }
    }

    private fun environmentSummary(context: Context): String {
        val packageInfo = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()

        @Suppress("DEPRECATION")
        val versionCode = packageInfo?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode
            else it.versionCode.toLong()
        } ?: -1L

        return buildString {
            appendLine("Package: ${context.packageName}")
            appendLine("Version: ${packageInfo?.versionName ?: "unknown"} ($versionCode)")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Product: ${Build.PRODUCT}; device=${Build.DEVICE}; brand=${Build.BRAND}")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Build fingerprint: ${Build.FINGERPRINT}")
            appendLine("Debuggable: ${runCatching { (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 }.getOrDefault(false)}")
        }.trimEnd()
    }

    private fun ensureLogDirectoryOrNull(): File? {
        val context = appContext ?: return null
        return ensureLogDirectory(context)
    }

    private fun ensureLogDirectory(context: Context = appContext ?: error("CrashReporter not initialized")): File {
        val primary = File(context.filesDir, DIRECTORY_NAME)
        if ((primary.isDirectory || primary.mkdirs()) && primary.canWrite()) return primary

        // 私有缓存目录作为 filesDir 不可写时的备用位置，同样不对外公开。
        val fallback = File(context.cacheDir, DIRECTORY_NAME)
        if ((fallback.isDirectory || fallback.mkdirs()) && fallback.canWrite()) return fallback

        throw IllegalStateException("无法创建应用私有日志目录: ${primary.absolutePath}")
    }

    private fun appendDailyLog(directory: File, content: String, sync: Boolean = false) {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val file = File(directory, "app-$date.log")
        rotateIfNeeded(file)
        appendText(file, content, sync)
    }

    private fun rotateIfNeeded(file: File) {
        if (!file.isFile || file.length() < MAX_DAILY_LOG_BYTES) return
        File(file.absolutePath + ".3").delete()
        File(file.absolutePath + ".2").renameTo(File(file.absolutePath + ".3"))
        File(file.absolutePath + ".1").renameTo(File(file.absolutePath + ".2"))
        file.renameTo(File(file.absolutePath + ".1"))
    }

    /**
     * 清理 crash-reports 目录中的全部旧文件及子目录。
     * 该方法只在 Application 首次初始化时调用一次，每个新进程启动都会执行。
     */
    private fun clearPreviousSessionLogs(context: Context) {
        val directory = ensureLogDirectory(context)
        val legacyMarker = File(directory, "last-process-exit-timestamp.txt")
        val persistentMarker = File(context.filesDir, LAST_EXIT_MARKER_FILE)

        // 兼容旧版本：首次升级时将旧目录中的退出游标迁移到目录外，再清理日志目录。
        if (!persistentMarker.isFile && legacyMarker.isFile) {
            runCatching { writeTextSync(persistentMarker, legacyMarker.readText().trim()) }
                .onFailure { Log.w(TAG, "迁移历史进程退出标记失败", it) }
        }

        val oldEntries = directory.listFiles().orEmpty()
        var deletedCount = 0
        oldEntries.forEach { entry ->
            val deleted = if (entry.isDirectory) entry.deleteRecursively() else entry.delete()
            if (deleted) deletedCount++ else Log.w(TAG, "无法删除旧日志文件: ${entry.absolutePath}")
        }
        Log.i(TAG, "已清理上次运行的崩溃日志：$deletedCount/${oldEntries.size} 项")
    }

    private fun appendText(file: File, content: String, sync: Boolean) {
        val stream = FileOutputStream(file, true)
        try {
            val writer = OutputStreamWriter(stream, Charsets.UTF_8)
            writer.write(content)
            writer.flush()
            if (sync) stream.fd.sync()
        } finally {
            stream.close()
        }
    }

    private fun writeTextSync(file: File, content: String) {
        val stream = FileOutputStream(file, false)
        try {
            val writer = OutputStreamWriter(stream, Charsets.UTF_8)
            writer.write(content)
            writer.flush()
            stream.fd.sync()
        } finally {
            stream.close()
        }
    }

    private fun throwableToString(throwable: Throwable): String {
        val stringWriter = StringWriter()
        PrintWriter(stringWriter).use { throwable.printStackTrace(it) }
        return stringWriter.toString().let { if (it.endsWith("\n")) it else "$it\n" }
    }

    private fun now(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
}
