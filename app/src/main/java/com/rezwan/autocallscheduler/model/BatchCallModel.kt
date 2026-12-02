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

package com.rezwan.autocallscheduler.model

/** 批量拨打的运行状态 / Run state of a batch-call job. */
data class BatchState(
    val running: Boolean,
    /** 总拨打次数，-1 表示无限 / total calls planned, -1 = unlimited */
    val total: Int,
    val done: Int,
    val currentNumber: String,
    /** 下一次拨打的时间 (System.currentTimeMillis)，0 表示没有下一次 */
    val nextAtMillis: Long,
    val message: String
)
