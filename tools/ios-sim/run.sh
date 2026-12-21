#!/bin/bash
# 가상 아이폰에서 화면을 찍고, 가짜 길을 걸어 보며 알림 순서를 확인한다 (Actions 의 맥에서만).
# 진짜 회사 지점은 쓰지 않고 출력하지 않는다. 지점은 Demo.swift 의 '시험 ○○' 다섯 곳.
#   run.sh <앱> <결과 폴더>
set -uo pipefail
APP=$1 OUT=$2 ID=com.khuvdmingu.lenssticker HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"
step() { echo "== $* (${SECONDS}초)"; }
fail() { echo "::error::$*"; exit 1; }

step "가상 아이폰 켜기"
DEV=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
ds = [(rt, d["name"], d["udid"]) for rt, l in json.load(sys.stdin)["devices"].items() if "iOS" in rt for d in l if d["name"].startswith("iPhone")]
key = lambda x: [int(n) for n in x[0].split("iOS-")[1].split("-")]
top = max(map(key, ds))
ds = [d for d in ds if key(d) == top]
print(next((d for d in ds if "Pro" in d[1] and "Max" not in d[1]), ds[0])[2])')
[ -n "$DEV" ] || fail "가상 아이폰이 없어요"
xcrun simctl bootstatus "$DEV" -b >/dev/null || fail "안 켜져요"
xcrun simctl list devices | grep "$DEV"
xcrun simctl ui "$DEV" appearance dark
xcrun simctl status_bar "$DEV" override --time 9:41 --batteryState charged --batteryLevel 100 || true
xcrun simctl install "$DEV" "$APP" || fail "설치가 안 돼요"
for p in photos location-always camera; do xcrun simctl privacy "$DEV" grant $p $ID || echo "$p 권한은 못 줬어요"; done
DATA=$(xcrun simctl get_app_container "$DEV" $ID data)
STATE="$DATA/Library/Application Support/state.json"
shot() { xcrun simctl io "$DEV" screenshot "$OUT/$1.png" >/dev/null 2>&1; }
logs() { python3 -c 'import json,sys
for l in reversed(json.load(open(sys.argv[1]))["log"]): print("  ", l["text"])' "$STATE"; }

step "처음 열기: 기본 경로가 들어가는지 (개수만)"
xcrun simctl launch "$DEV" $ID >/dev/null || fail "앱이 안 열려요"
sleep 6
grep -o '회사 기본 경로를 넣었어요 ([0-9]*곳)' "$STATE" || fail "기본 경로가 안 들어갔어요"
xcrun simctl terminate "$DEV" $ID; rm -f "$STATE"

step "화면 찍기"
for s in home settings spot check about; do
  xcrun simctl launch "$DEV" $ID -demo armed -screen $s >/dev/null
  sleep 5; shot "1-$s"
  xcrun simctl terminate "$DEV" $ID
done

step "사진 시험: 다른 카메라는 넘기고 아이폰 사진만"
alert() { grep -q "$1" "$STATE" 2>/dev/null; }
until_log() { for i in $(seq 1 "$2"); do alert "$1" && return 0; sleep 1; done; return 1; }
rm -f "$STATE"
xcrun simctl location "$DEV" set 36.9500,127.0000
xcrun simctl launch "$DEV" $ID -demo route >/dev/null; sleep 4
swift "$HERE/photo.swift" /tmp/saved.jpg "NIKON CORPORATION" "50mm" && xcrun simctl addmedia "$DEV" /tmp/saved.jpg; sleep 4
grep -q '"armed":true' "$STATE" && fail "다른 카메라 사진인데 뗌이 됐어요"

step "길 시험: 앱을 끈 채로 사진을 찍고 역에 도착하기"
xcrun simctl terminate "$DEV" $ID
swift "$HERE/photo.swift" /tmp/shot.jpg "Apple" "iPhone back camera" && xcrun simctl addmedia "$DEV" /tmp/shot.jpg
xcrun simctl location "$DEV" set 37.0000,127.0000
if until_log "🚌 시험 역 알림" 40; then
  echo "✅ 꺼져 있던 앱이 깨어나 알렸어요"
else
  echo "::warning::꺼진 앱은 안 깨어났어요. 한 번 열고 뒤로 보내서 이어서 봐요"
  xcrun simctl location "$DEV" set 36.9500,127.0000
  xcrun simctl launch "$DEV" $ID -demo route >/dev/null; sleep 4
  xcrun simctl launch "$DEV" com.apple.Preferences >/dev/null; sleep 3
  xcrun simctl location "$DEV" set 37.0000,127.0000
  until_log "🚌 시험 역 알림" 40
fi
shot 2-early
xcrun simctl location "$DEV" set 37.0100,127.0000; until_log "🏁 시험 입구 알림" 30
xcrun simctl location "$DEV" set 37.0206,127.0000; until_log "🚪 시험 게이트 알림" 30; sleep 2; shot 3-gate
xcrun simctl launch "$DEV" $ID -demo route >/dev/null; sleep 3; shot 4-home
logs | tee "$OUT/log.txt"
for w in "사진을 보고 뗀 걸로" "🚌 시험 역 알림" "🏁 시험 입구 알림" "🚪 시험 게이트 알림"; do
  grep -q "$w" "$OUT/log.txt" && echo "✅ $w" || { echo "::error::없어요: $w"; BAD=1; }
done
step 끝
exit ${BAD:-0}
