#!/bin/bash
# 가상 아이폰 듀오에서 화면을 찍는다 (Actions 의 맥에서만). 가상 아이폰에는 카메라가 없어 덮임 확인은 못 해 본다.
#   duo.sh <앱> <결과 폴더>
#   SCREENS="widget:0 widget:1" 처럼 주면 그 화면만, WIDTH=1398 이면 바깥 화면만 찍는다 (한 장에 40초쯤 걸린다)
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
# 듀오의 화면은 둘이다: 바깥 1398x2034, 안쪽 2007x2853. 나머지 번호는 외부 모니터 자리라 찍으면 한참 기다린다
IDS=$(xcrun simctl io "$DEV" enumerate 2>/dev/null | awk '/Screen ID:/{id=$3} /Pixel Size:/{gsub(/[{},]/,""); if ($3>1000) print id":"$3}' | sort -u)
echo "화면: $IDS"

xcrun simctl ui "$DEV" appearance dark
xcrun simctl install "$DEV" "$APP" || fail "설치가 안 돼요"
for p in photos location-always camera; do xcrun simctl privacy "$DEV" grant $p $ID || echo "$p 권한은 못 줬어요"; done

# 접고 펼치기는 simctl 에 없어 Simulator 의 메뉴로 해 본다. 못 해도 지금 상태로 찍는다
SIM=$(ls -d "$(xcode-select -p)"/Applications/*.app | grep -iE 'simulator|device' | head -1)
echo "앱: $(ls "$(xcode-select -p)/Applications" | tr '\n' ' ')"
open "$SIM" && sleep 15
PROC=$(basename "$SIM" .app)
menu() { perl -e 'alarm 20; exec @ARGV' osascript -e "tell application \"System Events\" to tell process \"$PROC\" to $1" 2>&1; }
echo "메뉴 줄: $(menu 'get name of menu bar items of menu bar 1')"
echo "Device 메뉴: $(menu 'get name of menu items of menu 1 of menu bar item "Device" of menu bar 1')"

# 보관함이 가득 차 있어도 볼 수 있게 작은 그림을 기록에 글자로 남긴다 (가짜 장소만 나오는 시험 화면). python tools/ci.py pics 폴더
shots() { # $1 = 이름 앞말
  for x in ${SCREENS:-home:0 home:700 settings:0 spot:0 check:0 about:0 widget:0 widget:1 widget:2 widget:3}; do
    xcrun simctl launch "$DEV" $ID -demo armed -screen "${x%:*}" -scroll "${x#*:}" >/dev/null || fail "앱이 안 열려요"
    sleep 4
    for d in $IDS; do
      [ -z "${WIDTH:-}" ] || [ "${d#*:}" = "$WIDTH" ] || continue
      n="$1-${x/:/-}-${d#*:}"
      xcrun simctl io "$DEV" screenshot --display="${d%:*}" "$OUT/$n.png" >/dev/null 2>&1 || { echo "$n 못 찍음"; continue; }
      sips -Z 900 -s format jpeg -s formatOptions 45 "$OUT/$n.png" --out /tmp/p.jpg >/dev/null && echo "@@PIC $n.jpg $(base64 -i /tmp/p.jpg | tr -d '\n')"
    done
    xcrun simctl terminate "$DEV" $ID
  done
}
shots now
for m in Fold Unfold "Toggle Fold" Close Open "Fold Device" "Unfold Device"; do
  R=$(menu "click menu item \"$m\" of menu 1 of menu bar item \"Device\" of menu bar 1") || continue
  echo "메뉴 '$m': $R"; sleep 5; shots after; break
done
# 위젯: 앱에 들어 있나, 아이폰이 불러 봤나, 앱이 함께 쓰는 칸에 상태를 적었나 (가짜 장소만 있다)
find "$APP/PlugIns" -maxdepth 1 -name '*.appex' | grep . || fail "위젯이 앱에 없어요"
GROUP=$(xcrun simctl get_app_container "$DEV" $ID groups | awk '/lenssticker/{print $NF}')
[ -d "$GROUP" ] || fail "함께 쓰는 칸이 없어요: $(xcrun simctl get_app_container "$DEV" $ID groups 2>&1 | head -3 | tr '\n' ' ')"
echo "앞에서 건넨 것: $(ls "$GROUP" | tr '\n' ' ')"
rm -f "$GROUP/glance.json"
T=$(date +%s)
xcrun simctl launch "$DEV" $ID -demo armed >/dev/null
for i in $(seq 60); do [ -s "$GROUP/glance.json" ] && break; sleep 0.5; done
[ -s "$GROUP/glance.json" ] || fail "앱이 위젯에 상태를 안 건넸어요. 칸에 있는 것: $(ls "$GROUP" | tr '\n' ' ')"
echo "::notice::앱을 연 지 $(($(date +%s) - T))초 만에 위젯에 건넸어요"
python3 -c 'import json, sys; g = json.load(open(sys.argv[1])); s = g["snap"]; print("::notice::위젯에 건넨 것: 뗌", s["armed"], "장소", len(s["spots"]), "좌표 지움", all(x["lat"] == 0 and x["lng"] == 0 for x in s["spots"]), "기록", len(s["log"]))' "$GROUP/glance.json"
xcrun simctl spawn "$DEV" log show --style compact --last 10m --predicate 'process == "LensStickerWidget" OR (process == "chronod" AND eventMessage CONTAINS "lenssticker")' 2>/dev/null | cut -c1-220 | head -25
ls "$OUT" | grep -q now || fail "화면을 하나도 못 찍었어요"
