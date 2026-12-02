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

package com.rezwan.autocallscheduler.utils

import android.content.Context

object BatchUtils {
    private val SEPARATORS = Regex("[\\r\\n,;，；、]+")
    private val VALID = Regex("^\\+?[0-9*#]+$")
    private const val PREFS = "app_settings"
    private const val KEY_CC = "default_country_code"
    const val DEFAULT_CC = "86"

    /** 把文本拆成号码列表（换行/逗号/分号分隔）；号码内部的空格、- 和括号会被去掉 */
    fun parseNumbers(text: String): List<String> =
        text.split(SEPARATORS)
            .map { it.replace(Regex("[\\s\\-()（）]"), "") }
            .filter { it.isNotEmpty() }

    fun isValidNumber(number: String) = VALID.matches(number)

    fun isValidCountryCode(cc: String) = Regex("^[1-9][0-9]{0,3}$").matches(cc)

    fun getDefaultCountryCode(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CC, DEFAULT_CC) ?: DEFAULT_CC

    fun setDefaultCountryCode(context: Context, cc: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_CC, cc).apply()
    }

    /**
     * 按“默认国家区号”规范化号码：
     * - 已带 + 的保持不变；00 开头的国际前缀换成 +（如 00852… → +852…）
     * - * 或 # 开头（运营商/USSD 代码）、含 * # 的号码保持不变
     * - 6 位及以下的短号码（110、10086、95588 等）保持不变
     * - 区号为 86 时，400/800 开头的 10 位全国热线保持不变（只能境内拨打）
     * - 其余没有区号的号码：去掉开头的 0（如 010 区号），补上 +默认区号
     *   例：13800138000 → +8613800138000，01062345678 → +861062345678
     */
    fun normalize(number: String, defaultCc: String): String {
        val n = number.trim()
        if (n.isEmpty()) return n
        if (n.startsWith("+")) return n
        if (n.startsWith("00") && n.length > 4 && n.all { it.isDigit() }) return "+" + n.substring(2)
        if (n.any { it == '*' || it == '#' }) return n
        if (!n.all { it.isDigit() }) return n
        if (n.length <= 6) return n
        if (defaultCc == "86") {
            if (n.startsWith("86") && n.length == 13 && n[2] == '1') return "+" + n
            if ((n.startsWith("400") || n.startsWith("800")) && n.length == 10) return n
        }
        return "+" + defaultCc + n.trimStart('0')
    }
}
