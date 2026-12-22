package uk.tomlowndes.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * A running or paused Focus session, kept in preferences so the screen and the notification agree after the app
 * is closed. [endAt] is set while running; [remainingMs] while paused. [raw]/[path] point at the task, if any.
 */
data class FocusState(
    val task: String, val raw: String?, val path: String?, val totalMs: Long, val startedAt: Long,
    val endAt: Long?, val remainingMs: Long
) {
    fun remaining(now: Long = System.currentTimeMillis()) = if (endAt != null) (endAt - now).coerceAtLeast(0) else remainingMs
    val running get() = endAt != null
    fun elapsedMinutes(now: Long = System.currentTimeMillis()) = (((totalMs - remaining(now)) + 30_000) / 60_000).toInt().coerceAtLeast(1)
}

object Focus {
    /** A break is a timer too, but it isn't logged as focus and there's nothing to tick. */
    const val BREAK = "Break"
    const val BREAK_MIN = 10
    fun isBreak(s: FocusState) = s.raw == null && s.task == BREAK

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("focus", Context.MODE_PRIVATE)

    fun state(ctx: Context): FocusState? = p(ctx).run {
        val task = getString("task", null) ?: return null
        FocusState(
            task, getString("raw", null), getString("path", null), getLong("total", 0), getLong("started", 0),
            getLong("end", 0).takeIf { it > 0 }, getLong("remaining", 0)
        )
    }

    private fun save(ctx: Context, s: FocusState?) = p(ctx).edit().apply {
        if (s == null) clear() else {
            putString("task", s.task).putString("raw", s.raw).putString("path", s.path)
            putLong("total", s.totalMs).putLong("started", s.startedAt)
            putLong("end", s.endAt ?: 0).putLong("remaining", s.remainingMs)
        }
    }.apply()

    fun start(ctx: Context, task: String, raw: String?, path: String?, minutes: Int) {
        val now = System.currentTimeMillis()
        val total = minutes * 60_000L
        save(ctx, FocusState(task, raw, path, total, now, now + total, total))
        kick(ctx)
    }

    fun pause(ctx: Context) {
        val s = state(ctx) ?: return
        if (!s.running) return
        save(ctx, s.copy(endAt = null, remainingMs = s.remaining()))
        kick(ctx)
    }

    fun resume(ctx: Context) {
        val s = state(ctx) ?: return
        if (s.running) return
        save(ctx, s.copy(endAt = System.currentTimeMillis() + s.remainingMs))
        kick(ctx)
    }

    /** Adds [minutes] to the session, running or paused (the lock-screen +5 min). */
    fun extend(ctx: Context, minutes: Int) {
        val s = state(ctx) ?: return
        val add = minutes * 60_000L
        save(ctx, s.copy(totalMs = s.totalMs + add, endAt = s.endAt?.plus(add), remainingMs = s.remainingMs + add))
        kick(ctx)
    }

    /** Ends the session and returns it, for logging. */
    fun stop(ctx: Context): FocusState? {
        val s = state(ctx)
        save(ctx, null)
        ctx.stopService(Intent(ctx, FocusService::class.java))
        HeadsAlarms.changed(ctx)
        return s
    }

    private fun kick(ctx: Context) {
        ContextCompat.startForegroundService(ctx, Intent(ctx, FocusService::class.java))
        // Heads Up re-plans its Focus-ending buzzes whenever the timer starts, pauses or changes.
        HeadsAlarms.changed(ctx)
    }
}

