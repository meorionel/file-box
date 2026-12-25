#!/usr/bin/env bash
# Run outside the Nix build sandbox (mDNS requires network sockets).
set -euo pipefail
exe="$(realpath "${1:-result}/bin/filebox")"
root="$(mktemp -d)"
pid=
cleanup() {
  if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi
  rm -rf "$root"
}
trap cleanup EXIT
export XDG_DATA_HOME="$root/data" XDG_CONFIG_HOME="$root/config"
export FILE_BOX_NO_OPEN=1 FILE_BOX_HTTP_PORT=0 FILE_BOX_TCP_PORT=0
export FILE_BOX_NO_TRAY=1
if [[ "${FILE_BOX_SMOKE_TRAY:-0}" == 1 ]]; then export FILE_BOX_NO_TRAY=0; fi
unset FILE_BOX_MANAGED_AUTOSTART
unset FILE_BOX_DATA_DIR FILE_BOX_STORAGE_DIR FILE_BOX_ASSETS_DIR
cd "$root"
"$exe" --autostart >"$root/log" 2>&1 &
pid=$!
url=
for _ in $(seq 1 100); do
  url="$(grep -oE 'http://127\.0\.0\.1:[0-9]+' "$root/log" | head -n1 || true)"
  if [[ -n "$url" ]]; then break; fi
  if ! kill -0 "$pid" 2>/dev/null; then cat "$root/log"; exit 1; fi
  sleep 0.1
done
if [[ -z "$url" ]]; then cat "$root/log"; exit 1; fi
for route in /api/health / /remote /icon.png /monaco/vs/loader.js; do
  curl -fsS --max-time 10 "$url$route" >/dev/null
done
test -d "$XDG_DATA_HOME/filebox/files"
test -f "$XDG_DATA_HOME/filebox/filebox.sqlite"
if [[ "${FILE_BOX_SMOKE_TRAY:-0}" == 1 ]]; then
  dest="org.kde.StatusNotifierItem-$pid-1"
  for _ in $(seq 1 100); do
    if result="$(gdbus call --session --dest "$dest" --object-path /StatusNotifierItem/Menu --method com.canonical.dbusmenu.GetProperty 2 enabled 2>/dev/null)"; then break; fi
    sleep 0.1
  done
  [[ "${result:-}" == *false* ]]
  gdbus call --session --dest "$dest" --object-path /StatusNotifierItem --method org.freedesktop.DBus.Properties.Get org.kde.StatusNotifierItem IconPixmap >/dev/null
  echo "SNI / DBusMenu: registered, managed autostart disabled"
fi
kill -TERM "$pid"
wait "$pid"
pid=
echo "File Box Nix smoke: HTTP, SPA, icon, Monaco, XDG data and graceful shutdown passed"
