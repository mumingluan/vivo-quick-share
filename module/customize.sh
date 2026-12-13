#!/system/bin/sh
check_device() {
    [ "$(getprop ro.product.device)" = PD2505 ] &&
    [ "$(getprop ro.vivo.product.overseas)" = no ] &&
    [ "$(getprop ro.build.version.sdk)" = 37 ] &&
    [ "$(getprop ro.product.cpu.abi)" = arm64-v8a ] &&
    [ -e /sys/module/wonder/initstate ] &&
    grep -q 'com.google.android.moseyservice.IMoseyService/default' /system_ext/etc/selinux/system_ext_service_contexts &&
    grep -q 'mosey_server_exec' /system_ext/etc/selinux/system_ext_file_contexts &&
    grep -q 'name=com.google.android.mosey ' /system_ext/etc/selinux/system_ext_seapp_contexts
}
check_device || abort "需要 PD2505 国行 Android 17、原厂 wonder 和 Mosey 策略"
[ "$(getprop ro.build.version.incremental)" = 261111045327 ] &&
    [ "$(uname -r)" = 6.12.58-android16-6-g690108013dcc-abogki576129896-4k ] ||
    abort "此内核补丁仅验证于 17.1.11.4 原厂内核"
[ -d /data/adb/modules/nomount ] && [ ! -f /data/adb/modules/nomount/disable ] || abort "需要已启用的 NoMount"
if [ -e /system_ext/bin/mosey_server ] && [ ! -f "/data/adb/modules/$MODID/SHA256SUMS" ]; then
    abort "已有 Mosey 服务，请先检查来源"
fi
ui_print "- 校验 Google 扩展和 vivo 原生组件"
(cd "$MODPATH" && sha256sum -c SHA256SUMS) || abort "组件损坏"
set_perm_recursive "$MODPATH/system" 0 0 0755 0644 u:object_r:system_file:s0
set_perm "$MODPATH/system/system_ext/bin/mosey_server" 0 0 0755 u:object_r:mosey_server_exec:s0
set_perm "$MODPATH/system/system_ext/lib64/libmosey_daemon_ffi.so" 0 0 0644 u:object_r:system_lib_file:s0
set_perm "$MODPATH/launch" 0 0 0755
set_perm "$MODPATH/observe" 0 0 0755
set_perm "$MODPATH/link.ko" 0 0 0600
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
ui_print "- 下次完整启动时由系统扫描扩展。请保留原厂 Wi-Fi 驱动。"
