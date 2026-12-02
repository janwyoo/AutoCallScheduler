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
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.rezwan.autocallscheduler.R

/**
 * 通话看门狗：拨出一通电话后，按两个条件自动挂断。
 *  1) 无人接听 N 秒：拨出后 N 秒内对方还没接听就挂断；
 *  2) 接通后 N 秒：对方接听后过 N 秒挂断。
 *
 * “对方是否接听”无法通过普通 Android API 得到（拨出的电话一拨号就是 OFFHOOK，
 * 接通时状态不变），所以这里借助 [CallStateAccessibilityService] 读取系统通话界面
 * （出现通话计时 00:01 等）来判断。挂断用 TelecomManager.endCall()（Android 9+，ANSWER_PHONE_CALLS）。
 */
object CallWatchdog {
    private val handler = Handler(Looper.getMainLooper())
    private var ctx: Context? = null
    private var noAnswerSec = 0
    private var afterAnswerSec = 0
    private var startElapsed = 0L
    private var seenActive = false
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    var armed = false
        private set
    @Volatile
    var answered = false
        private set
    /** 已经在通话期间看到过系统通话界面（说明检测可用） */
    @Volatile
    var uiSeen = false
        private set

    /** 把事件（已接听、已挂断…）通知给界面/服务，在主线程回调 */
    var eventListener: ((String) -> Unit)? = null

    private val noAnswerRunnable = Runnable {
        if (!armed || answered) return@Runnable
        if (!uiSeen) {
            emit(R.string.wd_cannot_detect)
            return@Runnable
        }
        if (hangUp(ctx)) emit(R.string.wd_hangup_noanswer, noAnswerSec) else emit(R.string.wd_hangup_failed)
    }

    private val afterAnswerRunnable = Runnable {
        if (!armed) return@Runnable
        if (hangUp(ctx)) emit(R.string.wd_hangup_answered, afterAnswerSec) else emit(R.string.wd_hangup_failed)
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!armed) return
            val c = ctx ?: return
            val state = try {
                (c.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).callState
            } catch (e: Exception) {
                TelephonyManager.CALL_STATE_OFFHOOK
            }
            val elapsed = SystemClock.elapsedRealtime() - startElapsed
            if (state != TelephonyManager.CALL_STATE_IDLE) seenActive = true
            else if (seenActive || elapsed > 10_000L) {
                cancel() // 通话已结束
                return
            }
            handler.postDelayed(this, 1000)
        }
    }

    private val maxRunnable = Runnable { cancel() }

    /** 在刚拨出电话后调用；两个参数都为 0 时什么也不做 */
    fun start(context: Context, noAnswerSeconds: Int, afterAnswerSeconds: Int) {
        cancel()
        if (noAnswerSeconds <= 0 && afterAnswerSeconds <= 0) return
        ctx = context.applicationContext
        noAnswerSec = noAnswerSeconds
        afterAnswerSec = afterAnswerSeconds
        answered = false
        uiSeen = false
        seenActive = false
        startElapsed = SystemClock.elapsedRealtime()
        armed = true
        val total = (noAnswerSec + afterAnswerSec) * 1000L + 10 * 60_000L
        try {
            val pm = ctx!!.getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoCallScheduler:watchdog")
                .apply { acquire(total) }
        } catch (e: Exception) {
        }
        if (noAnswerSec > 0) handler.postDelayed(noAnswerRunnable, noAnswerSec * 1000L)
        handler.postDelayed(pollRunnable, 1000)
        handler.postDelayed(maxRunnable, total)
    }

    fun cancel() {
        handler.removeCallbacks(noAnswerRunnable)
        handler.removeCallbacks(afterAnswerRunnable)
        handler.removeCallbacks(pollRunnable)
        handler.removeCallbacks(maxRunnable)
        armed = false
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
        }
        wakeLock = null
    }

    /** 无障碍服务在通话界面里看到了通话计时 → 对方已接听 */
    fun onAnswered() {
        if (!armed || answered) return
        answered = true
        handler.removeCallbacks(noAnswerRunnable)
        emit(R.string.wd_answered)
        if (afterAnswerSec > 0) handler.postDelayed(afterAnswerRunnable, afterAnswerSec * 1000L)
    }

    fun onUiSeen() {
        if (armed) uiSeen = true
    }

    private fun emit(resId: Int, vararg args: Any) {
        val c = ctx ?: return
        eventListener?.invoke(c.getString(resId, *args))
    }

    fun canHangUp(context: Context?) = context != null && Build.VERSION.SDK_INT >= 28 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ANSWER_PHONE_CALLS
            ) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    fun hangUp(context: Context?): Boolean {
        if (context == null || !canHangUp(context)) return false
        return try {
            (context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).endCall()
        } catch (e: SecurityException) {
            false
        }
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        return try {
            val on = Settings.Secure.getInt(
                context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0
            ) == 1
            if (!on) return false
            val me = ComponentName(context, CallStateAccessibilityService::class.java)
            val list = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            list.split(':').any {
                ComponentName.unflattenFromString(it) == me
            }
        } catch (e: Exception) {
            false
        }
    }
}
