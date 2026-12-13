#!/system/bin/sh
cd "${0%/*}" || exit 1
touch paused
/system/bin/sh ./resident.sh cleanup
