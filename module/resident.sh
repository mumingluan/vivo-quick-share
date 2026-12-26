#!/system/bin/sh
# The current working directory is the root-owned KSU module, never app storage.
cd "${0%/*}" || exit 1
umask 077
PATH=/system/bin:/system_ext/bin:/vendor/bin
export PATH
# Binder shell commands cannot pass a log file under /data/adb to system_server.
exec </dev/null >/dev/null 2>&1
pkg=com.google.android.mosey
binder=com.google.android.moseyservice.IMoseyService/default
server=/system_ext/bin/mosey_server
image=/product/priv-app/MoseyApp/base.apk
ko=iqoo_wonder_link
phy=/sys/class/ieee80211/wonder
tag() { echo "$(date +%T) $*" >>start.log; }
disabled() { [ -e disable ] || [ -e remove ] || [ -e paused ] || [ -e stop ]; }
fail() { tag "$*"; exit 1; }
boot=$(cat /proc/sys/kernel/random/boot_id) || exit 1

ours() { [ -s linked ] && [ "$(cat linked)" = "$boot" ]; }
match_file() {
    [ -r "$1" ] && [ "$(sha256sum "$1" | cut -d' ' -f1)" = "$2" ]
}
compatible() {
    [ "$(getprop ro.product.device)" = PD2505 ] &&
    [ "$(getprop ro.vivo.product.overseas)" = no ] &&
    [ "$(getprop ro.build.version.incremental)" = 261111045327 ] &&
    [ "$(uname -r)" = 6.12.58-android16-6-g690108013dcc-abogki576129896-4k ] &&
    match_file /vendor/lib/modules/wonder.ko c75f2bf97f2f05109ecdeb70f587cd0965aec20b73f64de523a31532ae382ff5 &&
    match_file /vendor/lib/modules/cnss2.ko 48faa8e23dbf5f20365f52e8ce47adb5b5977c07c0b5f8d4318cb3e4a77b3292 &&
    match_file /vendor/lib/modules/qca_cld3_peach_v2.ko e89482810a1f86ba1674963f84b8b39a0b3962a85bd8d8309345849b7f0d3890 &&
    [ "$(cat /sys/module/wonder/parameters/physical_name)" = wondertap0 ] &&
    [ "$(cat /sys/module/wonder/initstate)" = live ] &&
    [ -e /sys/bus/platform/drivers/cnss2/soc:qcom,cnss-vendor-wlan-wonder ]
}
valid_extension() {
    # Keep the pinned system image as the trust anchor. Android verifies
    # signing continuity when installing an update to a system package.
    match_file "$image" ac3b59b776570aa673aed462bd7dbb08cc1486adea5f5f884f848230ddf6a4be ||
        { tag "Bundled extension digest mismatch"; return 1; }
    active=$(cmd package list packages -s -f --user 0 "$pkg")
    case "$active" in
        "package:$image=$pkg") ;;
        package:/data/app/*/"$pkg"-*/base.apk="$pkg") ;;
        *) tag "Missing or unexpected system extension"; return 1 ;;
    esac
    cmd package query-services --components --user 0 -a com.google.android.nearby.SHARING_PROVIDER -p "$pkg" |
        grep -qxF "$pkg/.ExternalSharingService" ||
        { tag "Sharing provider unavailable"; return 1; }
}
release_radio() {
    ours || return 0
    [ -d "$phy" ] || return 0
    if [ -e /sys/class/net/wonder0/phy80211 ] &&
       [ "$(readlink -f /sys/class/net/wonder0/phy80211)" = "$(readlink -f "$phy")" ]; then
        timeout 4 ip link set dev wonder0 down
    fi
}
revoke() {
    [ -e "$1" ] || return 0
    if timeout 6 pm revoke --user 0 "$pkg" "android.permission.$2"; then
        rm -f "$1"
    else
        tag "Permission cleanup pending: $2"
        return 1
    fi
}
end_session() {
    if [ -e session ] || [ -e coarse ] || [ -e background ]; then
        timeout 5 am force-stop --user 0 "$pkg"
        sleep 1
        release_radio
        revoke background ACCESS_BACKGROUND_LOCATION
        revoke coarse ACCESS_COARSE_LOCATION
        rm -f session
        tag "Session ended"
    fi
    [ ! -e coarse ] && [ ! -e background ]
}
stop_server() {
    if [ -s native.pid ]; then
        p=$(cat native.pid)
        if [ "$(readlink "/proc/$p/exe")" = "$server" ]; then
            kill -TERM "$p" 2>/dev/null
            sleep 1
        fi
        rm -f native.pid
    fi
}
cleanup() {
    rm -f ready
    end_session
    stop_server
    if ours && [ -d "/sys/module/$ko" ]; then
        release_radio
        sleep 1
        if [ ! -e /sys/class/net/wondertap0 ] && [ "$(cat /sys/module/$ko/refcnt)" = 0 ] &&
           ! pidof mosey_server >/dev/null; then
            rmmod "$ko" || tag "Could not unload driver link"
        fi
    fi
    if ! ours || [ ! -e "/sys/module/$ko" ]; then rm -f linked; fi
    rm -f running
    [ ! -e linked ] && [ ! -e background ] && [ ! -e coarse ]
}
start_server() {
    if pidof mosey_server >/dev/null; then return 1; fi
    # The servicemanager may have cached VINTF before NoMount published it.
    list=/apex/apex-info-list.xml
    if ! service check "$binder" | grep -q ': found$' &&
       [ -f "$list" ] && [ "$(stat -f -c %T "$list")" = tmpfs ]; then
        touch -cm "$list" || return 1
    fi
    ./launch 9>&- </dev/null >/dev/null 2>&1 &
    native=$!
    echo "$native" > native.pid
    sleep 1
    [ "$(readlink "/proc/$native/exe")" = "$server" ] &&
    grep -q 'u:r:mosey_server:s0' "/proc/$native/attr/current" &&
    grep -q '^Groups:.*1016' "/proc/$native/status" &&
    grep -q '^CapEff:.*00003000$' "/proc/$native/status" &&
    service check "$binder" | grep -q ': found$'
}
ensure_permission() {
    state=$(printf '%s\n' "$perms" | grep -F "android.permission.$2: granted=" | head -1)
    case "$state" in
        *granted=true*) return 0 ;;
        *USER_FIXED*|*POLICY_FIXED*|*SYSTEM_FIXED*) return 1 ;;
        *granted=false*) ;;
        *) return 1 ;;
    esac
    # Mark before granting so boot recovery also handles abrupt shutdown.
    touch "$1" && timeout 6 pm grant --user 0 "$pkg" "android.permission.$2"
}
renew() {
    timeout 5 cmd deviceidle tempwhitelist -u 0 -d 60000 "$pkg" >/dev/null
}
begin_session() {
    disabled && return 1
    valid_extension || return 1
    perms=$(dumpsys package "$pkg" | awk '/^    User [0-9]+:/{show=($2=="0:")} show && /android.permission.ACCESS_.*_LOCATION: granted=/{print}')
    # A previously granted fine permission must never be expanded to background.
    if echo "$perms" | grep -q 'FINE_LOCATION: granted=true' &&
       ! echo "$perms" | grep -q 'BACKGROUND_LOCATION: granted=true'; then
        tag "Refusing to expand existing precise location access"
        return 1
    fi
    touch session || return 1
    ensure_permission coarse ACCESS_COARSE_LOCATION &&
        ensure_permission background ACCESS_BACKGROUND_LOCATION || return 1
    disabled && return 1
    renew || return 1
    timeout 6 am startservice --user 0 -n "$pkg/.ExternalSharingService" \
        -a com.google.android.nearby.SHARING_PROVIDER >/dev/null || return 1
    for attempt in 1 2 3 4 5; do
        app=$(pidof "$pkg")
        [ -n "$app" ] && [ "$(readlink "/proc/$app/exe")" != "" ] && return 0
        sleep 1
    done
    return 1
}
# Give an in-flight transfer time to finish if the sender backgrounds the UI.
drain() {
    old=0
    quiet=0
    ticks=0
    while ! disabled; do
        sleep 2
        ./observe "$uid" && return 0
        [ -d /sys/class/net/mosey0/statistics ] || break
        ticks=$((ticks+1))
        if [ "$ticks" -ge 20 ]; then renew; ticks=0; fi
        bytes=$(awk '{s+=$1} END {printf "%.0f",s}' /sys/class/net/mosey0/statistics/[rt]x_bytes 2>/dev/null)
        [ -n "$bytes" ] || break
        if [ "$((bytes - old))" -gt 2048 ]; then quiet=0; else quiet=$((quiet+1)); fi
        old=$bytes
        [ "$quiet" -lt 5 ] || break
    done
    return 1
}

