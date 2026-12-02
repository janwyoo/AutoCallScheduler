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

import android.content.Intent
import android.text.InputFilter
import android.text.InputType
import android.view.Menu
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.rezwan.autocallscheduler.helper.CallWatchdog
import com.rezwan.autocallscheduler.utils.BatchUtils
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Observer
import com.androidisland.vita.VitaOwner
import com.androidisland.vita.vita
import com.rezwan.autocallscheduler.R
import com.rezwan.autocallscheduler.viewmodel.AppViewModel

abstract class BaseActivity :AppCompatActivity(){
    internal val viewModel by lazy {
        vita.with(VitaOwner.Multiple(this)).getViewModel<AppViewModel>()
    }

    /**
     * 自动挂断需要：①无障碍服务（用来读取通话界面判断是否接听）；②Android 9+ 的接听电话权限（由各界面请求）。
     * 未开启无障碍时弹窗引导用户去设置里打开。
     */
    fun ensureHangupReady(context: android.content.Context, onReady: () -> Unit) {
        if (CallWatchdog.isAccessibilityEnabled(context)) {
            onReady()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.a11y_dialog_title)
            .setMessage(R.string.a11y_dialog_msg)
            .setPositiveButton(R.string.a11y_open_settings) { _, _ ->
                startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showCountryCodeDialog() {
        val edt = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(4))
            setText(BatchUtils.getDefaultCountryCode(this@BaseActivity))
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.cc_label)
            .setMessage(R.string.cc_dialog_msg)
            .setView(edt)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val cc = edt.text.toString().trim().removePrefix("+")
                if (BatchUtils.isValidCountryCode(cc)) {
                    BatchUtils.setDefaultCountryCode(this, cc)
                    Toast.makeText(this, getString(R.string.cc_saved, cc), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.cc_invalid, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home ->{
                super.onBackPressed()
            }

            R.id.menu_batchCall -> {
                startActivity(Intent(this, BatchCallActivity::class.java))
            }

            R.id.menu_countryCode -> {
                showCountryCodeDialog()
            }

            R.id.menu_devInfo -> {
                startActivity(Intent(this, DevInfoActivity::class.java))
            }
        }

        return false
    }
}