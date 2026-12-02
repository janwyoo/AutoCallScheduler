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
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import com.rezwan.autocallscheduler.R
import com.rezwan.autocallscheduler.helper.BatchCallService
import com.rezwan.autocallscheduler.model.BatchState
import com.rezwan.autocallscheduler.utils.BatchUtils
import com.rezwan.autocallscheduler.utils.TimeUtils
import kotlinx.android.synthetic.main.activity_batch_call.*
import java.io.BufferedReader
import java.io.InputStreamReader

/** 批量定时拨打：输入多个号码 + 间隔分钟 + 可选轮数/时长上限，依次拨打。 */
class BatchCallActivity : BaseActivity() {
    private val REQ_PERM = 321
    private val REQ_IMPORT = 322
    private val PREFS = "batch_call_prefs"

    private val ui = Handler(Looper.getMainLooper())
    private var nextAt = 0L
    private val countdownRunnable = object : Runnable {
        override fun run() {
            val left = nextAt - System.currentTimeMillis()
            tvBatchCountdown.text = if (BatchCallService.isRunning && nextAt > 0 && left > 0)
                getString(R.string.batch_countdown, TimeUtils.stringForRemainingTime(left)) else ""
            ui.postDelayed(this, 500)
        }
    }

    // 权限通过后要继续启动的参数
    private var pending: Params? = null

