#!/system/bin/sh
cd "${0%/*}" || exit 1
[ ! -e disable ] && [ ! -e remove ] && [ ! -e paused ] || exit 0
umask 077
/system/bin/setsid /system/bin/nohup /system/bin/sh ./resident.sh </dev/null >>./start.log 2>&1 &
