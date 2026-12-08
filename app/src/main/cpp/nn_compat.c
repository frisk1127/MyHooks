#define _GNU_SOURCE
#include <android/log.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#ifndef MAP_FIXED_NOREPLACE
#define MAP_FIXED_NOREPLACE 0x100000
#endif

#define TAG "MyHooksNNCompat"
#define SHELL_SIZE 1530912
#define SHELL_FNV UINT64_C(0x7dff9c38e5e0cece)

typedef int (*CreateThread)(pthread_t *, const pthread_attr_t *, void *(*)(void *), void *);
static CreateThread original_create;
static pthread_mutex_t patch_lock = PTHREAD_MUTEX_INITIALIZER;
static int patched;
static int shell_checked;
static int shell_supported;

static int supported_shell(const char *path) {
    FILE *file = fopen(path, "re");
    if (!file) return 0;
    unsigned char buffer[8192];
    uint64_t hash = UINT64_C(14695981039346656037);
    size_t total = 0, count;
    while ((count = fread(buffer, 1, sizeof(buffer), file)) != 0) {
        total += count;
        if (total > SHELL_SIZE) break;
        for (size_t i = 0; i < count; i++) hash = (hash ^ buffer[i]) * UINT64_C(1099511628211);
    }
    int valid = !ferror(file) && total == SHELL_SIZE && hash == SHELL_FNV;
    fclose(file);
    return valid;
}

/* The decoded 3.0.1 shell checks LSPosed in two queries and a maps worker.
 * Patch these sites before the first shell thread runs, leaving its fatal handler intact. */
static int patch_shell(void *base) {
    static const uint32_t prefix[] = {0xa9ba6ffc, 0xa90167fa, 0xa9025ff8, 0xa90357f6};
    uint32_t *maps_query = (uint32_t *)((char *)base + 0x271e88);
    uint32_t *loader_query = (uint32_t *)((char *)base + 0x26ff6c);
    uint32_t *maps_reject = (uint32_t *)((char *)base + 0x271e34);
    if (memcmp((char *)base + 0x31ef6d, "[HOOKED] ClassLoader count exceeds 10; LSPosed detected", 52)
        || memcmp(maps_query, prefix, sizeof(prefix))
        || memcmp(loader_query, prefix, sizeof(prefix)) || *maps_reject != 0x940034bc) return 0;

    long page = sysconf(_SC_PAGESIZE);
    void *first = (void *)((uintptr_t)maps_query & ~(page - 1));
    void *second = (void *)((uintptr_t)loader_query & ~(page - 1));
    if (mprotect(first, page, PROT_READ | PROT_WRITE | PROT_EXEC)) return 0;
    if (mprotect(second, page, PROT_READ | PROT_WRITE | PROT_EXEC)) {
        mprotect(first, page, PROT_READ | PROT_EXEC);
        return 0;
    }
    maps_query[0] = loader_query[0] = 0x52800000; /* mov w0, #0 */
    maps_query[1] = loader_query[1] = 0xd65f03c0; /* ret */
    *maps_reject = 0xd503201f; /* nop */
    __builtin___clear_cache(first, (char *)first + page);
    __builtin___clear_cache(second, (char *)second + page);
    mprotect(first, page, PROT_READ | PROT_EXEC);
    mprotect(second, page, PROT_READ | PROT_EXEC);
    return 1;
}

static int create_compatible_thread(pthread_t *thread, const pthread_attr_t *attributes,
                                    void *(*start)(void *), void *argument) {
    if (!__atomic_load_n(&patched, __ATOMIC_ACQUIRE)) {
        Dl_info info = {0};
        if (dladdr((void *)start, &info) && info.dli_fname
            && strstr(info.dli_fname, "/.jiagu/libjgcnab_64.so")) {
            pthread_mutex_lock(&patch_lock);
            if (!shell_checked) {
                shell_supported = supported_shell(info.dli_fname);
                shell_checked = 1;
                if (!shell_supported) __android_log_print(ANDROID_LOG_WARN, TAG, "Unsupported shell; compatibility skipped");
            }
            if (!patched && shell_supported && patch_shell(info.dli_fbase)) {
                __atomic_store_n(&patched, 1, __ATOMIC_RELEASE);
                __android_log_print(ANDROID_LOG_INFO, TAG, "3.0.1 shell compatibility installed");
            }
            pthread_mutex_unlock(&patch_lock);
        }
    }
    return original_create(thread, attributes, start, argument);
}

/* A nearby branch changes one aligned instruction atomically. The original PACIASP
 * is position independent and is replayed before returning to pthread_create+4. */
static void *allocate_near(void *target, long page) {
    uintptr_t origin = (uintptr_t)target & ~(uintptr_t)0xfffff;
    for (int step = 1; step <= 96; step++) {
        for (int direction = -1; direction <= 1; direction += 2) {
            uintptr_t address = origin + (intptr_t)direction * step * 0x100000;
            void *memory = mmap((void *)address, page, PROT_READ | PROT_WRITE,
                MAP_PRIVATE | MAP_ANONYMOUS | MAP_FIXED_NOREPLACE, -1, 0);
            if (memory != MAP_FAILED) return memory;
        }
    }
    return NULL;
}

static int install_thread_hook(void) {
    static const uint32_t prefix[] = {0xd503233f, 0xd10483ff, 0xa90c7bfd, 0xa90d6ffc, 0xa90e67fa};
    uint32_t *target = dlsym(RTLD_DEFAULT, "pthread_create");
    if (!target || memcmp(target, prefix, sizeof(prefix))) return -1;
    long page = sysconf(_SC_PAGESIZE);
    unsigned char *bridge = allocate_near(target, page);
    if (!bridge) return -2;

    memcpy(bridge, target, 4);
    uint32_t jump[] = {0x58000051, 0xd61f0220, 0, 0};
    void *continuation = target + 1;
    memcpy(jump + 2, &continuation, sizeof(continuation));
    memcpy(bridge + 4, jump, sizeof(jump));
    void *replacement = (void *)create_compatible_thread;
    memcpy(jump + 2, &replacement, sizeof(replacement));
    memcpy(bridge + 32, jump, sizeof(jump));
    __builtin___clear_cache((char *)bridge, (char *)bridge + 48);
    if (mprotect(bridge, page, PROT_READ | PROT_EXEC)) {
        munmap(bridge, page);
        return -3;
    }
    void *target_page = (void *)((uintptr_t)target & ~(page - 1));
    if (mprotect(target_page, page, PROT_READ | PROT_WRITE | PROT_EXEC)) {
        munmap(bridge, page);
        return -4;
    }
    original_create = (CreateThread)bridge;
    intptr_t distance = (intptr_t)(bridge + 32) - (intptr_t)target;
    uint32_t branch = 0x14000000 | ((uint32_t)(distance >> 2) & 0x03ffffff);
    __atomic_store_n(target, branch, __ATOMIC_RELEASE);
    __builtin___clear_cache((char *)target, (char *)target + 4);
    mprotect(target_page, page, PROT_READ | PROT_EXEC);
    return 0;
}

__attribute__((visibility("default"))) int JNI_OnLoad(void *vm, void *reserved) {
    (void)vm;
    (void)reserved;
    /* HookEntry loads this library only in the accelerator's own processes. */
    int result = install_thread_hook();
    __android_log_print(result ? ANDROID_LOG_WARN : ANDROID_LOG_INFO, TAG, "Compatibility loader: %d", result);
    return 0x00010006;
}
