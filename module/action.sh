#!/system/bin/sh
cd "${0%/*}" || exit 1
umask 077
if [ -e paused ]; then
    [ ! -e disable ] && [ ! -e remove ] || { echo "模块已禁用"; exit 1; }
    flock -n 0 0<>resident.lock || { echo "正在清理，请稍后重试"; exit 1; }
    rm -f paused ready running
    /system/bin/sh ./service.sh
    echo "正在检查系统和驱动…"
    for i in 1 2 3 4 5 6 7 8 9 10; do
        sleep 1
        [ -e ready ] && { echo "快速分享已就绪"; exit 0; }
        [ -e running ] || break
    done
    tail -5 start.log
    exit 1
fi
touch paused || exit 1
echo "暂停苹果互传并释放直连接口…"
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
    [ -e running ] || break
    sleep 1
done
if [ -e running ] || [ -e linked ] || [ -e session ] || [ -e coarse ] || [ -e background ]; then
    /system/bin/sh ./resident.sh cleanup || { echo "清理尚未完成，请检查 start.log"; exit 1; }
fi
echo "已暂停，再次点操作恢复。"
[ ! -e /sys/class/net/wondertap0 ] || echo "注意：直连接口仍在，请检查 start.log"
