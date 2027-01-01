#include "pip_controls.h"

#include <cairo.h>
#include <glib.h>

namespace mpv {

void PipControls::Draw(cairo_t* cr, Target hover, bool playing, bool can_control, bool can_seek, double volume) const {
  if (scale <= 0) return;
  cairo_translate(cr, left, top);
  cairo_scale(cr, scale, scale);
  cairo_set_line_cap(cr, CAIRO_LINE_CAP_ROUND);
  cairo_set_line_join(cr, CAIRO_LINE_JOIN_ROUND);
  cairo_translate(cr, 0, kHeight / 2);
  cairo_set_source_rgba(cr, 0.04, 0.04, 0.05, 0.86);
  cairo_set_line_width(cr, kHeight);
  cairo_move_to(cr, kHeight / 2, 0);
  cairo_line_to(cr, kWidth - kHeight / 2, 0);
  cairo_stroke(cr);

  auto button = [&](Target target, double x, bool enabled = true) {
    if (hover == target && enabled) {
      cairo_set_source_rgba(cr, 1, 1, 1, 0.18);
      cairo_arc(cr, x, 0, 16, 0, 2 * G_PI);
      cairo_fill(cr);
    }
    cairo_set_source_rgba(cr, 1, 1, 1, enabled ? 1 : 0.4);
    cairo_set_line_width(cr, 2);
  };
  auto triangle = [&](double x, double direction, double size) {
    cairo_move_to(cr, x - direction * size * 0.75, -size);
    cairo_line_to(cr, x + direction * size * 0.85, 0);
    cairo_line_to(cr, x - direction * size * 0.75, size);
    cairo_fill(cr);
  };
  for (int direction : {-1, 1}) {
    const int x = 60 + 36 * direction;
    button(direction < 0 ? Target::kBack : Target::kForward, x, can_seek);
    triangle(x - 4, direction, 6);
    triangle(x + 4, direction, 6);
  }
  button(Target::kPlayPause, 60, can_control);
  if (playing) {
    cairo_rectangle(cr, 53, -8, 5, 16);
    cairo_rectangle(cr, 62, -8, 5, 16);
    cairo_fill(cr);
  } else {
    triangle(61, 1, 9);
  }
  button(Target::kMute, 134);
  cairo_rectangle(cr, 124, -3, 5, 6);
  cairo_move_to(cr, 127, 0);
  cairo_line_to(cr, 133, -7);
  cairo_line_to(cr, 133, 7);
  cairo_fill(cr);
  if (volume > 0) {
    cairo_arc(cr, 133, 0, 5, -0.75, 0.75);
    cairo_stroke(cr);
    if (volume > 0.5) cairo_arc(cr, 133, 0, 9, -0.75, 0.75);
  } else {
    cairo_move_to(cr, 137, -3);
    cairo_line_to(cr, 143, 3);
    cairo_move_to(cr, 137, 3);
    cairo_line_to(cr, 143, -3);
  }
  cairo_stroke(cr);
  const double thumb = kTrackStart + (kTrackEnd - kTrackStart) * volume;
  cairo_set_line_width(cr, 4);
  cairo_set_source_rgba(cr, 1, 1, 1, 0.3);
  cairo_move_to(cr, kTrackStart, 0);
  cairo_line_to(cr, kTrackEnd, 0);
  cairo_stroke(cr);
  cairo_set_source_rgb(cr, 1, 1, 1);
  cairo_move_to(cr, kTrackStart, 0);
  cairo_line_to(cr, thumb, 0);
  cairo_stroke(cr);
  cairo_arc(cr, thumb, 0, hover == Target::kVolume ? 7 : 5, 0, 2 * G_PI);
  cairo_fill(cr);

  button(Target::kReturn, 280);
  cairo_rectangle(cr, 271, -7, 18, 14);
  cairo_stroke(cr);
  cairo_rectangle(cr, 280, 0, 6, 4);
  cairo_fill(cr);
}

}  // namespace mpv