exec 9>resident.lock
if [ "${1:-}" = cleanup ]; then
    flock -n 0 <&9 || exit 1
    cleanup
    exit $?
fi
flock -n 0 <&9 || exit 0
disabled && exit 0
echo $$ > running
rm -f ready
trap 'cleanup' EXIT
trap 'exit 0' INT TERM HUP
tag "Starting resident"
# No driver load before Android is up. Do not poll on a locked device
# during normal operation; only wait for the first unlock after boot.
while [ "$(getprop sys.boot_completed)" != 1 ] ||
      [ "$(am get-started-user-state 0 2>/dev/null)" != RUNNING_UNLOCKED ]; do
    disabled && exit 0
    sleep 5
done
end_session || fail "Permission recovery failed"
if [ -e loading ]; then
    touch paused
    rm -f loading
    fail "Interrupted previous module load; paused"
fi
compatible || fail "Unexpected firmware, kernel or Wi-Fi driver; skipped"
sha256sum -c SHA256SUMS >/dev/null || fail "Local component mismatch"
valid_extension && match_file "$server" 68f798d3384800fabf81197b670de4defb61e222a458e7d579c1b418758105e5 &&
    match_file /system_ext/lib64/libmosey_daemon_ffi.so 7de30b96a0a413eb6348860e76fb2032edf7f350658857bea3c2862b666dd9e7 &&
    ls -Z "$server" | grep -q 'u:object_r:mosey_server_exec:s0' || fail "Unexpected system overlay"
