<h1 align="center">AutoCallScheduler（定时自动拨号）· 修改版</h1>

> **声明 / Disclaimer**：本软件仅供学习与测试使用，请勿用于骚扰他人、垃圾电话或任何违法用途。因使用本软件产生的话费及一切后果由使用者自行承担。
> This app is for learning and testing only. Do not use it for harassment, spam calls or anything illegal. You are solely responsible for call charges and any consequences.

**Modified version** of [rrsaikat/AutoCallScheduler](https://github.com/rrsaikat/AutoCallScheduler) (Apache-2.0, Copyright (c) 2020 RRsaikat). 本项目是在原作者开源项目基础上的修改版，非原作者发布，原作者不对本修改版负责。

Maintained by [@janwyoo](https://github.com/janwyoo) · Repo: https://github.com/janwyoo/AutoCallScheduler

## What's new / 新增功能
- 批量定时拨打：多个号码（粘贴或导入 txt/csv），每隔 N 分钟依次拨一个，可设循环轮数、最长运行时间；前台服务运行，可随时停止。
- 默认国家区号（默认 +86）：没写区号的号码自动补区号，已带 +/00 区号的保持不变；设置同时作用于单次拨打。
- 自动挂断：「接通后 N 秒挂断」和「无人接听 N 秒挂断」（Android 9+，需“接听电话”权限；判断是否接听依赖无障碍服务读取系统通话界面）。
- 全部界面简体中文；关于页增加免责声明与开源致谢。
- 依赖更新：原项目的 jcenter 依赖已失效，改用 vita 1.0.0（Maven Central）和 html-textview 3.6（JitPack）。

## Build / 构建
JDK 11 + Android SDK 29 (build-tools 29.0.3)：

    ./gradlew assembleDebug

APK 输出在 `app/build/outputs/apk/debug/`。请自行签名发布；debug 签名与原作者的 release 签名不同，已安装原版需先卸载。

---

# Batch scheduled calling (批量定时拨打)
Open the **Batch Call / 批量拨打** item in the top bar of the main screen:
- Numbers without a country code get the default country code (default +86, editable on this screen and in the main-screen menu); numbers with +/00 codes are kept.
- Enter many numbers (one per line, or separated by comma / semicolon), or import a txt/csv file.
- Set the interval in minutes (decimals allowed), the number of rounds (0 = repeat forever), an optional max run time in minutes, and two optional auto hang-up options in seconds: hang up N s after the call is answered, and hang up if nobody answers within N s (Android 9+; needs the accessibility service to detect answering).
- Tap Start: the first call is placed immediately, then one call every interval, in list order. Stop any time from the screen or the notification.
- It runs as a foreground service (notification visible) and holds a partial wake lock while running.

#### Statistics
Feature | Status | Duration(hrs)
--- | --- | ---
Design | done | 5h
Logic Implementation | done | 8h
Code Reviews | 2 times | 3h
Documentation | done | 1.5h
Thread Optimization | not done | _
Call History | upcoming | _
Multiple Number Selection | done (see Batch Call) | _


## Author

👤 **RRSaikat**

- Twitter: [@RsaikatR](https://twitter.com/RsaikatR?s=09)
- LinkedIn: [rrsaikat](https://www.linkedin.com/in/rrsaikat/)
- FaceBook: [@engr.rezwan](https://www.facebook.com/engr.rezwan)
- Youtube: [Rezwanrehman](http://www.youtube.com/c/Rezwanrehman)
- Blog: [blog.rrsaikat.com](https://blog.rrsaikat.com)



# License
      Copyright (c) 2020. RRsaikat

      Licensed under the Apache License, Version 2.0 (the "License");
      you may not use this file except in compliance with the License.
      You may obtain a copy of the License at

            http://www.apache.org/licenses/LICENSE-2.0

      Unless required by applicable law or agreed to in writing,
      software distributed under the License is distributed on an "AS IS" BASIS,
      WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
      See the License for the specific language governing permissions and
      limitations under the License.
