#!/bin/bash
# 가상 아이폰 듀오에서 화면을 찍는다 (Actions 의 맥에서만). 가상 아이폰에는 카메라가 없어 덮임 확인은 못 해 본다.
#   duo.sh <앱> <결과 폴더>
set -uo pipefail
APP=$1 OUT=$2 ID=com.khuvdmingu.lenssticker
mkdir -p "$OUT"
fail() { echo "::error::$*"; exit 1; }

# 앱이 글자로 적어 둔 카메라 이름이 Apple 것과 같은지
cat > /tmp/names.swift <<'S'
import AVFoundation
print(AVCaptureDevice.DeviceType.builtInOuterUltraWideCamera.rawValue)
print(AVCaptureDevice.DeviceType.builtInInnerUltraWideCamera.rawValue)
S
SDK=$(xcrun --sdk iphonesimulator --show-sdk-path)
xcrun swiftc -sdk "$SDK" -target arm64-apple-ios27.1-simulator /tmp/names.swift -o /tmp/names || fail "카메라 이름을 못 컴파일했어요"

DEV=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
ds = [(rt, d["udid"]) for rt, l in json.load(sys.stdin)["devices"].items() for d in l if "Duo" in d["name"]]
print(sorted(ds)[0][1] if ds else "")')
[ -n "$DEV" ] || fail "가상 아이폰 듀오가 없어요"
xcrun simctl bootstatus "$DEV" -b >/dev/null || fail "안 켜져요"
xcrun simctl list devices | grep "$DEV"
NAMES=$(xcrun simctl spawn "$DEV" /tmp/names)
echo "$NAMES"
[ "$NAMES" = $'AVCaptureDeviceTypeBuiltInOuterUltraWideCamera\nAVCaptureDeviceTypeBuiltInInnerUltraWideCamera' ] || fail "카메라 이름이 달라요"
echo "화면들:"; xcrun simctl io "$DEV" enumerate | grep -iE 'class|display|size|name' | head -40
xcrun simctl help 2>&1 | grep -iE 'fold|pose|hinge|posture' || echo "simctl 에는 접기 명령이 없어요"

xcrun simctl ui "$DEV" appearance dark
xcrun simctl install "$DEV" "$APP" || fail "설치가 안 돼요"
for p in photos location-always camera; do xcrun simctl privacy "$DEV" grant $p $ID || echo "$p 권한은 못 줬어요"; done
for x in home:0 home:700 settings:0 spot:0 check:0 about:0; do
  xcrun simctl launch "$DEV" $ID -demo armed -screen "${x%:*}" -scroll "${x#*:}" >/dev/null || fail "앱이 안 열려요"
  sleep 4
  for d in internal external; do xcrun simctl io "$DEV" screenshot --display=$d "$OUT/duo-${x/:/-}-$d.png" >/dev/null 2>&1 || true; done
  xcrun simctl terminate "$DEV" $ID
done
ls "$OUT" | grep duo || fail "화면을 하나도 못 찍었어요"
