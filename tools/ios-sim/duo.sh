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
echo "== 화면 목록"; xcrun simctl io "$DEV" enumerate 2>&1 | head -120
echo "== 찍는 법"; xcrun simctl io "$DEV" screenshot --help 2>&1 | head -40

xcrun simctl ui "$DEV" appearance dark
xcrun simctl install "$DEV" "$APP" || fail "설치가 안 돼요"
for p in photos location-always camera; do xcrun simctl privacy "$DEV" grant $p $ID || echo "$p 권한은 못 줬어요"; done

# 접고 펼치기는 simctl 에 없어 Simulator 의 메뉴로 해 본다. 못 해도 지금 상태로 찍는다
menu() { osascript -e "tell application \"System Events\" to tell process \"Simulator\" to $1" 2>&1; }
open -a Simulator --args -CurrentDeviceUDID "$DEV"; sleep 12
echo "== 메뉴"; menu 'get name of menu items of menu 1 of menu bar item "Device" of menu bar 1' | head -5

ways() { printf '%s\n' "" --display=internal --display=external; xcrun simctl io "$DEV" enumerate 2>/dev/null | sed -n 's/.*Screen ID: *\([0-9][0-9]*\).*/--display=\1/p' | sort -u; }
shots() { # $1 = 이름 앞말
  for x in home:0 home:700 settings:0 spot:0 check:0 about:0; do
    xcrun simctl launch "$DEV" $ID -demo armed -screen "${x%:*}" -scroll "${x#*:}" >/dev/null || fail "앱이 안 열려요"
    sleep 4
    ways | sort -u | while read -r w; do
      f="$OUT/$1-${x/:/-}${w:+-${w#--display=}}.png"
      E=$(xcrun simctl io "$DEV" screenshot $w "$f" 2>&1) || echo "[$w] $(echo "$E" | tail -1)"
    done
    xcrun simctl terminate "$DEV" $ID
  done
}
shots now
for m in Fold Unfold "Toggle Fold" Close Open; do
  R=$(menu "click menu item \"$m\" of menu 1 of menu bar item \"Device\" of menu bar 1") || continue
  echo "메뉴 '$m': $R"; sleep 5; shots "$(echo "$m" | tr -d ' ' | tr A-Z a-z)"; break
done

# 보관함이 가득 차 있어도 볼 수 있게 작은 그림을 기록에 글자로 남긴다 (가짜 장소만 나오는 시험 화면). python tools/ci.py pics 폴더
cd "$OUT" && ls | grep -q . || fail "화면을 하나도 못 찍었어요"
SEEN=""
for f in *.png; do
  H=$(md5 -q "$f"); case "$SEEN" in *$H*) continue;; esac; SEEN="$SEEN $H"
  echo "$f $(sips -g pixelWidth -g pixelHeight "$f" | awk '/pixel/{printf "%s ", $2}')"
  sips -Z 900 -s format jpeg -s formatOptions 45 "$f" --out "/tmp/p.jpg" >/dev/null && echo "@@PIC ${f%.png}.jpg $(base64 -i /tmp/p.jpg | tr -d '\n')"
done
