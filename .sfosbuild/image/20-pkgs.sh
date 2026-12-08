#!/bin/sh
set -eu

zypper install -y golang flutter-sfos-3.47.7 flutter-sfos-3.47.7-devel

ln -sfn /usr/share/flutter-sfos/3.47.7/flutter-elinux/bin/flutter-elinux /usr/bin/flutter
ln -sfn /usr/share/flutter-sfos/3.47.7/sdk/bin/dart /usr/bin/dart