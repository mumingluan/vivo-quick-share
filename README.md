# vivo Quick Share

让国行 iQOO 15 通过 Google 快速分享与 iPhone、iPad 和 Mac 互传文件。发送和接收都用系统分享界面，不需要在苹果设备上安装应用。

**仅适配国行 PD2505 / V2505A，OriginOS 7 的 17.1.11.4 版本。** 模块会加载与原厂内核配套的驱动补丁。其他固件请先核对内核、设备树和系统组件，保留版本检查。测试初期遇到过 Wi-Fi 无法重连的情况，安装前请确认自己能在没有网络的情况下停用模块。

| 组件 | 版本 | 用途 |
| --- | --- | --- |
| LSPosed 插件 | 0.3.4 | 提供桌面入口和接收快捷方式，识别分享页面，选择直连信道 |
| KernelSU 模块 | 0.2.2 | 挂载扩展与原生服务，支持系统扩展的 Play 更新，按需启停直连接口 |
| 内核模块 | 261111045327 | 将已有的 cnss2 提供端接入原厂 wonder 驱动 |

两份安装包独立编号。测试环境为 Android 17、Google Play 服务 26.48.32、Mosey 16753（预装）和 90343（Google Play 更新）、KernelSU 3.3.1、NoMount 2.1.0 和 LSPosed 2.2.2。

## 安装与使用

仓库只发布源码。按下文构建 APK 和 ZIP 后再安装。

1. 安装 APK，在 LSPosed 中启用插件。作用域选主用户的 Google Play 服务（`com.google.android.gms`）和 Google 快速分享扩展（`com.google.android.mosey`）。如果扩展还未出现，重启后再勾选。
2. 确认 NoMount 已启用，使用 KernelSU 安装 ZIP，完整重启并解锁。系统需要在开机时扫描扩展、权限表和 VINTF 清单。
3. 查看 `/data/adb/modules/vivo_quick_share/start.log`。出现 `Ready` 表示内核连接和服务已就绪。空闲时应有 `/sys/class/ieee80211/wonder`，没有活动的 `wondertap0` 和 `mosey0`。
4. 若扩展无法启动，检查主用户下的附近设备权限，以及 `NEARBY_WIFI_DEVICES`、`BLUETOOTH_SCAN`、`BLUETOOTH_ADVERTISE` 和 `NETWORK_FACTORY` 的授权状态。
5. Android 17 上使用 Google Play 更新版 90343 时，在系统应用权限里允许 Google 快速分享扩展（`com.google.android.mosey`）访问本地网络。模块不会替用户永久打开该权限。

**桌面入口**　点按「快速分享」打开 Google 快速分享设置，长按图标选择「接收文件」进入接收页。插件在 LSPosed 中仍显示为 vivo Quick Share。如果使用抽屉模式，可从应用列表把图标拖到桌面。

**发给苹果设备**　苹果端打开隔空投送「所有人，10 分钟」。从 iQOO 相册或文件管理器点「分享 → 快速分享」，选中苹果设备。

**从苹果设备接收**　iQOO 保持解锁，打开 Google 快速分享的接收页。苹果端点「隔空投送」，选中这台手机，再在手机上接受。

**暂停与卸载**　传输完成后退出分享页。需要立即停止时，在 KernelSU 中点本模块的「操作」，会中断当前传输、释放直连接口并卸载本模块加载的内核补丁。再点一次恢复，暂停状态跨重启保留。卸载时先暂停，再移除 KSU 模块、停用插件并完整重启。升级系统前建议先停用 KSU 模块，挂载可能早于脚本的版本检查。

## Google Play 更新后收发失效

- 若旧版模块的 `start.log` 出现 `Repeated provider failure; stopped`，先更新 KSU 模块和插件。0.2.2 仍校验预装 APK 的散列，同时允许 Android 识别为系统应用更新、且保留分享服务的版本。连续启动失败两次后服务会等待分享页关闭，下次进入时重试。
- 若日志已有 `Share page active`，但两端都搜不到设备，检查 `Mosey.A` 日志。出现 `Bypassing discoverServices` 或 `Bypassing registerService` 并提示 `ACCESS_LOCAL_NETWORK is missing`，说明扩展跳过了服务发现或注册。授权后退出分享页再打开。
- 插件检查两版选频接口的类、字段与方法签名。未知布局会记录 `Unknown provider layout` 并沿用 Google 的选频策略。后续版本仍可能需要适配。
- 90343 在接收和发送之间切换时可能重建 `mosey0`。0.3.4 在发送搜索期间监听该接口，当网络标识变化时，在新网络上补充一次 AirDrop 服务发现，原有搜索结束时同步释放。若旧版仍搜不到对端，退出分享页等会话结束再试。

