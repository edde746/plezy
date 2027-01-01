#include "wayland_pip.h"

#include <gdk/gdkwayland.h>
#include <linux/input-event-codes.h>

#include <utility>

#include "plane_geometry.h"
#include "video_window.h"
#include "xdg-shell-client-protocol.h"
#include "xx-pip-v1-client-protocol.h"

namespace mpv {

WaylandPip::WaylandPip(GdkDisplay* display, std::function<void()> changed, std::function<void(bool)> hover_changed)
    : changed_(std::move(changed)), hover_changed_(std::move(hover_changed)) {
  if (!GDK_IS_WAYLAND_DISPLAY(display)) return;
  registry_ = wl_display_get_registry(gdk_wayland_display_get_wl_display(display));
  static const wl_registry_listener listener = {Global, GlobalRemoved};
  wl_registry_add_listener(registry_, &listener, this);
}

WaylandPip::~WaylandPip() {
  Close();
  if (seat_) wl_seat_destroy(seat_);
  if (shell_) xx_pip_shell_v1_destroy(shell_);
  if (wm_) xdg_wm_base_destroy(wm_);
  if (registry_) wl_registry_destroy(registry_);
}

void WaylandPip::Global(void* data, wl_registry* registry, uint32_t name, const char* interface, uint32_t version) {
  auto* self = static_cast<WaylandPip*>(data);
  if (g_str_equal(interface, xx_pip_shell_v1_interface.name)) {
    self->shell_name_ = name;
    self->shell_ = static_cast<xx_pip_shell_v1*>(wl_registry_bind(registry, name, &xx_pip_shell_v1_interface, 1));
  } else if (g_str_equal(interface, xdg_wm_base_interface.name)) {
    self->wm_ = static_cast<xdg_wm_base*>(wl_registry_bind(registry, name, &xdg_wm_base_interface, 1));
    static const xdg_wm_base_listener listener = {
        [](void*, xdg_wm_base* wm, uint32_t serial) { xdg_wm_base_pong(wm, serial); }};
    xdg_wm_base_add_listener(self->wm_, &listener, self);
  } else if (g_str_equal(interface, wl_seat_interface.name) && !self->seat_ && version >= 3) {
    self->seat_name_ = name;
    self->seat_ = static_cast<wl_seat*>(wl_registry_bind(registry, name, &wl_seat_interface, 3));
    static const wl_seat_listener listener = {
        [](void* data, wl_seat*, uint32_t caps) {
          auto* self = static_cast<WaylandPip*>(data);
          self->has_pointer_ = caps & WL_SEAT_CAPABILITY_POINTER;
          self->SetPointer(self->mapped_ && self->has_pointer_);
        },
        [](void*, wl_seat*, const char*) {}};
    wl_seat_add_listener(self->seat_, &listener, self);
  }
}

void WaylandPip::GlobalRemoved(void* data, wl_registry*, uint32_t name) {
  auto* self = static_cast<WaylandPip*>(data);
  if (self->shell_ && name == self->shell_name_) {
    self->Close();
    xx_pip_shell_v1_destroy(self->shell_);
    self->shell_ = nullptr;
  }
  if (self->seat_ && name == self->seat_name_) {
    self->SetPointer(false);
    self->has_pointer_ = false;
    wl_seat_destroy(self->seat_);
    self->seat_ = nullptr;
  }
}

bool WaylandPip::Open(FlView* view, int width, int height) {
  if (!view || !supported() || surface_) return false;
  aspect_ = width > 0 && height > 0 ? static_cast<double>(width) / height : 16.0 / 9;
  suggested_width_ = suggested_height_ = 0;
  width_ = height_ = max_width_ = max_height_ = 0;
  // Let GTK own the surface, but assign the PiP role before GTK maps it.
  // The second Flutter view shares the player's engine and widget tree.
  window_ = gtk_window_new(GTK_WINDOW_POPUP);
  gtk_window_set_decorated(GTK_WINDOW(window_), FALSE);
  view_ = fl_view_new_for_engine(fl_view_get_engine(view));
  gtk_container_add(GTK_CONTAINER(window_), GTK_WIDGET(view_));
  if (!EnableVideoPlaneTransparency(GTK_WINDOW(window_), view_)) {
    gtk_widget_destroy(window_);
    window_ = nullptr;
    view_ = nullptr;
    return false;
  }
  // The PiP window may move between outputs without a resize or a new
  // video rect from the main Flutter view.
  g_signal_connect(
      window_, "notify::scale-factor", G_CALLBACK(+[](GtkWidget*, GParamSpec*, gpointer data) {
        auto* self = static_cast<WaylandPip*>(data);
        if (self->mapped_) self->changed_();
      }),
      this);
  gtk_widget_realize(window_);
  GdkWindow* gdk_window = gtk_widget_get_window(window_);
  gdk_wayland_window_set_use_custom_surface(gdk_window);
  surface_ = gdk_wayland_window_get_wl_surface(gdk_window);
  xdg_ = xdg_wm_base_get_xdg_surface(wm_, surface_);
  pip_ = xx_pip_shell_v1_get_pip(shell_, xdg_);
  static const xx_pip_v1_listener listener = {
      [](void* data, xx_pip_v1*) { static_cast<WaylandPip*>(data)->Close(); },
      [](void* data, xx_pip_v1*, int width, int height) {
        auto* self = static_cast<WaylandPip*>(data);
        self->max_width_ = width;
        self->max_height_ = height;
      },
      [](void* data, xx_pip_v1*, int width, int height) {
        auto* self = static_cast<WaylandPip*>(data);
        self->suggested_width_ = width;
        self->suggested_height_ = height;
      }};
  xx_pip_v1_add_listener(pip_, &listener, this);
  static const xdg_surface_listener configure = {
      [](void* data, xdg_surface*, uint32_t serial) { static_cast<WaylandPip*>(data)->Configure(serial); }};
  xdg_surface_add_listener(xdg_, &configure, this);
  xx_pip_v1_set_app_id(pip_, APPLICATION_ID);
  if (auto* origin = ParentSurface(GTK_WIDGET(view))) xx_pip_v1_set_origin(pip_, origin);
  wl_surface_commit(surface_);
  return true;
}

void WaylandPip::Configure(uint32_t serial) {
  xdg_surface_ack_configure(xdg_, serial);
  // A single-edge drag can leave the other dimension unchanged. Let
  // that dimension grow with the video instead of capping the resize.
  int w = suggested_width_;
  int h = suggested_height_;
  if (mapped_ && w == width_ && h != height_) w = 0;
  if (mapped_ && h == height_ && w != width_) h = 0;
  const auto size = PipSize(aspect_, w, h, max_width_, max_height_);
  width_ = size.first;
  height_ = size.second;

  xdg_surface_set_window_geometry(xdg_, 0, 0, width_, height_);
  gtk_window_resize(GTK_WINDOW(window_), width_, height_);
  if (!mapped_) gtk_widget_show_all(window_);
  mapped_ = true;
  SetPointer(has_pointer_);
  changed_();
}

void WaylandPip::Close() {
  if (!surface_) return;
  mapped_ = false;
  SetPointer(false);
  xx_pip_v1_destroy(pip_);
  xdg_surface_destroy(xdg_);
  gtk_widget_destroy(window_);
  window_ = nullptr;
  view_ = nullptr;
  surface_ = nullptr;
  changed_();
}

// Flutter can miss MouseRegion exits when the pointer leaves the entire view.
void WaylandPip::SetHovered(bool hovered) {
  if (hovered_ == hovered) return;
  hovered_ = hovered;
  hover_changed_(hovered);
}

// GTK dispatches clicks to Flutter but doesn't expose the grab serial
// needed by xx_pip_v1. Keep it only while the primary button is down.
void WaylandPip::SetPointer(bool available) {
  if (!available) {
    if (pointer_) wl_pointer_release(pointer_);
    pointer_ = nullptr;
    SetHovered(false);
    press_serial_ = 0;
    return;
  }
  if (pointer_) return;
  pointer_ = wl_seat_get_pointer(seat_);
  static const wl_pointer_listener listener = [] {
    wl_pointer_listener events{};
    events.enter = [](void* data, wl_pointer*, uint32_t, wl_surface* surface, wl_fixed_t, wl_fixed_t) {
      auto* self = static_cast<WaylandPip*>(data);
      self->SetHovered(surface == self->surface_);
    };
    events.leave = [](void* data, wl_pointer*, uint32_t, wl_surface*) {
      static_cast<WaylandPip*>(data)->SetHovered(false);
    };
    events.motion = [](void*, wl_pointer*, uint32_t, wl_fixed_t, wl_fixed_t) {};
    events.button = [](void* data, wl_pointer*, uint32_t serial, uint32_t, uint32_t button, uint32_t state) {
      auto* self = static_cast<WaylandPip*>(data);
      if (button == BTN_LEFT)
        self->press_serial_ = self->hovered_ && state == WL_POINTER_BUTTON_STATE_PRESSED ? serial : 0;
    };
    events.axis = [](void*, wl_pointer*, uint32_t, uint32_t, wl_fixed_t) {};
    return events;
  }();
  wl_pointer_add_listener(pointer_, &listener, this);
}

void WaylandPip::BeginDrag(int x, int y) {
  if (!mapped_ || !press_serial_) return;
  const auto serial = std::exchange(press_serial_, 0);
  constexpr int edge = 8;
  uint32_t edges = 0;
  if (x < edge)
    edges |= XX_PIP_V1_RESIZE_EDGE_LEFT;
  else if (x >= width_ - edge)
    edges |= XX_PIP_V1_RESIZE_EDGE_RIGHT;
  if (y < edge)
    edges |= XX_PIP_V1_RESIZE_EDGE_TOP;
  else if (y >= height_ - edge)
    edges |= XX_PIP_V1_RESIZE_EDGE_BOTTOM;
  if (edges)
    xx_pip_v1_resize(pip_, seat_, serial, edges);
  else
    xx_pip_v1_move(pip_, seat_, serial);
}

}  // namespace mpv