/** Keeps the Focus countdown in a notification and says when time is up. */
class FocusService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val done = Runnable { timeUp() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_MORE -> { Focus.extend(this, 5); return START_STICKY }
            ACTION_DONE -> { finishFromLockScreen(); return START_NOT_STICKY }
        }
        val s = Focus.state(this) ?: run { stopSelf(); return START_NOT_STICKY }
        channels()
        ServiceCompat.startForeground(this, ONGOING_ID, ongoing(s), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        handler.removeCallbacks(done)
        if (s.running) handler.postDelayed(done, s.remaining())
        handler.removeCallbacks(tick)
        if (s.running) handler.postDelayed(tick, TICK_MS)
        return START_STICKY
    }

    /** Refreshes the progress bar while the timer runs. */
    private val tick: Runnable = object : Runnable {
        override fun run() {
            val s = Focus.state(this@FocusService) ?: return
            if (!s.running) return
            getSystemService(NotificationManager::class.java).notify(ONGOING_ID, ongoing(s))
            handler.postDelayed(this, TICK_MS)
        }
    }

    /**
     * Done on the lock screen: logs the session, ticks the task it was for, and clears the timer, all without
     * opening the app.
     */
    private fun finishFromLockScreen() {
        val s = Focus.stop(this)
        handler.removeCallbacks(done); handler.removeCallbacks(tick)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        val prefs = AppPrefs(this)
        val uri = prefs.vault
        if (s != null && uri != null && !Focus.isBreak(s)) Thread {
            runCatching {
                val started = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(s.startedAt), java.time.ZoneId.systemDefault())
                FlightNotes.logFocus(appVault(applicationContext, uri), FocusSession(started.withSecond(0).withNano(0), s.task, s.elapsedMinutes()))
                if (s.raw != null && s.path != null) {
                    VaultWriter(applicationContext, uri).completeTask(TaskItem(s.raw, s.task, TaskRules.due(s.raw), TaskRules.recurrence(s.raw), s.path), prefs.recurring)
                }
            }
        }.start()
        stopSelf()
    }

    private fun action(name: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, FocusService::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    override fun onDestroy() {
        handler.removeCallbacks(done)
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 30, Intent(this, MainActivity::class.java).putExtra("tab", "FOCUS")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /**
     * The ongoing notification (build-queue O3): shows on the lock screen with a progress bar, the time left, and
     * +5 min and Done (which ticks the task), so you don't have to unlock to keep going.
     */
    private fun ongoing(s: FocusState): Notification = NotificationCompat.Builder(this, ONGOING)
        .setSmallIcon(R.drawable.ic_notify)
        .setContentTitle(s.task)
        .setSubText(if (Focus.isBreak(s)) "Flight Deck" else "Focus · Flight Deck")
        .setContentText(if (s.running) "of ${s.totalMs / 60_000} min" else "Paused · ${s.remaining() / 60_000} min left")
        .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
        .setProgress(1000, (((s.totalMs - s.remaining()).toDouble() / s.totalMs.coerceAtLeast(1)) * 1000).toInt().coerceIn(0, 1000), false)
        .addAction(0, "+5 min", action(ACTION_MORE, 31))
        .addAction(0, if (s.raw != null) "Done ✓" else "Done", action(ACTION_DONE, 32))
        .setContentIntent(openApp())
        .apply {
            if (s.running) setUsesChronometer(true).setChronometerCountDown(true).setWhen(s.endAt!!).setShowWhen(true)
        }
        .build()

    private fun timeUp() {
        val s = Focus.state(this) ?: return
        val nm = getSystemService(NotificationManager::class.java)
        if (Reminders.canNotify(this)) nm.notify(
            DONE_ID, NotificationCompat.Builder(this, DONE)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(if (Focus.isBreak(s)) "Break's over" else "Time's up")
                .setContentText(if (Focus.isBreak(s)) "Tap for what's next" else s.task)
                .setAutoCancel(true)
                .setContentIntent(openApp())
                .build()
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun channels() {
        val nm = getSystemService(NotificationManager::class.java)
        // Low-importance ("silent") notifications are hidden on many lock screens, so the timer uses a default
        // channel with no sound or vibration. The old low channel is removed.
        nm.deleteNotificationChannel(OLD_ONGOING)
        nm.createNotificationChannel(NotificationChannel(ONGOING, "Focus timer", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null); enableVibration(false); setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(DONE, "Focus finished", NotificationManager.IMPORTANCE_HIGH))
    }

    private companion object {
        const val OLD_ONGOING = "focus"
        const val ONGOING = "focus_timer"
        const val DONE = "focus_done"
        const val ONGOING_ID = 41
        const val DONE_ID = 42
        const val ACTION_MORE = "uk.tomlowndes.capture.FOCUS_MORE"
        const val ACTION_DONE = "uk.tomlowndes.capture.FOCUS_DONE"
        const val TICK_MS = 30_000L
    }
}
