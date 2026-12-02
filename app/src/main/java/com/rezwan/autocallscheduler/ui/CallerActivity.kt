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

package com.rezwan.autocallscheduler.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.View
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import com.rezwan.autocallscheduler.R
import com.rezwan.autocallscheduler.callbacks.TimerTaskListener
import com.rezwan.autocallscheduler.constants.const
import com.rezwan.autocallscheduler.ext.error
import com.rezwan.autocallscheduler.ext.info
import com.rezwan.autocallscheduler.helper.CallWatchdog
import com.rezwan.autocallscheduler.helper.RTimer
import com.rezwan.autocallscheduler.utils.BatchUtils
import com.rezwan.autocallscheduler.utils.StringUtils
import com.rezwan.autocallscheduler.viewmodel.AppViewModel
import kotlinx.android.synthetic.main.activity_main.*
import java.text.SimpleDateFormat
import java.util.*


class CallerActivity : BaseActivity(), TimerTaskListener {
    private val CALL_PHONE = Manifest.permission.CALL_PHONE
    private val HANGUP_PERMISSION_REQUEST_CODE = 124

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        initListeners()
        setupObservers()
    }

    /* override fun onResume() {
         super.onResume()
         checkPermission(CALL_PHONE)
     }*/

    private fun initListeners() {
        loadHangupPrefs()
        btnConfirm.setOnClickListener {
            edtNumber.text?.let { input ->
                if (input.isNotEmpty()) {
                    saveHangupPrefs()
                    ensureHangupIfNeeded { startActivity(Intent(this, ScheduleActivity::class.java)) }
                }
                else Toast.makeText(
                    applicationContext,
                    getString(R.string.toast_enter_number),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        btnCall.setOnClickListener {
            edtNumber.text?.let { input ->
                if (input.isNotEmpty()) {
                    saveHangupPrefs()
                    ensureHangupIfNeeded { startAutoCall() }
                } else Toast.makeText(
                    applicationContext,
                    getString(R.string.toast_enter_number),
                    Toast.LENGTH_SHORT
                ).show()

            }
        }
        btnClear.setOnClickListener {
            editText2.text?.clear()
            edtNumber.text?.clear()
            editText4.text?.clear()
        }
    }

    private fun hangupAnswered() = edtSingleHangupAnswered.text.toString().toIntOrNull() ?: 0
    private fun hangupNoAnswer() = edtSingleHangupNoAnswer.text.toString().toIntOrNull() ?: 0

    private fun saveHangupPrefs() {
        getSharedPreferences("single_call_prefs", MODE_PRIVATE).edit()
            .putString("answered", edtSingleHangupAnswered.text.toString())
            .putString("noanswer", edtSingleHangupNoAnswer.text.toString())
            .apply()
    }

    private fun loadHangupPrefs() {
        val sp = getSharedPreferences("single_call_prefs", MODE_PRIVATE)
        sp.getString("answered", null)?.let { edtSingleHangupAnswered.setText(it) }
        sp.getString("noanswer", null)?.let { edtSingleHangupNoAnswer.setText(it) }
    }

    /** 设置了自动挂断时，先确认已开启无障碍并拿到“接听电话”权限，再继续 */
    private fun ensureHangupIfNeeded(next: () -> Unit) {
        if (hangupAnswered() <= 0 && hangupNoAnswer() <= 0) return next()
        if (Build.VERSION.SDK_INT >= 28 && !CallWatchdog.canHangUp(this)) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.ANSWER_PHONE_CALLS), HANGUP_PERMISSION_REQUEST_CODE
            )
            Toast.makeText(this, R.string.hangup_perm_retry, Toast.LENGTH_LONG).show()
            return
        }
        ensureHangupReady(this) { next() }
    }

    @SuppressLint("SimpleDateFormat")
    private fun setupObservers() {
        viewModel.permissionObservable.observe(this, Observer {
            when (it) {
                is AppViewModel.AppPermissions.NO_PERMISSION_REQUIRED -> {
                    directPhoneCall()
                }
                is AppViewModel.AppPermissions.GRANTED -> {
                    directPhoneCall()
                }
                is AppViewModel.AppPermissions.NOT_GRANTED -> {
                    Toast.makeText(this, getString(R.string.batch_perm_required), Toast.LENGTH_SHORT).show()
                }
                is AppViewModel.AppPermissions.SHOW_RATIONALE -> {
                }
            }
        })

        viewModel.observeScheduler(this, Observer {
            with(it) {
                try {
                    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm aa")
                    val date1 = Date()
                    val date2 = sdf.parse("$year-$month-$day $hour:$min $format")
                    error(this, "date1 $date1    ,    date2 $date2")

                    if (date1.compareTo(date2) > 0) {
                        info("app", "Date1 is after Date2");
                        startAutoCall()
                    } else if (date1.compareTo(date2) < 0) {
                        info("app", "Date1 is before Date2");
                        val duration: Long = date2.getTime() - date1.getTime()
                        startTimerDurtionCall(duration)
                        btnConfirm.visibility = View.INVISIBLE
                    } else if (date1.compareTo(date2) == 0) {
                        info("app", "Date1 is equal to Date2");
                        startAutoCall()
                    }

                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        })
    }

    private fun startAutoCall() {
        if (Build.VERSION.SDK_INT < 23) {
            viewModel.permissionObservable.value =
                AppViewModel.AppPermissions.NO_PERMISSION_REQUIRED()
        } else {
            checkPermission(CALL_PHONE)
        }
    }

    private fun startTimerDurtionCall(duration:Long){
        RTimer(duration, 1000).apply {
            start()
            setListener(this@CallerActivity)
        }
    }

    @SuppressLint("MissingPermission")
    private fun directPhoneCall() {
        val phoneNo = getPhoneNoFromFields()
        startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(phoneNo))))
        CallWatchdog.eventListener = { msg -> Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show() }
        CallWatchdog.start(applicationContext, hangupNoAnswer(), hangupAnswered())
    }

    /** 前缀/后缀都为空时，按“默认国家区号”规范化号码（如 13800138000 → +8613800138000） */
    private fun getPhoneNoFromFields(): String {
        val prefix = editText2.text.toString()
        val suffix = editText4.text.toString()
        var number = edtNumber.text.toString().replace(Regex("[\\s\\-()（）]"), "")
        if (prefix.isEmpty() && suffix.isEmpty()) {
            number = BatchUtils.normalize(number, BatchUtils.getDefaultCountryCode(this))
        }
        return prefix + number + suffix
    }

    fun checkPermission(permission: String) {
        if (hasPermission(permission)) {
            viewModel.permissionObservable.value = AppViewModel.AppPermissions.GRANTED()
        } else {
            requestPermission(permission)
        }
    }

    fun requestPermission(permission: String) {
        val PERMISSIONS_STORAGE = arrayOf<String>(permission)
        ActivityCompat.requestPermissions(
            this, PERMISSIONS_STORAGE,
            const.ESSENTIAL_PERMISSIONS_REQUEST_CODE
        )
    }

    fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            permission
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun checkPermissionsRequestResult(
        requestCode: Int,
        grantResults: IntArray
    ): AppViewModel.AppPermissions {
        return when {
            requestCode != const.ESSENTIAL_PERMISSIONS_REQUEST_CODE -> AppViewModel.AppPermissions.NOT_GRANTED()
            grantResults.none { it == PackageManager.PERMISSION_DENIED } -> AppViewModel.AppPermissions.GRANTED()
            ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
                    || ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.CAMERA
            ) -> AppViewModel.AppPermissions.SHOW_RATIONALE()
            else -> AppViewModel.AppPermissions.NOT_GRANTED()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.call_menu, menu)
        return true
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        checkPermissionsRequestResult(requestCode, grantResults)
    }

    override fun onTimerFinished() {
        btnConfirm.visibility = View.VISIBLE
        tvTimer.text = "0:00"
        startAutoCall()
    }

    override fun onTimerTicked(remainingTime: String) {
        runOnUiThread {
            tvTimer.text = StringUtils.timeStringToSpan(this, remainingTime)
        }
    }
}
