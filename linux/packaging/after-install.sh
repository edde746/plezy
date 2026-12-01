#!/bin/bash
chmod +x /usr/bin/plezy /opt/plezy/plezy
if [[ -f /opt/plezy/lib/crashpad_handler ]]; then
    chmod +x /opt/plezy/lib/crashpad_handler
fi

if command -v gtk-update-icon-cache &> /dev/null; then
    gtk-update-icon-cache -f -t /usr/share/icons/hicolor || true
fi

if command -v update-desktop-database &> /dev/null; then
    update-desktop-database /usr/share/applications || true
fi
