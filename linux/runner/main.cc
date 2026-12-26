#include "my_application.h"

#ifdef PLEZY_USE_JEMALLOC
// Bound multi-threaded video/filter extent caching and enable asynchronous
// background page purging when built with PLEZY_USE_JEMALLOC=ON. Can still be
// overridden at runtime via the MALLOC_CONF environment variable.
extern "C" const char* malloc_conf = "narenas:4,background_thread:true,dirty_decay_ms:1000,muzzy_decay_ms:1000";
#endif

int main(int argc, char** argv) {
  g_autoptr(MyApplication) app = my_application_new();
  return g_application_run(G_APPLICATION(app), argc, argv);
}
