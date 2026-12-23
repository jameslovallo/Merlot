/*
 * Minimal bionic SysV shared-memory shim for Wine's winex11.so.
 *
 * The bundled winex11.so has DT_NEEDED libandroid-sysvshm.so because Winlator's X server
 * provides MIT-SHM through that shim. Merlot does not register MIT-SHM (see XServer.java),
 * so XShm is never used and these entry points only need to exist for dynamic linking.
 */
#include <errno.h>
#include <stddef.h>

int shmget(int key, size_t size, int shmflg) {
    errno = ENOSYS;
    return -1;
}

void *shmat(int shmid, const void *shmaddr, int shmflg) {
    errno = ENOSYS;
    return (void *)-1;
}

int shmdt(const void *shmaddr) {
    errno = ENOSYS;
    return -1;
}

int shmctl(int shmid, int cmd, void *buf) {
    errno = ENOSYS;
    return -1;
}
