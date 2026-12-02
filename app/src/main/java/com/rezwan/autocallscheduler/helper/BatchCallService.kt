/*
 *       Copyright (c) 2020. RRsaikat
 *
 *       Licensed under the Apache License, Version 2.0 (the "License");
 *       you may not use this file except in compliance with the License.
 *       You may obtain a copy of the License at
 *
 *             http://www.apache.org/licenses/LICENSE-2.0
 *
 *       Unless required by applicable law or agreed to in writing,
 *       software distributed under the License is distributed on an "AS IS" BASIS,
 *       WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *       See the License for the specific language governing permissions and
 *       limitations under the License.
 */

package com.rezwan.autocallscheduler.helper

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.MutableLiveData
import com.rezwan.autocallscheduler.R
import com.rezwan.autocallscheduler.model.BatchState
import com.rezwan.autocallscheduler.ui.BatchCallActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 前台服务：按固定间隔依次拨打号码列表。
 * Foreground service that dials a list of numbers one by one at a fixed interval.
 *
 * 第 i 通电话在 start + i * interval 时拨出（不会因为通话时长而漂移）。
 */
class BatchCallService : Service() {

    companion object {
        const val ACTION_START = "com.rezwan.autocallscheduler.BATCH_START"
        const val ACTION_STOP = "com.rezwan.autocallscheduler.BATCH_STOP"
        const val EXTRA_NUMBERS = "numbers"
        const val EXTRA_INTERVAL_MS = "interval_ms"
        /** 循环轮数，0 = 无限 */
        const val EXTRA_ROUNDS = "rounds"
        /** 总运行时长上限（分钟），0 = 不限 */
        const val EXTRA_MAX_MINUTES = "max_minutes"
        /** 拨出后多少秒无人接听就自动挂断，0 = 不启用 */
        const val EXTRA_NOANSWER_SEC = "noanswer_sec"
        /** 对方接听后多少秒自动挂断，0 = 不启用 */
        const val EXTRA_ANSWERED_SEC = "answered_sec"

        private const val CHANNEL_ID = "batch_call"
        private const val NOTIFICATION_ID = 7001

        /** UI 观察此状态（主线程更新） */
        val state = MutableLiveData<BatchState>()

        @Volatile
        var isRunning = false
            private set

        fun start(
            context: Context, numbers: List<String>, intervalMs: Long,
            rounds: Int, maxMinutes: Int, noAnswerSec: Int, answeredSec: Int
        ) {
            val intent = Intent(context, BatchCallService::class.java).apply {
                action = ACTION_START
                putStringArrayListExtra(EXTRA_NUMBERS, ArrayList(numbers))
                putExtra(EXTRA_INTERVAL_MS, intervalMs)
                putExtra(EXTRA_ROUNDS, rounds)
                putExtra(EXTRA_MAX_MINUTES, maxMinutes)
                putExtra(EXTRA_NOANSWER_SEC, noAnswerSec)
                putExtra(EXTRA_ANSWERED_SEC, answeredSec)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, BatchCallService::class.java).apply {
                action = ACTION_STOP
            })
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null

    private var numbers: List<String> = emptyList()
    private var intervalMs = 60_000L
    private var total = -1 // -1 = unlimited
    private var noAnswerSec = 0
    private var answeredSec = 0
    private var eventNote = ""
    private var startElapsed = 0L
    private var deadlineElapsed = 0L // 0 = none
    private var idx = 0
    private var lastNumber = ""
    private var lastNextAt = 0L
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val tickRunnable = Runnable { tick() }
    private var lastCallElapsed = 0L
    // 最后一通电话：等看门狗结束（挂断/通话结束）再收工，最多多等一段时间
    private val finishRunnable = object : Runnable {
        override fun run() {
            val limit = (noAnswerSec + answeredSec) * 1000L + 60_000L
            if (CallWatchdog.armed && SystemClock.elapsedRealtime() - lastCallElapsed < limit) {
                handler.postDelayed(this, 1000)
            } else {
                finishJob(getString(R.string.batch_msg_done))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (isRunning) {
                    // 已有任务在运行，忽略新的请求
                    return START_NOT_STICKY
                }
                startJob(intent)
            }
            ACTION_STOP -> {
                if (isRunning) finishJob(getString(R.string.batch_msg_stopped))
                else stopSelf()
            }
            else -> if (!isRunning) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startJob(intent: Intent) {
        numbers = intent.getStringArrayListExtra(EXTRA_NUMBERS) ?: emptyList()
        intervalMs = intent.getLongExtra(EXTRA_INTERVAL_MS, 60_000L).coerceAtLeast(5_000L)
        val rounds = intent.getIntExtra(EXTRA_ROUNDS, 1)
        val maxMinutes = intent.getIntExtra(EXTRA_MAX_MINUTES, 0)
        noAnswerSec = intent.getIntExtra(EXTRA_NOANSWER_SEC, 0)
        answeredSec = intent.getIntExtra(EXTRA_ANSWERED_SEC, 0)
        CallWatchdog.eventListener = { msg ->
            eventNote = "；" + msg
            if (isRunning) publish(true, lastNumber, lastNextAt, "")
        }

        // 必须在 startForegroundService 之后尽快调用 startForeground
        startForeground(NOTIFICATION_ID, buildNotification(getString(R.string.batch_msg_starting)))

        if (numbers.isEmpty() || !hasPermission(Manifest.permission.CALL_PHONE)) {
            isRunning = false
            state.value = BatchState(false, 0, 0, "", 0, getString(R.string.batch_perm_required))
            stopForeground(true)
            stopSelf()
            return
        }

        total = if (rounds <= 0) -1 else numbers.size * rounds
        idx = 0
        startElapsed = SystemClock.elapsedRealtime()
        deadlineElapsed = if (maxMinutes > 0) startElapsed + maxMinutes * 60_000L else 0L
        isRunning = true

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoCallScheduler:batch").apply {
            setReferenceCounted(false)
            acquire()
        }
        tick()
    }

    private fun tick() {
        if (!isRunning) return
        val now = SystemClock.elapsedRealtime()
        if ((deadlineElapsed > 0 && now >= deadlineElapsed) || (total in 0..idx)) {
            finishJob(getString(R.string.batch_msg_done))
            return
        }

        val number = numbers[idx % numbers.size]
        lastNumber = number
        eventNote = ""
        val placed = dial(number)
        idx++
        val skippedNote = if (placed) "" else getString(R.string.batch_msg_skipped)

        // 计算下一通的时间点（相对起点，避免漂移）
        val nextElapsed = startElapsed + idx.toLong() * intervalMs
        val hasNext = (total < 0 || idx < total) &&
                (deadlineElapsed == 0L || nextElapsed < deadlineElapsed)

        if (hasNext) {
            val delay = (nextElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            handler.postDelayed(tickRunnable, delay)
            lastNextAt = System.currentTimeMillis() + delay
            publish(true, number, lastNextAt, skippedNote)
        } else {
            // 最后一通：等自动挂断后再结束
            lastNextAt = 0L
            lastCallElapsed = SystemClock.elapsedRealtime()
            handler.postDelayed(finishRunnable, if (placed && (noAnswerSec > 0 || answeredSec > 0)) 3000L else 0L)
            publish(true, number, 0L, skippedNote)
        }
    }

    /** 返回 false 表示这一通被跳过 */
    private fun dial(number: String): Boolean {
        return try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            if (tm.callState != TelephonyManager.CALL_STATE_IDLE) {
                // 上一通还没结束：能挂就挂，否则跳过，避免叠加成多方通话
                if (!CallWatchdog.hangUp(this)) return false
            }
            val uri = Uri.parse("tel:" + Uri.encode(number))
            if (Build.VERSION.SDK_INT >= 23) {
                (getSystemService(Context.TELECOM_SERVICE) as TelecomManager)
                    .placeCall(uri, Bundle())
            } else {
                startActivity(Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            CallWatchdog.start(this, noAnswerSec, answeredSec)
            true
        } catch (e: SecurityException) {
            e.printStackTrace()
            false
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun publish(running: Boolean, number: String, nextAt: Long, extra: String = "") {
        val totalText = if (total < 0) "∞" else total.toString()
        val next = if (nextAt > 0) getString(R.string.batch_msg_next, timeFmt.format(Date(nextAt))) else ""
        val msg = getString(R.string.batch_msg_progress, idx, totalText, number) + next + extra + eventNote
        state.value = BatchState(running, total, idx, number, nextAt, msg)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(NOTIFICATION_ID, buildNotification(msg))
    }

    private fun finishJob(message: String) {
        handler.removeCallbacksAndMessages(null)
        isRunning = false
        CallWatchdog.eventListener = null
        if (message == getString(R.string.batch_msg_stopped)) CallWatchdog.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        state.value = BatchState(false, total, idx, lastNumber, 0L, message)
        stopForeground(true)
        stopSelf()
    }

    private fun hasPermission(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun buildNotification(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, getString(R.string.batch_channel), NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, BatchCallActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, BatchCallService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(getString(R.string.batch_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.batch_stop), stop)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        wakeLock?.let { if (it.isHeld) it.release() }
        if (isRunning) {
            isRunning = false
            state.value = BatchState(false, total, idx, lastNumber, 0L, getString(R.string.batch_msg_stopped))
        }
        super.onDestroy()
    }
}
