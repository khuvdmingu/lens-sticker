"""안드로이드의 data/DefaultRoute.kt 를 읽어 아이폰 앱 안에 넣을 route.json 을 만든다 (Xcode 가 빌드할 때마다 부른다).

지점 이름과 좌표는 그 Kotlin 파일 한 곳에만 둔다. 여기서는 값을 출력하지 않고, 만든 파일은 앱 안에만 들어간다.

  python3 tools/ios_route.py <만들 파일>
"""
import json
import re
import sys
from pathlib import Path

SRC = Path(__file__).resolve().parent.parent / "app/src/main/java/com/personal/lenssticker/data/DefaultRoute.kt"


def parse(text):
    const = {k: float(v) for k, v in re.findall(r"const val (\w+) = (-?\d+\.\d+)", text)}
    num = r"(-?\d+\.\d+|[A-Z_]+)"
    spots = []
    for name, lat, lng, kind, r in re.findall(r'Gate\("([^"]+)",\s*%s,\s*%s,[^\n]*Kind\.([A-Z]+)(?:,\s*(\d+))?\)' % (num, num), text):
        spots.append({
            "name": name, "kind": kind, "radiusM": int(r or 0),
            "lat": const[lat] if lat in const else float(lat), "lng": const[lng] if lng in const else float(lng),
        })
    ver = re.search(r"const val VER = (\d+)", text)
    return {"ver": int(ver.group(1)) if ver else 0, "spots": spots}


if __name__ == "__main__":
    text = SRC.read_text(encoding="utf-8")
    route = parse(text)
    if len(route["spots"]) != text.count("Gate(\""):
        sys.exit("error: DefaultRoute.kt 를 다 읽지 못했어요 (%d곳)" % len(route["spots"]))
    # 장소는 종류와 이름으로 찾는다. 겹치면 하나만 감시되고 하나만 고쳐지니 빌드를 멈춘다 (이름은 출력하지 않는다)
    keys = [(p["kind"], p["name"]) for p in route["spots"]]
    if len(set(keys)) != len(keys):
        sys.exit("error: DefaultRoute.kt 에 같은 종류, 같은 이름인 장소가 %d곳 겹쳐요" % (len(keys) - len(set(keys))))
    out = Path(sys.argv[1])
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(route, ensure_ascii=False), encoding="utf-8")
    print("기본 경로 %d곳, 판 %d" % (len(route["spots"]), route["ver"]))