    private class Params(
        val numbers: List<String>, val intervalMs: Long, val rounds: Int,
        val maxMinutes: Int, val noAnswerSec: Int, val answeredSec: Int
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_batch_call)
        supportActionBar?.apply {
            title = getString(R.string.batch_title)
            setDisplayHomeAsUpEnabled(true)
        }
        loadPrefs()
        edtCountryCode.setText(BatchUtils.getDefaultCountryCode(this))
        initListeners()
        BatchCallService.state.observe(this, Observer { render(it) })
        if (BatchCallService.state.value == null) setRunningUi(BatchCallService.isRunning)
        ui.post(countdownRunnable)
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun initListeners() {
        edtBatchNumbers.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                tvCount.text = getString(
                    R.string.batch_count, BatchUtils.parseNumbers(s?.toString() ?: "").size
                )
            }

            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        })
        btnBatchClear.setOnClickListener { edtBatchNumbers.text?.clear() }
        btnImport.setOnClickListener {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(i, REQ_IMPORT)
        }
        btnBatchStart.setOnClickListener { onStartClicked() }
        btnBatchStop.setOnClickListener { BatchCallService.stop(this) }
    }

    private fun onStartClicked() {
        val rawNumbers = BatchUtils.parseNumbers(edtBatchNumbers.text.toString())
        if (rawNumbers.isEmpty()) return toast(getString(R.string.batch_err_no_number))
        val cc = edtCountryCode.text.toString().trim().removePrefix("+")
        if (!BatchUtils.isValidCountryCode(cc)) return toast(getString(R.string.cc_invalid))
        val bad = rawNumbers.filterNot { BatchUtils.isValidNumber(it) }
        if (bad.isNotEmpty()) {
            return toast(getString(R.string.batch_err_invalid, bad.take(3).joinToString(", ")))
        }
        val numbers = rawNumbers.map { BatchUtils.normalize(it, cc) }
        val minutes = edtInterval.text.toString().toDoubleOrNull() ?: 0.0
        if (minutes < 0.1) return toast(getString(R.string.batch_err_interval))
        val intervalMs = (minutes * 60_000).toLong()
        val rounds = edtRounds.text.toString().toIntOrNull() ?: 1
        val maxMinutes = edtMaxMinutes.text.toString().toIntOrNull() ?: 0
        val answeredSec = edtHangupAnswered.text.toString().toIntOrNull() ?: 0
        val noAnswerSec = edtHangupNoAnswer.text.toString().toIntOrNull() ?: 0
        if ((answeredSec > 0 && answeredSec * 1000L >= intervalMs) ||
            (noAnswerSec > 0 && noAnswerSec * 1000L >= intervalMs)
        ) {
            return toast(getString(R.string.batch_err_hangup_range))
        }

        val params = Params(numbers, intervalMs, rounds, maxMinutes, noAnswerSec, answeredSec)
        val totalText = if (rounds <= 0) getString(R.string.batch_unlimited)
        else (numbers.size * rounds).toString()
        AlertDialog.Builder(this)
            .setTitle(R.string.batch_confirm_title)
            .setMessage(
                getString(
                    R.string.batch_confirm_msg, numbers.size,
                    edtInterval.text.toString(), totalText
                ) + "\n\n" + getString(R.string.batch_confirm_example, rawNumbers[0], numbers[0])
            )
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (params.noAnswerSec > 0 || params.answeredSec > 0) {
                    ensureHangupReady(this) { ensurePermissionThenStart(params) }
                } else ensurePermissionThenStart(params)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun neededPermissions(p: Params): List<String> {
        val list = ArrayList<String>()
        list.add(Manifest.permission.CALL_PHONE)
        if ((p.noAnswerSec > 0 || p.answeredSec > 0) && Build.VERSION.SDK_INT >= 28) {
            list.add(Manifest.permission.ANSWER_PHONE_CALLS)
        }
        return list
    }

    private fun ensurePermissionThenStart(p: Params) {
        val missing = neededPermissions(p).filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty() || Build.VERSION.SDK_INT < 23) {
            doStart(p)
        } else {
            pending = p
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQ_PERM)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERM) return
        val p = pending
        pending = null
        val callGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        if (p != null && callGranted) doStart(p)
        else toast(getString(R.string.batch_perm_required))
    }

    private fun doStart(p: Params) {
        savePrefs()
        BatchUtils.setDefaultCountryCode(this, edtCountryCode.text.toString().trim().removePrefix("+"))
        BatchCallService.start(this, p.numbers, p.intervalMs, p.rounds, p.maxMinutes, p.noAnswerSec, p.answeredSec)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val text = contentResolver.openInputStream(uri)?.use { ins ->
                    BufferedReader(InputStreamReader(ins, "UTF-8")).readText()
                } ?: ""
                val cur = edtBatchNumbers.text.toString()
                val merged = if (cur.isBlank()) text.trim() else cur.trimEnd() + "\n" + text.trim()
                edtBatchNumbers.setText(merged)
            } catch (e: Exception) {
                e.printStackTrace()
                toast(getString(R.string.batch_import_failed))
            }
        }
    }

    private fun render(s: BatchState?) {
        if (s == null) return
        nextAt = s.nextAtMillis
        tvBatchStatus.text = s.message
        setRunningUi(s.running)
    }

    private fun setRunningUi(running: Boolean) {
        btnBatchStart.isEnabled = !running
        btnBatchStop.isEnabled = running
        edtBatchNumbers.isEnabled = !running
        edtInterval.isEnabled = !running
        edtCountryCode.isEnabled = !running
        edtRounds.isEnabled = !running
        edtMaxMinutes.isEnabled = !running
        edtHangupAnswered.isEnabled = !running
        edtHangupNoAnswer.isEnabled = !running
        btnImport.isEnabled = !running
        btnBatchClear.isEnabled = !running
    }

    private fun savePrefs() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("numbers", edtBatchNumbers.text.toString())
            .putString("interval", edtInterval.text.toString())
            .putString("rounds", edtRounds.text.toString())
            .putString("max", edtMaxMinutes.text.toString())
            .putString("hangup_answered", edtHangupAnswered.text.toString())
            .putString("hangup_noanswer", edtHangupNoAnswer.text.toString())
            .apply()
    }

    private fun loadPrefs() {
        val sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        sp.getString("numbers", null)?.let { edtBatchNumbers.setText(it) }
        sp.getString("interval", null)?.let { edtInterval.setText(it) }
        sp.getString("rounds", null)?.let { edtRounds.setText(it) }
        sp.getString("max", null)?.let { edtMaxMinutes.setText(it) }
        sp.getString("hangup_answered", null)?.let { edtHangupAnswered.setText(it) }
        sp.getString("hangup_noanswer", null)?.let { edtHangupNoAnswer.setText(it) }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
