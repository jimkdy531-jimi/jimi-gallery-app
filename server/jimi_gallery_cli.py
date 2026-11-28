#!/usr/bin/env python3
"""지미가 쓰는 갤러리 정리 도우미.

앱에서 '지미에게 정리 맡기기'를 누르면 서울 서버에 세션(썸네일+사진 정보)이 쌓인다.
이 스크립트로 ①대기 세션 확인 ②썸네일 내려받기 ③정리안 올리기 ④드라이브 대기열 확인을 한다.

사용 예:
  export GALLERY_TOKEN=...            # 서버 .env 의 GALLERY_API_TOKEN
  python3 jimi_gallery_cli.py pending
  python3 jimi_gallery_cli.py fetch s20261128-130000-abcd   # 썸네일을 ./thumbs_<session>/ 로
  python3 jimi_gallery_cli.py plan s20261128-130000-abcd plan.json
  python3 jimi_gallery_cli.py drive
"""
import base64
import json
import os
import sys
import urllib.error
import urllib.request

BASE = os.environ.get("GALLERY_BASE", "https://3-36-0-31.sslip.io/gallery")
TOKEN = os.environ.get("GALLERY_TOKEN", "")


def call(method, path, body=None, raw=False):
    url = BASE + path
    data = None
    headers = {"X-API-Token": TOKEN}
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            payload = r.read()
            return r.status, payload if raw else json.loads(payload.decode() or "{}")
    except urllib.error.HTTPError as e:
        payload = e.read()
        try:
            return e.code, json.loads(payload.decode())
        except Exception:
            return e.code, {"raw": payload[:200].decode(errors="replace")}


def main():
    if not TOKEN:
        print("GALLERY_TOKEN 환경변수가 필요합니다 (서버 ~/jimi_gallery/.env)")
        return 2
    if len(sys.argv) < 2:
        print(__doc__)
        return 1
    cmd = sys.argv[1]

    if cmd == "health":
        code, data = call("GET", "/health")
        print(json.dumps(data, ensure_ascii=False, indent=1))
        return 0

    if cmd == "pending":
        code, data = call("GET", "/sessions/pending")
        if not data.get("pending"):
            print("대기 중인 세션이 없습니다.")
        for s in data.get("pending", []):
            print(s["session_id"], s.get("created_at"), s.get("photo_count"), "장", s.get("device"))
        return 0

    if cmd == "sessions":
        code, data = call("GET", "/sessions?limit=20")
        for s in data.get("sessions", []):
            print(s["session_id"], s.get("created_at"), s.get("status"),
                  "plan" if s.get("plan_ready") else "-", s.get("photo_count"), "장")
        return 0

    if cmd == "fetch":
        sid = sys.argv[2]
        out = os.path.join(os.getcwd(), "thumbs_" + sid)
        os.makedirs(out, exist_ok=True)
        code, data = call("GET", "/sessions/%s/photos" % sid)
        photos = data.get("photos", [])
        with open(os.path.join(out, "photos.json"), "w", encoding="utf-8") as f:
            json.dump(photos, f, ensure_ascii=False, indent=1)
        for p in photos:
            code, blob = call("GET", "/sessions/%s/photos/%s/thumb.jpg" % (sid, p["id"]), raw=True)
            if code == 200:
                with open(os.path.join(out, p["id"] + ".jpg"), "wb") as f:
                    f.write(blob)
        print("%d장 썸네일을 %s 에 저장했습니다. (photos.json 에 메타데이터)" % (len(photos), out))
        return 0

    if cmd == "plan":
        sid = sys.argv[2]
        with open(sys.argv[3], encoding="utf-8") as f:
            plan = json.load(f)
        plan.setdefault("author", "jimi")
        code, data = call("POST", "/sessions/%s/plan" % sid, plan)
        print(code, json.dumps(data, ensure_ascii=False))
        return 0 if code == 200 else 1

    if cmd == "session":
        code, data = call("GET", "/sessions/" + sys.argv[2])
        print(json.dumps(data, ensure_ascii=False, indent=1))
        return 0

    if cmd == "drive":
        code, data = call("GET", "/drive")
        for it in data.get("items", []):
            print(it["id"], it.get("state"), it.get("folder_hint"), it.get("name"),
                  it.get("bytes"), it.get("drive_path") or "")
        if not data.get("items"):
            print("드라이브 대기열이 비어 있습니다.")
        return 0

    if cmd == "drive-save":
        iid, path = sys.argv[2], sys.argv[3]
        code, blob = call("GET", "/drive/%s/data" % iid, raw=True)
        if code != 200:
            print("내려받기 실패", code, blob)
            return 1
        with open(path, "wb") as f:
            f.write(blob)
        print("%s (%d bytes) 저장" % (path, len(blob)))
        return 0

    if cmd == "drive-done":
        iid, drive_path = sys.argv[2], sys.argv[3]
        code, data = call("POST", "/drive/%s/done" % iid, {"drive_path": drive_path})
        print(code, data)
        return 0 if code == 200 else 1

    if cmd == "delete-session":
        code, data = call("DELETE", "/sessions/" + sys.argv[2])
        print(code, data)
        return 0 if code == 200 else 1

    print("알 수 없는 명령:", cmd)
    print(__doc__)
    return 1


if __name__ == "__main__":
    sys.exit(main())
