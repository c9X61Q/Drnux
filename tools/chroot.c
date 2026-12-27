// Mount only in a private namespace and drop root before running any guest code.
#define _GNU_SOURCE
#include <fcntl.h>
#include <grp.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/mount.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <unistd.h>

static void check(int rc, const char *op) {
    if (rc < 0) { perror(op); exit(125); }
}

static void bind_dir(const char *source) {
    char target[64];
    int fd = open(source + 1, O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC);
    check(fd, source);
    snprintf(target, sizeof(target), "/proc/self/fd/%d", fd);
    check(mount(source, target, NULL, MS_BIND | MS_REC, NULL), "bind mount");
    close(fd);
}

int main(int argc, char **argv) {
    if (argc < 3 || geteuid() != 0) return 126;
    int root = open(argv[1], O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC);
    check(root, "open guest");
    struct stat st;
    check(fstat(root, &st), "stat");
    if (st.st_uid < 10000 || st.st_gid < 10000) return 126;
    check(unshare(CLONE_NEWNS), "unshare");
    check(mount(NULL, "/", NULL, MS_PRIVATE | MS_REC, NULL), "private mounts");
    check(fchdir(root), "chdir");
    close(root);
    bind_dir("/dev");
    bind_dir("/proc");
    check(chroot("."), "chroot");
    check(chdir("/"), "chdir");
    check(setgroups(0, NULL), "groups");
    check(setgid(st.st_gid), "setgid");
    check(setuid(st.st_uid), "setuid");
    check(prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0), "no_new_privs");
    clearenv();
    execv(argv[2], argv + 2);
    perror("exec");
    return 127;
}