uid=$(stat -c %u /data/user/0/com.google.android.gms/files)
[ "$uid" -ge 10000 ] && [ "$uid" -lt 100000 ] || fail "No GMS owner"
disabled && exit 0
[ ! -d "$phy" ] && [ ! -d /sys/module/$ko ] && ! pidof mosey_server >/dev/null ||
    fail "Driver or server already in use"
echo "$boot" > loading || fail "Cannot record boot state"
sync -f loading 2>/dev/null || sync
if ! insmod ./link.ko; then
    rm -f loading
    fail "Driver link refused"
fi
echo "$boot" > linked
[ -d "$phy" ] || fail "Missing wonder radio"
start_server || fail "Could not start native service"
rm -f loading
touch ready
tag "Ready: kernel link and native service verified"
retries=0
idle_restart=0
while ! disabled; do
    ./observe "$uid" "$native" 9>&-
    rc=$?
    case "$rc" in
        0) ;;
        2) break ;;
        3) [ "$idle_restart" = 0 ] || fail "Repeated server exit"
           idle_restart=1
           release_radio
           sleep 2
           disabled && break
           start_server || fail "Server restart failed"
           tag "Restarted idle server"
           continue ;;
        *) fail "Cannot watch share page: $rc" ;;
    esac
    if begin_session; then
        tag "Share page active"
        while ! disabled; do
            ./observe "$uid" "$native" "$app" 9>&-
            rc=$?
            if [ "$rc" = 6 ]; then
                renew || { rc=4; break; }
                continue
            fi
            [ "$rc" = 1 ] && drain && continue
            break
        done
    else
        rc=4
        tag "Could not activate Android provider"
    fi
    end_session || fail "Location cleanup failed"
    disabled && break
    if [ -e /sys/class/net/wondertap0 ] || [ -e /sys/class/net/mosey0 ] || [ "$rc" = 3 ]; then
        tag "Releasing stale network"
        stop_server
        release_radio
        sleep 1
        [ ! -e /sys/class/net/wondertap0 ] && [ ! -e /sys/class/net/mosey0 ] &&
            start_server || fail "Could not recover network"
    fi
    if [ "$rc" -gt 2 ]; then
        retries=$((retries+1))
        if [ "$retries" -gt 1 ]; then
            tag "Provider unavailable; waiting for page close before retry"
            ./observe "$uid" "$native" wait 9>&-
            case "$?" in
                1) retries=0 ;;
                2) break ;;
                3) continue ;;
                *) fail "Cannot wait for share page close" ;;
            esac
        else
            sleep 2
        fi
    else
        retries=0
        idle_restart=0
    fi
    [ "$(wc -c < start.log)" -lt 65536 ] || : >start.log
done
tag "Paused"
