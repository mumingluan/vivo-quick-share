// A blocking page-lifetime signal. No screen contents, logs or intents.
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

#define DIR "/data/user/0/com.google.android.gms/files"
#define MARK DIR "/.vqs-visible"
#define UI "com.google.android.gms.ui"

static int owner(uid_t uid) {
    int fd = open(MARK, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    if (fd < 0) return 0;
    struct stat st;
    struct flock l = { .l_type = F_RDLCK, .l_whence = SEEK_SET };
    bool ok = !fstat(fd, &st) && S_ISREG(st.st_mode) && st.st_uid == uid &&
              st.st_nlink == 1 && !fcntl(fd, F_GETLK, &l) &&
              l.l_type == F_WRLCK && l.l_pid > 1;
    close(fd);
    if (!ok) return 0;
    char path[64], cmd[sizeof(UI)];
    snprintf(path, sizeof(path), "/proc/%d/cmdline", l.l_pid);
    fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return 0;
    ok = read(fd, cmd, sizeof(cmd)) == sizeof(cmd) && !memcmp(cmd, UI, sizeof(cmd));
    close(fd);
    return ok ? l.l_pid : 0;
}

static bool paused(void) {
    return !access("disable", F_OK) || !access("remove", F_OK) ||
           !access("paused", F_OK) || !access("stop", F_OK);
}

// Exit 0 for open, 1 for closed, 2 for stop, 3 for dead server,
// 4 for dead extension, 5 for monitor error, 6 to renew the active session.
int main(int argc, char **argv) {
    if (argc < 2 || argc > 4) return 5;
    uid_t uid = (uid_t)atoi(argv[1]);
    if (uid < 10000 || uid >= 100000) return 5;
    if (argc == 2) return paused() ? 2 : !owner(uid);
    int server = syscall(SYS_pidfd_open, atoi(argv[2]), 0);
    if (server < 0) return 3;
    bool active = argc == 4;
    // After a failed start, wait for the UI to close without polling or
    // repeatedly restarting the provider while the same page stays open.
    bool session = active && strcmp(argv[3], "wait");
    int app = session ? (int)syscall(SYS_pidfd_open, atoi(argv[3]), 0) : -1;
    if (session && app < 0) return 4;
    for (;;) {
        int notify = inotify_init1(IN_CLOEXEC);
        if (notify < 0) return 5;
        uint32_t moves = IN_CREATE | IN_MOVED_TO | IN_DELETE_SELF | IN_MOVE_SELF;
        if (inotify_add_watch(notify, ".", moves) < 0) return 5;
        if (inotify_add_watch(notify, MARK, IN_MODIFY | IN_CLOSE_WRITE |
                    IN_DELETE_SELF | IN_MOVE_SELF | IN_DONT_FOLLOW) < 0) {
            if (errno != ENOENT || inotify_add_watch(notify, DIR, moves | IN_ONLYDIR) < 0)
                return 5;
            // The file could have appeared before the parent watch was set.
            if (!access(MARK, F_OK)) { close(notify); continue; }
        }
        if (paused()) return 2;
        int pid = owner(uid);
        if (!active && pid) return 0;
        if (active && !pid) return 1;
        int ui = active ? (int)syscall(SYS_pidfd_open, pid, 0) : -1;
        if (active && ui < 0) return 1;
        struct pollfd fds[] = {
            { notify, POLLIN, 0 }, { server, POLLIN, 0 },
            { app, POLLIN, 0 }, { ui, POLLIN, 0 }
        };
        int rc;
        do { rc = poll(fds, 4, session ? 40000 : -1); } while (rc < 0 && errno == EINTR);
        if (rc < 0) return 5;
        if (rc == 0) return 6;
        if (fds[1].revents) return 3;
        if (fds[2].revents) return 4;
        if (ui >= 0) close(ui);
        close(notify);
    }
}
