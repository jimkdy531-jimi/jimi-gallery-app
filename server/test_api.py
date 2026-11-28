#!/usr/bin/env python3
"""jimi-gallery API 종단 테스트 (실서버 https 경유)."""
import base64
import json
import os
import sys
import urllib.error
import urllib.request

BASE = os.environ.get("GALLERY_BASE", "https://3-36-0-31.sslip.io/gallery")
TOKEN = os.environ.get("GALLERY_TOKEN", "")
if not TOKEN:
    print("GALLERY_TOKEN 필요"); sys.exit(2)

TINY_JPEG = base64.b64decode(
    "/9j/4AAQSkZJRgABAQEAYABgAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0a"
    "HBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIy"
    "MjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAABAAEDASIA"
    "AhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQA"
    "AAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3"
    "ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWm"
    "p6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEA"
    "AwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSEx"
    "BhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElK"
    "U1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3"
    "uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD3+iii"
    "gD//2Q==")

ok_count = 0
fail = []


def call(method, path, body=None, expect=200, token=TOKEN, raw=None, ctype="application/json"):
    url = BASE + path
    data = None
    headers = {}
    if token:
        headers["X-API-Token"] = token
    if raw is not None:
        data = raw
        headers["Content-Type"] = ctype
    elif body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            code = r.status
            payload = r.read()
            ct = r.headers.get("Content-Type", "")
    except urllib.error.HTTPError as e:
        code = e.code
        payload = e.read()
        ct = e.headers.get("Content-Type", "")
    return code, payload, ct


def check(name, cond, detail=""):
    global ok_count
    if cond:
        ok_count += 1
        print("  OK  %s %s" % (name, detail))
    else:
        fail.append(name)
        print("  FAIL %s %s" % (name, detail))


print("== health (인증 없이) ==")
code, payload, _ = call("GET", "/health", token=None)
h = json.loads(payload)
check("health 200", code == 200, str(code))
check("health service", h.get("service") == "jimi-gallery-api", h.get("version"))

print("== 인증 ==")
code, payload, _ = call("GET", "/sessions", token="wrong-token-000")
check("wrong token 401", code == 401, str(code))
code, payload, _ = call("GET", "/sessions")
check("valid token 200", code == 200, str(code))

print("== 세션·썸네일 업로드 ==")
code, payload, _ = call("POST", "/sessions", {"device": "Galaxy A16", "note": "자동 테스트"})
sid = json.loads(payload).get("session_id")
check("session created", code == 200 and sid, sid)

photos = []
for i, (nm, bucket, cat) in enumerate([
    ("KakaoTalk_20261120_가족_식사.jpg", "KakaoTalk", "가족"),
    ("Screenshot_20261121-091233.png", "Screenshots", "스크린샷"),
    ("IMG_20261030_세방빌딩_계약서.jpg", "DCIM/Camera", "세방·업무"),
]):
    photos.append({
        "id": "p%d" % i, "name": nm, "taken_at": 1763000000000 + i * 86400000,
        "size": 3000000 + i, "bucket": bucket, "rel_path": "DCIM/Camera/" + nm,
        "mime": "image/jpeg", "width": 4000, "height": 3000,
        "hash": "h%d" % i, "cat_guess": cat,
        "thumb": base64.b64encode(TINY_JPEG).decode(),
    })
code, payload, _ = call("POST", "/sessions/%s/photos" % sid, {"photos": photos})
r = json.loads(payload)
check("upload 3 thumbs", code == 200 and r.get("stored") == 3, str(r))

code, payload, _ = call("GET", "/sessions/%s" % sid)
s = json.loads(payload)["session"]
check("session photo_count 3", s.get("photo_count") == 3 and s.get("status") == "uploaded", s.get("status"))

code, payload, _ = call("GET", "/sessions/%s/photos" % sid)
lst = json.loads(payload)
check("photo list", lst.get("count") == 3 and lst["photos"][0]["thumb_url"].endswith("thumb.jpg"), str(lst.get("count")))

