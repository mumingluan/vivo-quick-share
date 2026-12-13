# PD2505 无线接口测试

测试样本为系统构建 261111045327、内核 `6.12.58-android16-6-g690108013dcc-abogki576129896-4k`。只适用于 cnss2 已注册原生提供端、缺少 wonder 使用端的布局。通过运行时平台设备关联现有的 cnss2，不触碰闪存中的设备树。实验模块与 APK、KSU 包分开存放。

**首次直连测试出现普通 Wi-Fi 无法重新连接的情况。** 结束应用和服务进程后仍有 wonder0、wondertap0 活动。关闭该次创建的 wonder0 后，硬件停止，普通 Wi-Fi 恢复。确认没有活跃传输、wondertap0 消失后，测试模块已正常卸载。常驻版由 resident.sh 统一检查系统版本、加载并回收直连接口，不要另外添加独立的开机加载脚本。

## 离线构建

完整内核构建树可以用 Kbuild。现有实验使用实机的 kheaders、Android 16 6.12 的 ABI 描述和标准 modpost。缓存文件的散列见 prepare.py。以下输入只供本地构建使用。

- 实机 system_dlkm 的 kheaders.ko、vendor 的 wonder.ko、cnss2.ko 和 qca_cld3_peach_v2.ko。
- [GKI ABI](https://github.com/aosp-mirror/kernel_common/blob/android16-6.12/gki/aarch64/abi.stg) 保存为 gki5.stg。
- [Android Common Kernel scripts](https://android.googlesource.com/kernel/common/+/refs/heads/android16-6.12/scripts/) 中的 mod、include 两目录分别取 Gitiles 归档 mod.tar.gz 和 include.tar.gz，另取 module-common.c 与 module.lds.S。

在安装了 pyelftools 的电脑上运行 `python prepare.py <缓存目录>`，把该目录挂到一次性 Debian 13 容器的 /m。容器内需 gcc、libc6-dev、clang-19、llvm-19、lld-19。执行 `bash /m/compile.sh` 后在电脑运行 `python prepare.py <缓存目录> --verify`。校验涵盖共享符号 CRC、vermagic、模块结构大小、入口和退出函数的 KCFI 类型值。构建脚本不会安装或加载模块。
