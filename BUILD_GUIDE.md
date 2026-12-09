# Android 免 Root 虚拟定位 App 构建与使用指南

本项目基于开源沙盒引擎 `NewBlackbox` 二次开发，专注于**免 Root 沙盒虚拟定位 + 防多源定位回弹（GPS / Wi-Fi / 基站联动拦截）+ 悬浮摇杆与路线巡航**。

---

## 一、 核心升级清单

### 1. `Bcore` 定位与防回弹底层引擎
- **`BLocation.java`**：修复 `Parcel` 跨进程序列化顺序错乱 Bug；补全 `elapsedRealtimeNanos`、海拔、精度、垂直/速度/方向精度；静止时加入 ±1.2m 仿真微漂移；主动清除 `isMock` / `isFromMockProvider` 模拟标记；正确实现 `equals/hashCode`。
- **`BLocationManagerService.java`**：改用 `ConcurrentHashMap`；修复移除监听后导致的 100% CPU 死循环；兼容 **Android 12~16 (API 31+) `ILocationListener.onLocationChanged(List<Location>, IRemoteCallback)`** 新签名；位置变更即时推送，支持悬浮摇杆无重启实时生效。
- **`ILocationManagerProxy.java`**：补齐 Android 11+ `getCurrentLocation` 与 Android 12+ `registerLocationListener` / `unregisterLocationListener` 拦截；动态查找监听参数；修复 `getProviderProperties` 修改失效与空指针风险。
- **`IWifiManagerProxy.java` & `IWifiScannerProxy.java`**：移除原版硬编码 `"BlackBox_Wifi"` 风控特征；开启虚拟定位时拦截 `getScanResults()` / `startScan()` / `getSingleScanResults()`，阻断高德/腾讯/微信/钉钉通过周围真实 Wi-Fi BSSID 将位置拉回真实地点。
- **`ITelephonyManagerProxy.java`**：修复 `getAllCellInfo()` 返回 `List<BCell>` 引发的 `ClassCastException`；开启虚拟定位时拦截 `getCellLocation`、`getAllCellInfo`、`getNeighboringCellInfo` 与 Android 10+ `requestCellInfoUpdate` 防止真实基站回弹；IMEI/IMSI 改为合规 15 位纯数字格式。

### 2. 宿主 App 虚拟定位交互与工具
- **`CoordinateConverter.kt`**：高精度 `WGS-84 <-> GCJ-02 <-> BD-09` 纠偏转换与球面步进/距离/方位角计算（含单元测试 `CoordinateConverterTest.kt`）。
- **`FollowMyLocationOverlay.kt`**：全新地图选点界面，默认国内高德矢量地图瓦片（自动 `GCJ-02 <-> WGS-84` 无偏对齐），支持一键切换 OSM 地图、地名搜索、手工输入多坐标系坐标、热门/自定义收藏、设置模拟巡航终点与路线预览。
- **`LocationJoystickService.kt`**：前台悬浮摇杆服务（适配 Android 14+ `foregroundServiceType="specialUse"`），支持 8 方向连续移动、4 档速度切换（步行/慢跑/骑行/驾车）、折叠/拖拽与自动巡航扫街。
- **`FakeManagerActivity.kt`**：新增全局虚拟定位控制卡片（全局选点、悬浮摇杆开关、一键应用到全部应用），单应用点击独立选点、长按切换全局/关闭。
- **`SystemMockLocationHelper.kt`**：预留原生 `MockLocation` 轻量工具类，便于后续按需扩展低风控测试模式。

---

## 二、 编译环境要求

本机目前仅检测到 JDK 8（未安装 Android Studio / JDK 21 / Android SDK 35 / NDK 29），因此无法在本机命令行直接编译 APK。请按以下环境要求进行编译：

1. **Android Studio**：建议 Android Studio Ladybug / Meerkat 或更新版本（自带 **JDK 21**）。
2. **Android SDK**：
   - `compileSdk`: **35**（Android 15）
   - `NDK`: **29.0.13846066**（在 Android Studio -> SDK Manager -> SDK Tools -> NDK (Side by side) 中勾选安装，或根据本机已安装的 NDK 版本同步修改 `app/build.gradle` 和 `Bcore/build.gradle` 中的 `ndkVersion`）
3. **命令行构建**：
   ```powershell
   # 确保 JAVA_HOME 指向 JDK 21，ANDROID_HOME 指向 Android SDK
   .\gradlew.bat assembleDebug
   ```
   生成的 APK 位于 `app/build/outputs/apk/debug/`。

---

## 三、 真机测试步骤

1. 安装 Debug APK 并启动 App，按提示授予存储权限。
2. 点击首页右下角 **`+`**，将需要测试的目标 App 导入沙盒中。
3. 点击首页右上角 **定位图标** 进入「虚拟定位」管理页：
   - 点击 **全局选点** 或点击某个已导入的应用进入地图选点页。
   - 在地图上点击目标位置（或搜索地名 / 手动输入坐标），可选长按设置巡航终点。
   - 点击 **确定位置** 或 **启动摇杆**（首次使用需授予悬浮窗权限）。
4. 返回首页，**在沙盒内启动目标 App** 即可看到位置已切换，使用悬浮摇杆可实时移动无需重启目标 App。
