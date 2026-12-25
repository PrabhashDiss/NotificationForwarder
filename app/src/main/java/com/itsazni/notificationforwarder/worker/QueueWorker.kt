package com.itsazni.notificationforwarder.worker

import android.content.Context
import android.provider.Settings
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.itsazni.notificationforwarder.data.NotificationRepository
import com.itsazni.notificationforwarder.network.WebhookClient
import com.itsazni.notificationforwarder.settings.AuthMode
import com.itsazni.notificationforwarder.settings.SettingsStore
import com.itsazni.notificationforwarder.service.AppNotificationListenerService
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class QueueWorker(
    appContext: Context,
    workerParameters: WorkerParameters
) : CoroutineWorker(appContext, workerParameters) {

    private val repository = NotificationRepository(appContext)
    private val settings = SettingsStore(appContext)
    private val webhookClient = WebhookClient()

    override suspend fun doWork(): Result {
        AppNotificationListenerService.reconnectIfDue(applicationContext)
        return sendLock.withLock { sendPending() }
    }

    private suspend fun sendPending(): Result {
        repository.cleanUp()
        val config = settings.readAll()
        if (!config.forwardingEnabled || config.webhookUrl.isBlank()) {
            return Result.success()
        }

        val items = repository.getPending(config.batchSize)
        if (items.isEmpty()) {
            return Result.success()
        }

        val deviceId = Settings.Secure.getString(
            applicationContext.contentResolver,
            Settings.Secure.ANDROID_ID
        ) ?: "unknown-device"

        val headers = buildHeaders(config.authMode, config.bearerToken, settings.parseHeaders())
        val queryParams = settings.parseQueryParams()

        for (item in items) {
            repository.markSending(listOf(item.id))
            val result = webhookClient.send(
                url = config.webhookUrl,
                method = config.webhookMethod,
                headers = headers,
                queryParams = queryParams,
                payloadTemplate = config.payloadTemplateRaw,
                item = item,
                deviceId = deviceId
            )
            if (result.success) {
                repository.markSent(item.id)
            } else {
                val attempt = item.attemptCount + 1
                repository.markFailure(
                    id = item.id,
                    attemptCount = attempt,
                    // The receiver may be off overnight, so keep trying for a day.
                    failed = result.isPermanentFailure || System.currentTimeMillis() - item.createdAt > MAX_AGE_MS,
                    lastError = result.message
                )
                // The receiver is unreachable. The next notification or the periodic run tries again.
                if (!result.isPermanentFailure) return Result.success()
            }
        }

        if (items.size == config.batchSize) WorkerScheduler.enqueueImmediate(applicationContext)
        return Result.success()
    }

    private fun buildHeaders(
        authMode: AuthMode,
        bearerToken: String,
        customHeaders: Map<String, String>
    ): Map<String, String> {
        val finalHeaders = linkedMapOf("Content-Type" to "application/json")
        if (authMode == AuthMode.BEARER && bearerToken.isNotBlank()) {
            finalHeaders["Authorization"] = "Bearer $bearerToken"
        }
        finalHeaders.putAll(customHeaders)
        return finalHeaders
    }

    companion object {
        private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
        private val sendLock = Mutex()
    }
}