## Wi-Fi 并发

每次直连开始时，插件根据当前 Wi-Fi 频率选择另一频段。不会切换手机连接的路由器。实测两种组合均完成传图，分享期间 `wlan0` 持续在线，链路变化计数保持不变，退出后直连接口释放。

| 上网频率 | 空投直连 | 选频行为 |
| --- | --- | --- |
| 5785 MHz（5 GHz） | 信道 6（2.4 GHz） | 将扩展原选的 149 改为 6 |
| 2462 MHz（2.4 GHz） | 信道 149（5 GHz） | 保留扩展提供的 149 |

连 2.4 GHz 上网时，插件只从扩展允许的 149 和 44 中按原顺序选择。扩展只提供信道 6 时，不会强加 5 GHz 信道。目标频段已被多链路连接占用、设备不支持双频并发、当前网络未知或扩展布局不符时，沿用 Google 的策略，可能暂时断开 Wi-Fi。

**定位权限**　扩展需要频率和网络 ID 才能识别当前连接。仅授予大致位置时，系统可能隐藏网络 ID。上表测试时为扩展开启了精确和后台定位，这会允许扩展在后台访问精确位置。该授权可在系统设置中撤销。模块不会自动授予精确定位，分享期间可能临时补充大致和后台大致位置权限。

## 实现与限制

- 插件在主用户 Google Play 服务中调整 `cn.google.services` 特性查询，可能影响同进程的其他 Google 功能。插件通过文件锁通知监听器分享页是否可见，不向监听器传递文件名、文件内容或设备标识。
- 常驻服务在首次解锁后核对系统构建号、内核、驱动和组件散列。匹配失败则跳过加载，上次加载中断时下次启动自动暂停。空闲时通过 inotify 和进程描述符等待事件。
- 国行固件已注册 cnss2 提供端。[内核模块](kernel/iqoo_wonder_link.c) 在内存中补上使用端，保留原厂驱动。原生服务使用系统已有的 `mosey_server` 域，附加 vpn 组用于打开 TUN 设备。
- 已验证双向传图、双频并发、暂停与恢复。尚未覆盖长时间待机、大文件、跨版本 OTA 和所有苹果设备组合。链路状态采样不能衡量互联网丢包率。

## 构建

需要 Python 3.11、JDK 17+、Android SDK 37.0、Build Tools 37.0.0 和 NDK 29.0.14206865。配置 `ANDROID_HOME` 和 `JAVA_HOME`，非默认 NDK 路径可用 `ANDROID_NDK_HOME` 指定。

**LSPosed 插件**　运行 `python build_apk.py`。首次构建从 [Xposed API 82](app/libs/xposed-api-82.origin.json) 指定的地址下载编译依赖并核对 SHA-256。也可预先放入 `app/libs/xposed-api-82.jar`。签名使用构建者已有的 `~/.android/debug.keystore`，输出到 `dist/`。

**KSU 模块**　先按 [内核构建说明](kernel/README.md) 编译并核对内核模块，将产物复制为 `dist/iqoo_wonder_link-261111045327.ko`。再运行 `python build_ksu.py`。脚本核对内核模块散列、各组件 SHA-256 和 Google 扩展的 APK 签名。可用 `--cache <目录>` 指向已备好的组件，缺少的文件会从固定上游提交下载。构建依赖的内核输入受固件版本和工具链限制。

**选频测试**　在仓库根目录运行以下命令，无需连接手机。

```sh
javac --release 8 -d dist/tests app/src/main/java/com/axuan/vivoquickshare/ChannelSelection.java tests/ChannelSelectionTest.java
java -cp dist/tests com.axuan.vivoquickshare.ChannelSelectionTest
```

## 来源与许可

内核接入方式参考 [34306/AirDropVivoCN 的 wonder_shim.c](https://github.com/34306/AirDropVivoCN/blob/d38d17f8956844a07bc74c4642c6f7b2db620eca/on-device/src/wonder_shim.c)。[构建脚本](build_ksu.py) 使用该项目[固定提交中的 X300 Ultra 提取件](https://github.com/34306/AirDropVivoCN/tree/d38d17f8956844a07bc74c4642c6f7b2db620eca/on-device/payload)，尚未与海外版 iQOO 15 固件交叉核实。

项目自有代码采用 [GPL-3.0-only](LICENSE)，其中 `kernel/` 下的自有代码单独采用 [GPL-2.0-only](kernel/LICENSE)。第三方组件保留各自的许可与权利。仓库不包含厂商二进制、固件、编译依赖 JAR、签名密钥或打包后的安装文件。
