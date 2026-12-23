#!/usr/bin/env bash
# Runs ERMaster2 on a virtual screen, so the developer's desktop stays undisturbed.
#   app.sh start [file.erm2|file.erm] [--wm]   Xvfb :99 (+ muffin with --wm), app in the background, waits for its window
#   app.sh shot <file.png>                     screenshot of the whole virtual screen
#   app.sh do <xdotool args…>                  e.g. do mousemove 400 300 click 1 / do key ctrl+s
#   app.sh clip                                prints the clipboard
#   app.sh stop                                stops the app, the window manager and Xvfb started here
set -u
DISPLAY_NO=${ERMASTER2_DISPLAY:-:99}
STATE=${TMPDIR:-/tmp}/ermaster2-run-app
ROOT=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
mkdir -p "$STATE"
export DISPLAY=$DISPLAY_NO

alive() { [ -f "$STATE/$1.pid" ] && kill -0 "$(cat "$STATE/$1.pid")" 2>/dev/null; }

case "${1:-}" in
start)
  shift; file=""; wm=0
  for a in "$@"; do case "$a" in --wm) wm=1 ;; *) file=$(realpath "$a") ;; esac; done
  if ! alive xvfb; then
    Xvfb "$DISPLAY_NO" -screen 0 1600x1000x24 >"$STATE/xvfb.log" 2>&1 & echo $! >"$STATE/xvfb.pid"; sleep 1
  fi
  if [ $wm = 1 ] && ! alive wm; then
    muffin --replace >"$STATE/wm.log" 2>&1 & echo $! >"$STATE/wm.pid"; sleep 2
  fi
  alive app && { echo "app already running (pid $(cat "$STATE/app.pid"))"; exit 0; }
  args=(); [ -n "$file" ] && args=(--args="$file")
  ( cd "$ROOT" && exec ./gradlew -q :app:run "${args[@]}" ) >"$STATE/app.log" 2>&1 & echo $! >"$STATE/app.pid"
  for _ in $(seq 1 180); do
    if xdotool search --onlyvisible --name 'ERMaster2' >/dev/null 2>&1; then
      sleep 2; echo "app window is up on $DISPLAY_NO (log: $STATE/app.log)"
      [ $wm = 0 ] && echo "no window manager: the window sits at (48, 48); click into it first for keyboard focus"
      exit 0
    fi
    alive app || { echo "app exited:"; tail -30 "$STATE/app.log"; exit 1; }
    sleep 1
  done
  echo "no window after 180 s:"; tail -30 "$STATE/app.log"; exit 1 ;;
shot)
  import -window root "${2:?file.png}" && echo "saved $2" ;;
do)
  shift; xdotool "$@" ;;
clip)
  xclip -o -selection clipboard ;;
stop)
  if alive app; then
    pkill -TERM -P "$(cat "$STATE/app.pid")" 2>/dev/null; kill "$(cat "$STATE/app.pid")" 2>/dev/null
    # the Gradle client starts the app in the daemon's child JVM: stop the JVM that owns the window on this display
    for p in $(pgrep -f 'org.ermaster2.app.MainKt'); do
      tr '\0' '\n' </proc/$p/environ 2>/dev/null | grep -qx "DISPLAY=$DISPLAY_NO" && kill "$p"
    done
  fi
  for s in wm xvfb; do alive $s && kill "$(cat "$STATE/$s.pid")"; done
  rm -f "$STATE"/*.pid; echo stopped ;;
*)
  sed -n '2,8p' "$0"; exit 2 ;;
esac
