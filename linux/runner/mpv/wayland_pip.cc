#include "wayland_pip.h"

#include <gdk/gdkwayland.h>
#include <linux/input-event-codes.h>
#include <sys/mman.h>
#include <unistd.h>

#include <utility>

#include "plane_geometry.h"
#include "xdg-shell-client-protocol.h"
#include "xx-pip-v1-client-protocol.h"

namespace mpv {
using Target = PipControls::Target;

WaylandPip::WaylandPip(GdkDisplay* display, std::function<void()> changed, Action action)
    : changed_(std::move(changed)), action_(std::move(action)) {
  if (!GDK_IS_WAYLAND_DISPLAY(display)) return;
  compositor_ = gdk_wayland_display_get_wl_compositor(display);
  registry_ = wl_display_get_registry(gdk_wayland_display_get_wl_display(display));
  static const wl_registry_listener listener = {Global, GlobalRemoved};
  wl_registry_add_listener(registry_, &listener, this);
}

WaylandPip::~WaylandPip() {
  Close();
  if (seat_) wl_seat_destroy(seat_);
  if (shell_) xx_pip_shell_v1_destroy(shell_);
  if (wm_) xdg_wm_base_destroy(wm_);
  if (shm_) wl_shm_destroy(shm_);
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
  } else if (g_str_equal(interface, wl_shm_interface.name)) {
    self->shm_ = static_cast<wl_shm*>(wl_registry_bind(registry, name, &wl_shm_interface, 1));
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

bool WaylandPip::Open(GtkWidget* view, int width, int height) {
  if (!supported() || surface_) return false;
  aspect_ = width > 0 && height > 0 ? static_cast<double>(width) / height : 16.0 / 9;
  suggested_width_ = suggested_height_ = 0;
  width_ = height_ = max_width_ = max_height_ = 0;
  surface_ = wl_compositor_create_surface(compositor_);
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
  GdkWindow* window = gtk_widget_get_window(gtk_widget_get_toplevel(view));
  if (window) {
    wl_surface* origin = gdk_wayland_window_get_wl_surface(window);
    if (origin) xx_pip_v1_set_origin(pip_, origin);
  }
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
  if (!Paint()) return Close();
  mapped_ = true;
  SetPointer(has_pointer_);
  changed_();
}

void WaylandPip::UpdateControls(bool playing, bool can_control, bool can_seek, double volume) {
  playing_ = playing;
  can_control_ = can_control;
  can_seek_ = can_seek;
  volume_ = std::clamp(volume, 0., 1.);
  if (hovered_ && !dragging_volume_) Paint();
}

// The transparent parent carries only the controls. Fresh, zero-filled
// storage keeps the background clear without copying the video or writing
// to a buffer still in use by the compositor.
bool WaylandPip::Paint() {
  const int bytes = width_ * height_ * 4;
  int fd = memfd_create("plezy-pip", MFD_CLOEXEC);
  if (fd < 0) return false;
  if (ftruncate(fd, bytes) != 0) {
    close(fd);
    return false;
  }
  if (hovered_) {
    void* pixels = mmap(nullptr, bytes, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if (pixels == MAP_FAILED) {
      close(fd);
      return false;
    }
    cairo_surface_t* image = cairo_image_surface_create_for_data(
        static_cast<unsigned char*>(pixels), CAIRO_FORMAT_ARGB32, width_, height_, width_ * 4);
    cairo_t* cr = cairo_create(image);
    const PipControls bar(width_, height_);
    bar.Draw(
        cr, dragging_volume_ ? Target::kVolume : bar.Hit(x_, y_), playing_, can_control_, can_seek_,
        dragging_volume_ ? bar.Volume(x_) : volume_);
    cairo_destroy(cr);
    cairo_surface_destroy(image);
    munmap(pixels, bytes);
  }
  wl_shm_pool* pool = wl_shm_create_pool(shm_, fd, bytes);
  close(fd);
  wl_buffer* buffer = wl_shm_pool_create_buffer(pool, 0, width_, height_, width_ * 4, WL_SHM_FORMAT_ARGB8888);
  wl_shm_pool_destroy(pool);
  wl_surface_attach(surface_, buffer, 0, 0);
  wl_surface_damage(surface_, 0, 0, width_, height_);
  wl_surface_commit(surface_);
  wl_buffer_destroy(buffer);
  return true;
}

void WaylandPip::Close() {
  if (!surface_) return;
  mapped_ = false;
  SetPointer(false);
  xx_pip_v1_destroy(pip_);
  xdg_surface_destroy(xdg_);
  wl_surface_destroy(surface_);
  surface_ = nullptr;
  changed_();
}

// GTK owns input for the main window. Listen separately for the serial
// required to move or resize the custom shell surface.
void WaylandPip::SetPointer(bool available) {
  if (!available) {
    if (pointer_) wl_pointer_release(pointer_);
    pointer_ = nullptr;
    if (mapped_ && hovered_) {
      hovered_ = false;
      Paint();
    }
    hovered_ = dragging_volume_ = false;
    return;
  }
  if (pointer_) return;
  pointer_ = wl_seat_get_pointer(seat_);
  static const wl_pointer_listener listener = [] {
    wl_pointer_listener events{};
    events.enter = [](void* data, wl_pointer*, uint32_t, wl_surface* surface, wl_fixed_t x, wl_fixed_t y) {
      auto* self = static_cast<WaylandPip*>(data);
      self->hovered_ = self->mapped_ && surface == self->surface_;
      if (self->hovered_) {
        self->x_ = wl_fixed_to_int(x);
        self->y_ = wl_fixed_to_int(y);
        self->Paint();
      }
    };
    events.leave = [](void* data, wl_pointer*, uint32_t, wl_surface*) {
      auto* self = static_cast<WaylandPip*>(data);
      if (!self->hovered_) return;
      self->hovered_ = self->dragging_volume_ = false;
      self->Paint();
    };
    events.motion = [](void* data, wl_pointer*, uint32_t, wl_fixed_t x, wl_fixed_t y) {
      auto* self = static_cast<WaylandPip*>(data);
      if (self->hovered_) self->Motion(wl_fixed_to_int(x), wl_fixed_to_int(y));
    };
    events.button = [](void* data, wl_pointer*, uint32_t serial, uint32_t, uint32_t button, uint32_t state) {
      auto* self = static_cast<WaylandPip*>(data);
      if (!self->hovered_) return;
      if (state == WL_POINTER_BUTTON_STATE_PRESSED) {
        self->Press(serial, button);
      } else if (button == BTN_LEFT && self->dragging_volume_) {
        self->dragging_volume_ = false;
        self->volume_ = PipControls(self->width_, self->height_).Volume(self->x_);
        self->action_("commitVolume", self->volume_);
        self->Paint();
      }
    };
    events.axis = [](void*, wl_pointer*, uint32_t, uint32_t, wl_fixed_t) {};
    return events;
  }();
  wl_pointer_add_listener(pointer_, &listener, this);
}

void WaylandPip::Motion(int x, int y) {
  const PipControls bar(width_, height_);
  const auto previous = bar.Hit(x_, y_);
  const bool volume_changed = dragging_volume_ && x_ != x;
  x_ = x;
  y_ = y;
  if (volume_changed) action_("previewVolume", bar.Volume(x));
  if (volume_changed || previous != bar.Hit(x, y)) Paint();
}

void WaylandPip::Press(uint32_t serial, uint32_t button) {
  if (button == BTN_RIGHT) return Close();
  if (button != BTN_LEFT) return;
  const PipControls bar(width_, height_);
  switch (bar.Hit(x_, y_)) {
    case Target::kPlayPause:
      if (can_control_) action_("togglePlayback", 0);
      return;
    case Target::kBack:
      if (can_seek_) action_("skipBack", 0);
      return;
    case Target::kForward:
      if (can_seek_) action_("skipForward", 0);
      return;
    case Target::kMute:
      return action_("toggleMute", 0);
    case Target::kVolume:
      dragging_volume_ = true;
      action_("previewVolume", bar.Volume(x_));
      Paint();
      return;
    case Target::kReturn:
      return Close();
    case Target::kOutside:
      break;
  }
  constexpr int edge = PipControls::kEdge;
  uint32_t edges = 0;
  if (x_ < edge)
    edges |= XX_PIP_V1_RESIZE_EDGE_LEFT;
  else if (x_ >= width_ - edge)
    edges |= XX_PIP_V1_RESIZE_EDGE_RIGHT;
  if (y_ < edge)
    edges |= XX_PIP_V1_RESIZE_EDGE_TOP;
  else if (y_ >= height_ - edge)
    edges |= XX_PIP_V1_RESIZE_EDGE_BOTTOM;
  if (edges)
    xx_pip_v1_resize(pip_, seat_, serial, edges);
  else
    xx_pip_v1_move(pip_, seat_, serial);
}

}  // namespace mpv
