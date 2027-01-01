#ifndef PLEZY_LINUX_MPV_VIDEO_WINDOW_H_
#define PLEZY_LINUX_MPV_VIDEO_WINDOW_H_

#include <flutter_linux/flutter_linux.h>
#include <gdk/gdkwayland.h>

namespace mpv {

// The Wayland video plane sits below both the main and PiP windows.
// Before realizing either, make GTK and Flutter preserve the alpha channel
// so that only the controls cover the video.
inline bool EnableVideoPlaneTransparency(GtkWindow* window, FlView* view) {
  GtkWidget* widget = GTK_WIDGET(window);
  if (!GDK_IS_WAYLAND_DISPLAY(gtk_widget_get_display(widget))) return false;

  GdkVisual* visual = gdk_screen_get_rgba_visual(gtk_widget_get_screen(widget));
  if (!visual) {
    g_warning("MPV video plane: no RGBA visual; the video plane would be hidden behind an opaque window");
    return false;
  }
  gtk_widget_set_visual(widget, visual);
  gtk_widget_set_app_paintable(widget, TRUE);
  const GdkRGBA transparent = {0, 0, 0, 0};
  fl_view_set_background_color(view, &transparent);
  return true;
}

}  // namespace mpv
#endif
