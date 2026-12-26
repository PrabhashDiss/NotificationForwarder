package com.itsazni.notificationforwarder.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.itsazni.notificationforwarder.data.NotificationRepository
import com.itsazni.notificationforwarder.settings.SettingsStore
import com.itsazni.notificationforwarder.worker.WorkerScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AppNotificationListenerService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class RecentEvent(
        val contentHash: Int,
        val postedAt: Long,
        val eventTime: Long,
        val seenAt: Long
    )

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        val settings = SettingsStore(applicationContext)
        if (settings.lastPostTime == 0L) {
            settings.lastPostTime = System.currentTimeMillis()
            return
        }
        val since = settings.lastPostTime
        runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.postTime > since }
            .sortedBy { it.postTime }
            .forEach { onNotificationPosted(it) }
    }

    override fun onListenerDisconnected() {
        instance = null
        super.onListenerDisconnected()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        // A status such as a download is reported again only after it has gone away.
        if (sbn != null && sbn.isOngoing) {
            synchronized(dedupLock) { recentEvents.remove(buildStableKey(sbn)) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        val item = sbn ?: return
        if (item.packageName == packageName) {
            return
        }

        val notification: Notification = item.notification
        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

        val settings = SettingsStore(applicationContext)
        if (item.postTime > settings.lastPostTime) {
            settings.lastPostTime = item.postTime
        }

        if (shouldSkip(item, notification, title, text, bigText)) {
            return
        }

        serviceScope.launch {
            // An outgoing call's alert can appear just before the call starts, an incoming one while it still rings.
            if (notification.category == Notification.CATEGORY_CALL) {
                delay(CALL_START_MS)
            }
            val inCall = getSystemService(AudioManager::class.java).mode == AudioManager.MODE_IN_CALL
            val repository = NotificationRepository(applicationContext)
            repository.enqueue(
                packageName = item.packageName,
                appName = resolveAppName(item.packageName),
                title = title,
                text = if (bigText.length > text.length) bigText else text,
                postedAt = item.postTime,
                notificationKey = item.key,
                inCall = inCall
            )
            WorkerScheduler.enqueueImmediate(applicationContext)
        }
    }

    private fun resolveAppName(pkg: String): String {
        return runCatching {
            val pm = packageManager
            val applicationInfo = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(applicationInfo).toString()
        }.getOrDefault(pkg)
    }

    private fun shouldSkip(
        sbn: StatusBarNotification,
        notification: Notification,
        title: String,
        text: String,
        bigText: String
    ): Boolean {
        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        if (isGroupSummary) {
            return true
        }

        val stableKey = buildStableKey(sbn)
        val contentHash = listOf(title, text, bigText).joinToString("\u001f").hashCode()
        val now = System.currentTimeMillis()

        synchronized(dedupLock) {
            val previous = recentEvents[stableKey]
            if (previous != null) {
                val sameContent = previous.contentHash == contentHash
                val samePostTime = previous.postedAt == sbn.postTime
                val burstUpdate = now - previous.seenAt <= DUPLICATE_WINDOW_MS
                // Apps repost old notifications unchanged, for example when another chat gets a message.
                val sameEvent = previous.eventTime == notification.`when`
                if (sbn.isOngoing || (sameContent && (samePostTime || burstUpdate || sameEvent))) {
                    return true
                }
            }

            recentEvents[stableKey] = RecentEvent(
                contentHash = contentHash,
                postedAt = sbn.postTime,
                eventTime = notification.`when`,
                seenAt = now
            )
            trimRecentEvents()
        }

        return false
    }

    private fun buildStableKey(sbn: StatusBarNotification): String {
        val fallback = buildString {
            append(sbn.packageName)
            append('|')
            append(sbn.id)
            append('|')
            append(sbn.tag ?: "")
            append('|')
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                append(sbn.user.hashCode())
            } else {
                append("legacy-user")
            }
        }
        return sbn.key.ifBlank { fallback }
    }

    private fun trimRecentEvents() {
        while (recentEvents.size > MAX_RECENT_EVENTS) {
            val firstKey = recentEvents.entries.firstOrNull()?.key ?: return
            recentEvents.remove(firstKey)
        }
    }

    companion object {
        private const val DUPLICATE_WINDOW_MS = 500L
        private const val CALL_START_MS = 1_000L
        private const val MAX_RECENT_EVENTS = 512
        private const val REBIND_INTERVAL_MS = 6 * 60 * 60 * 1000L

        // Shared by all instances, because each reconnect creates a new one.
        private val dedupLock = Any()
        private val recentEvents = LinkedHashMap<String, RecentEvent>(MAX_RECENT_EVENTS, 0.75f, true)

        @Volatile
        private var instance: AppNotificationListenerService? = null

        /** Android can silently stop delivering notifications to a long-running listener, so reconnect now and then. */
        suspend fun reconnectIfDue(context: Context) {
            val settings = SettingsStore(context)
            val now = System.currentTimeMillis()
            if (instance != null && now - settings.lastRebindAt < REBIND_INTERVAL_MS) return
            settings.lastRebindAt = now
            runCatching { instance?.requestUnbind() }
            delay(1_000)
            runCatching {
                requestRebind(ComponentName(context, AppNotificationListenerService::class.java))
            }
        }
    }
}
