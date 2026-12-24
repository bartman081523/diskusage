package com.google.android.diskusage

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.google.android.diskusage.utils.UpdatePrompt
import timber.log.Timber

class DiskUsageApplication: Application() {
    companion object {
        private var instance: DiskUsageApplication? = null
        fun getInstance() = instance
            ?: throw IllegalStateException("DiskUsage application is not created!")

    }
    override fun onCreate() {
        super.onCreate()
        instance = this
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {
                UpdatePrompt.onActivityResumed(activity)
            }
            override fun onActivityPaused(activity: Activity) {
                UpdatePrompt.onActivityPaused(activity)
            }
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        try {
            if (BuildConfig.DEBUG) {
                Timber.plant(
                    object : Timber.DebugTree() {
                        override fun createStackElementTag(element: StackTraceElement): String =
                            "${super.createStackElementTag(element)}|${element.fileName}:${element.lineNumber}"

                        override fun log(
                            priority: Int,
                            tag: String?,
                            message: String,
                            t: Throwable?,
                        ) {
                            super.log(
                                priority,
                                "[${Thread.currentThread().name}] ${tag?.substringBefore('|')}",
                                "${tag?.substringAfter('|')}] $message",
                                t,
                            )
                        }
                    },
                )
            }
        } catch (e: Exception) {
            e.fillInStackTrace()
            return
        }
    }
}