code, payload, ct = call("GET", "/sessions/%s/photos/p0/thumb.jpg" % sid)
check("thumb bytes", code == 200 and payload[:2] == b"\xff\xd8" and ct == "image/jpeg", "%d bytes" % len(payload))

print("== 지미 정리안 ==")
code, payload, _ = call("GET", "/sessions/%s/plan" % sid, expect=404)
check("no plan yet 404", code == 404, str(code))
code, payload, _ = call("GET", "/sessions/pending")
pend = json.loads(payload)["pending"]
check("pending lists session", any(p["session_id"] == sid for p in pend), str(len(pend)))

plan = {
    "author": "jimi",
    "summary": "가족 사진은 가족 폴더, 스크린샷은 정리 후 삭제 추천, 계약서는 세방·업무+드라이브 백업",
    "items": [
        {"id": "p0", "folder": "가족", "action": "move", "note": "가족 식사", "drive_backup": True},
        {"id": "p1", "folder": "스크린샷", "action": "delete", "note": "내용 없는 캡처"},
        {"id": "p2", "folder": "세방·업무", "action": "move", "note": "계약서 원본", "drive_backup": True},
    ],
}
code, payload, _ = call("POST", "/sessions/%s/plan" % sid, plan)
st = json.loads(payload).get("plan", {})
check("plan saved", code == 200 and st.get("move") == 2 and st.get("delete") == 1 and st.get("drive_backup") == 2, str(st))

code, payload, _ = call("GET", "/sessions/%s/plan" % sid)
p = json.loads(payload)["plan"]
check("plan readback", len(p["items"]) == 3 and p["items"][0]["folder"] == "가족", p["summary"][:20])

code, payload, _ = call("POST", "/sessions/%s/complete" % sid, {"applied": 2})
check("complete", code == 200, "")
code, payload, _ = call("GET", "/sessions/%s" % sid)
check("status applied", json.loads(payload)["session"]["status"] == "applied", "")

print("== 드라이브 백업 대기열 ==")
blob = b"\xff\xd8" + b"J" * 50000
code, payload, _ = call("POST", "/drive", {"name": "IMG_20261030_계약서.jpg", "folder_hint": "세방", "taken_at": 1763000000000, "size": len(blob)})
uid = json.loads(payload).get("upload_id")
check("drive init", code == 200 and uid, uid)
half = len(blob) // 2
code, payload, _ = call("PUT", "/drive/%s?offset=0" % uid, raw=blob[:half], ctype="application/octet-stream")
check("chunk 1", json.loads(payload).get("received") == half, payload.decode()[:60])
code, payload, _ = call("PUT", "/drive/%s?offset=%d" % (uid, half), raw=blob[half:], ctype="application/octet-stream")
check("chunk 2", json.loads(payload).get("received") == len(blob), payload.decode()[:60])
code, payload, _ = call("POST", "/drive/%s/finish" % uid)
check("finish", code == 200 and json.loads(payload).get("bytes") == len(blob), payload.decode()[:80])
code, payload, _ = call("GET", "/drive/%s/data" % uid)
check("data roundtrip", payload == blob, "%d bytes" % len(payload))
code, payload, _ = call("GET", "/drive")
check("queue list", any(i["id"] == uid for i in json.loads(payload)["items"]), "")
code, payload, _ = call("POST", "/drive/%s/done" % uid, {"drive_path": "세방/IMG_20261030_계약서.jpg", "drive_url": "https://drive.google.com/test"})
check("mark done", code == 200, "")
code, payload, _ = call("DELETE", "/drive/%s" % uid)
check("queue delete", code == 200, "")

print("== 정리(세션 삭제) ==")
code, payload, _ = call("DELETE", "/sessions/%s" % sid)
check("session delete", code == 200, "")
code, payload, _ = call("GET", "/sessions/%s" % sid)
check("deleted 404", code == 404, str(code))
code, payload, _ = call("GET", "/stats")
check("stats", code == 200, json.loads(payload).get("version"))

print("\n결과: %d 통과, %d 실패 %s" % (ok_count, len(fail), fail))
sys.exit(0 if not fail else 1)
