// Execute the OEM server only under the existing Android Mosey domain.
#include <fcntl.h>
#include <grp.h>
#include <linux/capability.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <unistd.h>

int main(void) {
    const char domain[] = "u:r:mosey_server:s0";
    const char server[] = "/system_ext/bin/mosey_server";
    if (getuid() != 0) return 10;
    // The Android TUN device is system:vpn 0660. NET_ADMIN permits creating
    // the interface but does not grant access to the device file itself.
    struct stat st;
    const struct group *vpn = getgrnam("vpn");
    if (!vpn || stat("/dev/net/tun", &st) || !S_ISCHR(st.st_mode) ||
        st.st_gid != vpn->gr_gid || (st.st_mode & 0060) != 0060) return 15;
    const gid_t group = vpn->gr_gid;
    if (setgroups(1, &group)) return 16;
    for (int cap = 0; cap <= CAP_LAST_CAP; ++cap) {
        if (cap == CAP_NET_ADMIN || cap == CAP_NET_RAW) continue;
        if (prctl(PR_CAPBSET_DROP, cap, 0, 0, 0) != 0) return 11;
    }
    int fd = open("/proc/self/attr/exec", O_WRONLY | O_CLOEXEC);
    if (fd < 0) return 12;
    if (write(fd, domain, sizeof(domain)) != sizeof(domain)) return 13;
    close(fd);
    char *const args[] = { (char *)server, NULL };
    char *const env[] = { "PATH=/system/bin", "ANDROID_ROOT=/system", NULL };
    execve(server, args, env);
    return 14;
}
