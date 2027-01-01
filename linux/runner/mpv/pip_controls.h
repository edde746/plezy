#ifndef PLEZY_LINUX_MPV_PIP_CONTROLS_H_
#define PLEZY_LINUX_MPV_PIP_CONTROLS_H_

#include <algorithm>

struct _cairo;

namespace mpv {

// Drawing and pointer input share the same coordinates, including when
// the bar shrinks to fit portrait video. Leave the resize edges clear.
struct PipControls {
  enum class Target { kOutside, kBack, kPlayPause, kForward, kMute, kVolume, kReturn };
  static constexpr int kEdge = 8;
  static constexpr int kWidth = 304;
  static constexpr int kHeight = 44;
  static constexpr int kTrackStart = 160;
  static constexpr int kTrackEnd = 244;

  PipControls(int width, int height)
      : scale(
            std::clamp(std::min((width - 2 * kEdge) / double(kWidth), (height - 2 * kEdge) / double(kHeight)), 0., 1.)),
        left((width - kWidth * scale) / 2),
        top(height - kEdge - kHeight * scale) {}

  Target Hit(int x, int y) const {
    if (scale <= 0 || x < left || x >= left + kWidth * scale || y < top || y >= top + kHeight * scale)
      return Target::kOutside;
    const double local = (x - left) / scale;
    if (local < 42) return Target::kBack;
    if (local < 78) return Target::kPlayPause;
    if (local < 116) return Target::kForward;
    if (local < 150) return Target::kMute;
    if (local < 260) return Target::kVolume;
    return Target::kReturn;
  }

  double Volume(int x) const {
    if (scale <= 0) return 0;
    return std::clamp(((x - left) / scale - kTrackStart) / (kTrackEnd - kTrackStart), 0., 1.);
  }

  void Draw(_cairo* cr, Target hover, bool playing, bool can_control, bool can_seek, double volume) const;

  double scale, left, top;
};
}  // namespace mpv
#endif
