"""아이폰 앱 아이콘(1024px)과 소리 없는 알림 파일을 만든다. 아이콘은 안드로이드와 같은 머티리얼 no_photography.

  python tools/ios_assets.py   (Pillow, numpy 필요)
"""
import json
import re
import wave
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/res/drawable/ic_launcher_foreground.xml"
BG, FG = (0x8C, 0x9E, 0xFF), (0x0F, 0x11, 0x15)
SIZE, OVER, GLYPH = 1024, 4, 640


def outline(d):
    """머티리얼 아이콘 path (m h v l q t z, 대소문자) 를 다각형 목록으로"""
    tok = re.findall(r"[a-zA-Z]|-?\d*\.?\d+", d)
    i, cmd, x, y, ctrl = 0, "", 0.0, 0.0, None
    polys = []

    def num():
        nonlocal i
        i += 1
        return float(tok[i - 1])

    while i < len(tok):
        if tok[i].isalpha():
            cmd = tok[i]
            i += 1
            if cmd in "zZ":
                x, y = polys[-1][0]
                ctrl = None
                continue
        c, rel = cmd.lower(), cmd.islower()
        ox, oy = (x, y) if rel else (0.0, 0.0)
        if c == "m":
            x, y = ox + num(), oy + num()
            polys.append([(x, y)])
            cmd = "l" if rel else "L"
            ctrl = None
            continue
        if c in "qt":
            if c == "q":
                cx, cy = ox + num(), oy + num()
            else:
                cx, cy = (2 * x - ctrl[0], 2 * y - ctrl[1]) if ctrl else (x, y)
            nx, ny = ox + num(), oy + num()
            for k in range(1, 17):
                t = k / 16
                polys[-1].append(((1 - t) ** 2 * x + 2 * t * (1 - t) * cx + t * t * nx, (1 - t) ** 2 * y + 2 * t * (1 - t) * cy + t * t * ny))
            x, y, ctrl = nx, ny, (cx, cy)
            continue
        if c == "h":
            x = ox + num()
        elif c == "v":
            y = oy + num()
        elif c == "l":
            x, y = ox + num(), oy + num()
        else:
            raise ValueError(cmd)
        polys[-1].append((x, y))
        ctrl = None
    return polys


def icon():
    d = re.search(r'pathData="([^"]+)"', SRC.read_text(encoding="utf-8")).group(1)
    n = SIZE * OVER
    k = GLYPH * OVER / 960  # 그림은 960 x 960, y 는 -960 에서 0
    off = (SIZE - GLYPH) * OVER / 2
    # 한 줄씩 왼쪽부터 감긴 횟수를 센다. 겹쳐 그린 곳도 안쪽으로 본다 (nonzero)
    turn = np.zeros((n, n + 1), np.int32)
    for p in outline(d):
        pts = [(off + a * k, off + (b + 960) * k) for a, b in p]
        for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
            if y0 == y1:
                continue
            rows = np.arange(int(np.ceil(min(y0, y1) - 0.5)), int(np.ceil(max(y0, y1) - 0.5)))
            xs = x0 + (rows + 0.5 - y0) * (x1 - x0) / (y1 - y0)
            np.add.at(turn, (rows, np.clip(np.ceil(xs - 0.5).astype(int), 0, n)), 1 if y1 > y0 else -1)
    total = np.cumsum(turn, axis=1)[:, :n]
    mask = Image.fromarray(np.where(total != 0, 255, 0).astype(np.uint8)).resize((SIZE, SIZE), Image.LANCZOS)
    img = Image.new("RGB", (SIZE, SIZE), BG)
    img.paste(FG, (0, 0), mask)
    out = ROOT / "ios/App/Assets.xcassets"
    img.save(out / "AppIcon.appiconset/icon.png", optimize=True)
    info = {"author": "xcode", "version": 1}
    for p, body in ((out / "Contents.json", {"info": info}),
                    (out / "AppIcon.appiconset/Contents.json", {"images": [{"filename": "icon.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"}], "info": info})):
        with open(p, "w", encoding="utf-8", newline="\n") as f:
            f.write(json.dumps(body, indent=2) + "\n")


def silence():
    with wave.open(str(ROOT / "ios/Support/silence.wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(8000)
        w.writeframes(b"\0\0" * 8000)


icon()
silence()
print("아이콘과 소리 없는 파일을 만들었어요")
