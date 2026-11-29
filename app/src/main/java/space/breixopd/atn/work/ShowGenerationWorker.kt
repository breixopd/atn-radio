package space.breixopd.atn.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import space.breixopd.atn.MainActivity
import space.breixopd.atn.R
import space.breixopd.atn.data.SettingsRepository
import space.breixopd.atn.net.OpenAiException
import space.breixopd.atn.show.GenerationSetupException
import space.breixopd.atn.show.ShowGenerator

class ShowGenerationWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        ensureChannel(context)
        try {
            setForeground(foregroundInfo("Writing a fresh episode…"))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalStateException) {
            return retryWithinDailyLimit()
        }

        val settings = SettingsRepository(context).snapshot()
        if (!settings.autoGenerate) return Result.success()
        if (!settings.hasOpenAiKey) {
            notify(context, "ATN needs a key", "Add an OpenAI API key in Settings to generate shows.")
            return Result.failure()
        }

        return try {
            ShowGenerator(context).generateDaily(settings)?.let { show ->
                notify(context, "New ATN episode ready", show.meta.title)
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: GenerationSetupException) {
            notify(context, "ATN needs setup", error.message.orEmpty())
            Result.failure()
        } catch (error: OpenAiException) {
            notify(
                context,
                "ATN generation failed",
                error.message ?: "The show could not be generated.",
            )
            if (error.code in 400..499 && error.code != 429) Result.failure() else retryWithinDailyLimit()
        } catch (error: Exception) {
            notify(
                context,
                "ATN generation failed",
                error.message ?: "The show could not be generated.",
            )
            retryWithinDailyLimit()
        }
    }

    // A failed render may already have paid for a script. Leave the next daily run
    // available without repeatedly regenerating the same slot until the error clears.
    private fun retryWithinDailyLimit(): Result =
        if (runAttemptCount == 0) Result.retry() else Result.failure()

    private fun foregroundInfo(text: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_atn)
            .setContentTitle("ATN Radio")
            .setContentText(text)
            .setContentIntent(contentIntent())
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun notify(context: Context, title: String, body: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_atn)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(contentIntent())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID + 1, notification)
        }
    }

    private fun contentIntent(): PendingIntent? = runCatching {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }.getOrNull()

    private fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Show generation",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Background ATN episode generation"
        }
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "atn_generation"
        const val NOTIFICATION_ID = 4101
    }
}
