#!/bin/sh
set -eu
stage=${1:?compact or large}
case "$stage" in
  compact) name='Luma Tangle QA Compact'; type=com.apple.CoreSimulator.SimDeviceType.iPhone-SE-3rd-generation; runtime=com.apple.CoreSimulator.SimRuntime.iOS-26-5 ;;
  large) name='Luma Tangle QA Large'; type=com.apple.CoreSimulator.SimDeviceType.iPhone-18-Pro-Max; runtime=com.apple.CoreSimulator.SimRuntime.iOS-27-0 ;;
  *) exit 64 ;;
esac
idfile="Evidence/$stage-device.txt"
if [ -f "$idfile" ]; then
  device=$(cat "$idfile")
else
  device=$(xcrun simctl create "$name" "$type" "$runtime")
  printf '%s\n' "$device" > "$idfile"
fi
shutdown_own() { xcrun simctl shutdown "$device" >/dev/null 2>&1 || true; }
trap shutdown_own EXIT HUP INT TERM
xcodebuild -project LumenWeave.xcodeproj -scheme LumenWeave \
  -destination "platform=iOS Simulator,id=$device" \
  -derivedDataPath DerivedData -parallel-testing-enabled NO \
  -resultBundlePath "Evidence/$stage.xcresult" \
  CODE_SIGNING_ALLOWED=NO test
