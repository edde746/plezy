#ifndef PLEZY_LINUX_MPV_WAYLAND_PIP_H_
#define PLEZY_LINUX_MPV_WAYLAND_PIP_H_

#include <flutter_linux/flutter_linux.h>
#include <wayland-client.h>

#include <functional>

struct xdg_wm_base;
struct xdg_surface;
struct xx_pip_shell_v1;
struct xx_pip_v1;

namespace mpv {

// Owns the shell window only. The existing EGL video plane becomes its child
// once the compositor accepts the request. All callbacks run on GTK's thread.
class WaylandPip {
 public:
  WaylandPip(GdkDisplay* display, std::function<void()> changed, std::function<void(bool)> hover_changed);
  ~WaylandPip();
  WaylandPip(const WaylandPip&) = delete;
  WaylandPip& operator=(const WaylandPip&) = delete;

  bool supported() const { return shell_ && wm_; }
  bool Open(FlView* view, int width, int height);
  void Close();
  void RequestCommit() { gtk_widget_queue_draw(GTK_WIDGET(view_)); }
  void BeginDrag(int x, int y);
  int64_t view_id() const { return fl_view_get_id(view_); }

  wl_surface* parent() const { return mapped_ ? surface_ : nullptr; }
  int scale() const { return gtk_widget_get_scale_factor(window_); }
  int width() const { return width_; }
  int height() const { return height_; }

 private:
  static void Global(void* data, wl_registry* registry, uint32_t name, const char* interface, uint32_t version);
  static void GlobalRemoved(void* data, wl_registry*, uint32_t name);
  void Configure(uint32_t serial);
  void SetHovered(bool hovered);
  void SetPointer(bool available);

  std::function<void()> changed_;
  std::function<void(bool)> hover_changed_;
  GtkWidget* window_ = nullptr;
  FlView* view_ = nullptr;
  wl_registry* registry_ = nullptr;
  xdg_wm_base* wm_ = nullptr;
  xx_pip_shell_v1* shell_ = nullptr;
  uint32_t shell_name_ = 0, seat_name_ = 0;
  wl_seat* seat_ = nullptr;
  wl_pointer* pointer_ = nullptr;
  bool has_pointer_ = false;
  bool hovered_ = false;
  uint32_t press_serial_ = 0;

  wl_surface* surface_ = nullptr;
  xdg_surface* xdg_ = nullptr;
  xx_pip_v1* pip_ = nullptr;
  bool mapped_ = false;
  double aspect_ = 1;
  int max_width_ = 0, max_height_ = 0;
  int suggested_width_ = 0, suggested_height_ = 0;
  int width_ = 0, height_ = 0;
};
}  // namespace mpv
#endif
