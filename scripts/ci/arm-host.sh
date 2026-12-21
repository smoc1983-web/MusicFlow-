#!/usr/bin/env bash
# Ubuntu ARM hosted runner. Only Google's two desktop SDK tools use x86 translation.
set -euo pipefail
test "$(uname -m)" = aarch64
test "$GITHUB_REPOSITORY" = smoc1983-web/MusicFlow-
test "$GITHUB_REF" = refs/heads/main
test "$GITHUB_EVENT_NAME" = push
test "$RUNNER_ENVIRONMENT" = github-hosted

if [[ "$1" == sdk ]]; then
  sudo apt-get update -qq >/dev/null
  sudo apt-get install -y --no-install-recommends adb qemu-user zstd >/dev/null
  cd "$RUNNER_TEMP"
  curl -fsSL --retry 3 https://dl.google.com/android/repository/build-tools_r36_linux.zip -o sdk.zip
  echo '5d9ac77fb6ff43d9da518a337b4fcf8f9097113df531d99ccefe80ef7ce8250b  sdk.zip' | sha256sum -c -
  unzip -q sdk.zip
  root="$RUNNER_TEMP/sdk"
  bin="$root/build-tools/36.0.0"
  mkdir -p "$bin"
  # Extract only the amd64 runtime libraries. Never run this container.
  id=$(docker create --platform linux/amd64 ubuntu@sha256:2cdbdced2e493da98397988c0b9d4da21e8d4e4294a9bda51ee17d2df95e246a /bin/true)
  docker cp "$id:/usr/lib/x86_64-linux-gnu" "$root/amd64"
  docker rm "$id"
  for tool in aapt zipalign; do
    cat > "$bin/$tool" <<'EOF'
#!/usr/bin/env bash
set -eu
lib="$ANDROID_HOME/amd64"
sdk="$RUNNER_TEMP/android-16"
exec qemu-x86_64 "$lib/ld-linux-x86-64.so.2" --library-path "$sdk/lib64:$lib" "$sdk/${0##*/}" "$@"
EOF
  done
  printf '%s\n' '#!/bin/sh' 'exec java -jar "$RUNNER_TEMP/android-16/lib/apksigner.jar" "$@"' > "$bin/apksigner"
  chmod +x "$bin/"*
  ANDROID_HOME="$root" "$bin/aapt" version
  "$bin/apksigner" version
  echo "ANDROID_HOME=$root" >> "$GITHUB_ENV"
  exit 0
fi
test "$1" = boot
if ! sudo modprobe binder_linux devices="binder,hwbinder,vndbinder"; then
  sudo apt-get install -y --no-install-recommends linux-modules-extra-$(uname -r) >/dev/null
  sudo modprobe binder_linux devices="binder,hwbinder,vndbinder"
fi
docker run -d --rm --privileged --name mf-android -p 127.0.0.1:5555:5555 \
  redroid/redroid@sha256:46478a567194aed24cd0877d4434a9e58b534d4aad30931eb21999a52f2ce131 \
  androidboot.use_memfd=true androidboot.redroid_gpu_mode=guest androidboot.redroid_fps=30 androidboot.redroid_width=720 androidboot.redroid_height=1280 androidboot.redroid_dpi=320
for i in {1..50}; do
  adb connect 127.0.0.1:5555 >/dev/null 2>&1 || true
  if [[ "$(timeout 5 adb -s 127.0.0.1:5555 shell getprop sys.boot_completed 2>/dev/null)" = "1" ]]; then
    adb -s 127.0.0.1:5555 shell getprop ro.product.cpu.abi
    adb -s 127.0.0.1:5555 shell wm size
    exit 0
  fi
  sleep 3
done
docker ps --format '{{.Status}}'
exit 1
