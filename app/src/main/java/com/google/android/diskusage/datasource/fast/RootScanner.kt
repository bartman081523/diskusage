package com.google.android.diskusage.datasource.fast

import android.os.Build
import androidx.annotation.Keep
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import kotlin.system.exitProcess

/**
 * Entry point of the privileged scanner process.
 *
 * Root only applies to processes started by `su`, not to the app itself, and
 * `libscan.so` is a JNI library that cannot be executed. `su` therefore starts
 * `app_process` with the APK as class path; [main] loads the library straight
 * from the APK and writes the serialised tree to stdout.
 */
@Keep
object RootScanner {
    private const val EXIT_FAILED = 1

    @JvmStatic
    fun main(args: Array<String>) {
        val complete = try {
            val (apk, path) = args
            loadLibrary(apk)
            FileOutputStream(FileDescriptor.out).use { NativeScannerStream.scanTo(path, it) }
        } catch (t: Throwable) {
            System.err.println(t)
            false
        }
        exitProcess(if (complete) 0 else EXIT_FAILED)
    }

    private fun loadLibrary(apk: String) {
        // The first ABI that matches the bitness of this process wins.
        for (abi in Build.SUPPORTED_ABIS) {
            try {
                System.load("$apk!/lib/$abi/libscan.so")
                return
            } catch (e: UnsatisfiedLinkError) {
                System.err.println(e)
            }
        }
        throw IOException("libscan.so could not be loaded from $apk")
    }

    /**
     * Shell script that scans [path] as root.
     *
     * Since Android 11 an app only sees its own directory below `/data/data`, and
     * `su` may inherit that view. The scan runs in the mount namespace of init to
     * see everything, if `nsenter` is available.
     */
    fun command(apk: String, path: String): String = """
        exec 2>/dev/null
        ns=
        nsenter -t 1 -m true && ns="nsenter -t 1 -m"
        export CLASSPATH=${quote(apk)}
        exec ${'$'}ns app_process /system/bin ${RootScanner::class.java.name} ${quote(apk)} ${quote(path)}
    """.trimIndent() + "\n"

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
