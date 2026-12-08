#!/bin/sh
export LD_LIBRARY_PATH=/usr/share/plezy/lib:/usr/lib64/flutter-sfos/3.47.7
exec /usr/share/plezy/plezy --bundle=/usr/share/plezy --fullscreen --onscreen-keyboard --title="Plezy"
