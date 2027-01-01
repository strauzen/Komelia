#!/bin/sh
# glxfix lets skiko find a GPU config under XWayland (see glxfix.c); without it drawing falls back to the CPU.
fix=/opt/komelia/lib/libkomelia-glxfix.so
[ -e "$fix" ] && export LD_PRELOAD="$fix${LD_PRELOAD:+:$LD_PRELOAD}"
exec /opt/komelia/bin/Komelia "$@"
