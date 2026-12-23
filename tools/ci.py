"""Actions 빌드 기록 읽기 (gh 없이).

이 PC 에 저장된 git 로그인(khuvdmingu)을 git credential 로 꺼내 GitHub API 를 부른다.
로그인 값은 출력하지 않는다. 읽기만 한다.

  python tools/ci.py runs            최근 빌드 5개
  python tools/ci.py show [run_id]   빌드의 단계별 결과 (기본: 가장 최근)
  python tools/ci.py errors [run_id] 실패한 단계의 오류 줄만 (Kotlin e:, What went wrong 등)
  python tools/ci.py wait [sha]      그 커밋 빌드가 끝날 때까지 기다렸다가 결과와 오류 (기본: 지금 HEAD)
  python tools/ci.py log 말 [run_id]       그 말이 든 줄만 (정규식)
  python tools/ci.py files 폴더 [run_id]   보관된 파일(Artifacts)을 폴더에 풀기
  python tools/ci.py pics 폴더 [run_id]    기록에 글자로 남긴 화면 그림(tools/ios-sim/duo.sh)을 폴더에 풀기
"""
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request

REPO = "khuvdmingu/lens-sticker"
API = "https://api.github.com/repos/" + REPO


def token() -> str:
    env = dict(os.environ, GCM_INTERACTIVE="never", GIT_TERMINAL_PROMPT="0")
    out = subprocess.run(
        ["git", "credential", "fill"],
        input="protocol=https\nhost=github.com\nusername=khuvdmingu\n\n",
        capture_output=True, text=True, env=env, timeout=30,
    ).stdout
    for line in out.splitlines():
        if line.startswith("password="):
            return line[len("password="):]
    sys.exit("git 로그인을 찾지 못했어요.")


TOKEN = token()


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k):
        return None


_OPENER = urllib.request.build_opener(_NoRedirect)


def get(url: str, raw: bool = False):
    req = urllib.request.Request(url, headers={
        "Authorization": "Bearer " + TOKEN,
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "ci-reader",
    })
    try:
        with _OPENER.open(req, timeout=60) as r:
            body = r.read()
    except urllib.error.HTTPError as e:
        if e.code not in (301, 302, 303, 307, 308):
            raise
        # 로그 파일은 다른 저장소로 넘겨 준다. 거기에는 로그인 값을 보내지 않는다.
        loc = e.headers["Location"]
        with urllib.request.urlopen(urllib.request.Request(loc, headers={"User-Agent": "ci-reader"}), timeout=120) as r:
            body = r.read()
    if raw is None:  # 파일 그대로
        return body
    return body.decode("utf-8", "replace") if raw else json.loads(body)


def runs(n: int = 5):
    return get(API + "/actions/runs?per_page=%d" % n)["workflow_runs"]


def pick(run_id):
    return get(API + "/actions/runs/" + run_id) if run_id else runs(1)[0]


def show(run):
    print("#%s %s %s %s/%s %s" % (run["run_number"], run["id"], run["head_branch"], run["status"],
                                  run["conclusion"], run["head_sha"][:7]))
    for job in get(run["jobs_url"])["jobs"]:
        print(" job %s %s/%s" % (job["name"], job["status"], job["conclusion"]))
        for s in job.get("steps", []):
            print("   %-3s %-28s %s/%s" % (s["number"], s["name"], s["status"], s["conclusion"]))


PAT = re.compile(r"(^e: |error:|What went wrong|FAILURE|Unresolved reference|Execution failed|> Task .*FAILED|::error)")


def errors(run):
    for job in get(run["jobs_url"])["jobs"]:
        if job["conclusion"] not in ("failure", "cancelled"):
            continue
        log = get(API + "/actions/jobs/%s/logs" % job["id"], raw=True)
        seen = set()
        for line in log.splitlines():
            text = re.sub(r"^\S+Z ", "", line)  # 줄 앞 시각 떼기
            if PAT.search(text) and text not in seen:
                seen.add(text)
                print(text[:400])


def grep(run, pat):
    for job in get(run["jobs_url"])["jobs"]:
        if job["conclusion"] == "skipped":
            continue
        for line in get(API + "/actions/jobs/%s/logs" % job["id"], raw=True).splitlines():
            if re.search(pat, line):
                print(re.sub(r"^\S+Z ", "", line)[:300])


def files(run, folder):
    import io
    import zipfile
    for a in get(run["artifacts_url"])["artifacts"]:
        with zipfile.ZipFile(io.BytesIO(get(a["archive_download_url"], raw=None))) as z:
            z.extractall(folder)
            print(a["name"], *z.namelist(), sep="\n  ")


def pics(run, folder):
    import base64
    os.makedirs(folder, exist_ok=True)
    for job in get(run["jobs_url"])["jobs"]:
        if job["conclusion"] == "skipped":
            continue
        for name, data in re.findall(r"@@PIC ([\w.-]+) ([A-Za-z0-9+/=]+)", get(API + "/actions/jobs/%s/logs" % job["id"], raw=True)):
            with open(os.path.join(folder, name), "wb") as f:
                f.write(base64.b64decode(data))
            print(name)


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "runs"
    arg = sys.argv[2] if len(sys.argv) > 2 else None
    if cmd == "runs":
        for r in runs():
            print("#%s %s %-14s %s/%s %s %s" % (r["run_number"], r["id"], r["head_branch"], r["status"],
                                             r["conclusion"], r["head_sha"][:7], r["created_at"]))
    elif cmd == "show":
        show(pick(arg))
    elif cmd == "errors":
        errors(pick(arg))
    elif cmd in ("log", "files", "pics"):
        run = pick(sys.argv[3] if len(sys.argv) > 3 else None)
        {"log": grep, "files": files, "pics": pics}[cmd](run, arg)
    elif cmd == "wait":
        import time
        sha = arg or subprocess.run(["git", "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()
        for _ in range(90):  # 최대 30분
            # 짧은 커밋 번호(7자리)로 불러도 맞게 앞부분으로 비교한다
            mine = [r for r in runs(10) if r["head_sha"].startswith(sha)]
            # 같은 커밋을 여러 브랜치로 푸시하면 빌드도 여럿이다. 다 끝날 때까지 기다린다.
            if mine and all(r["status"] == "completed" for r in mine):
                for r in mine:
                    show(r)
                    if r["conclusion"] != "success":
                        errors(r)
                break
            time.sleep(20)
        else:
            print("30분 안에 끝나지 않았어요.")
