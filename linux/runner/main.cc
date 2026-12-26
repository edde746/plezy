#include "my_application.h"

#ifdef __linux__
#include <sys/prctl.h>
#include <sys/resource.h>

#include <algorithm>
#endif

#if defined(__linux__) && defined(PLEZY_USE_JEMALLOC)
namespace {
// Disable Transparent Huge Pages process-wide before multi-threaded libraries
// construct extents so kernel khugepaged (e.g. max_ptes_none=511 on desktop
// rolling distros) does not collapse sparse 4 KiB slabs into 2 MiB resident
// AnonHugePages during long video sessions.
__attribute__((constructor)) void DisableProcessTransparentHugePages() { prctl(PR_SET_THP_DISABLE, 1, 0, 0, 0); }
}  // namespace

// Bound multi-threaded video/filter extent caching, use immediate MADV_DONTNEED
// reclamation (muzzy_decay_ms:0, LazyFree=0), keep 1080p/4K frame buffers
// inside normal decaying arenas (oversize_threshold:32 MiB), and retain
// consolidated virtual-address extents (retain:true) under PR_SET_THP_DISABLE.
// Forward-declared separately so both GCC and Clang accept -Wall -Werror.
// Can still be overridden at runtime via the MALLOC_CONF environment variable.
extern "C" {
extern const char* malloc_conf;
const char* malloc_conf =
    "narenas:4,background_thread:true,dirty_decay_ms:250,muzzy_decay_ms:0,"
    "thp:never,oversize_threshold:33554432,retain:true";
}
#endif

int main(int argc, char** argv) {
#ifdef __linux__
  struct rlimit nofile{};
  if (getrlimit(RLIMIT_NOFILE, &nofile) == 0 && nofile.rlim_cur < 65536) {
    constexpr rlim_t kDesiredNoFile = 65536;
    nofile.rlim_cur = nofile.rlim_max == RLIM_INFINITY ? kDesiredNoFile : std::min(nofile.rlim_max, kDesiredNoFile);
    setrlimit(RLIMIT_NOFILE, &nofile);
  }
#endif
  g_autoptr(MyApplication) app = my_application_new();
  return g_application_run(G_APPLICATION(app), argc, argv);
}
