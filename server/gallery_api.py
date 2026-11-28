#!/usr/bin/env python3
"""jimi-gallery-api — 지미 연동 스마트 갤러리 백엔드 (표준 라이브러리만 사용).

서울 서버(3.36.0.31)에서 127.0.0.1:8788 로 뜨고, nginx 가 https://3-36-0-31.sslip.io/gallery/ 를 프록시한다.
원본 사진은 서버에 저장하지 않는다. 앱이 올리는 것은 ①저용량 썸네일(640px/JPEG)과 메타데이터,
②사용자가 '지미 드라이브 백업'을 누른 고화질 사본(지미가 드라이브로 옮긴 뒤 삭제)뿐이다.

인증: X-API-Token 헤더 또는 ?token= 쿼리, 값은 ~/jimi_gallery/.env 의 GALLERY_API_TOKEN.
"""
import base64
import hashlib
import json
import os
import re
import shutil
import threading
import time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, unquote

VERSION = "1.0.0"
KST = timezone(timedelta(hours=9))
BASE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(BASE, "data")
SESS_DIR = os.path.join(DATA, "sessions")
DRIVE_DIR = os.path.join(DATA, "drive")
MAX_JSON_BODY = 24 * 1024 * 1024      # 썸네일 배치 1회 상한
MAX_RAW_BODY = 64 * 1024 * 1024       # 고화질 사본 1회 상한
SID_RE = re.compile(r"^[A-Za-z0-9_-]{6,40}$")
PID_RE = re.compile(r"^[A-Za-z0-9_-]{1,80}$")

_lock = threading.Lock()


def load_env(path):
    env = {}
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if line and not line.startswith("#") and "=" in line:
                    k, v = line.split("=", 1)
                    env[k.strip()] = v.strip().strip("'\"")
    return env


ENV = load_env(os.path.join(BASE, ".env"))
TOKEN = ENV.get("GALLERY_API_TOKEN", "")


def now_kst():
    return datetime.now(KST)


def iso(dt=None):
    return (dt or now_kst()).isoformat(timespec="seconds")


def jload(path, default=None):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return default


def jsave(path, obj):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1)
    os.replace(tmp, path)


def safe_name(name, limit=120):
    name = str(name or "")
    name = re.sub(r"[\\/:*?\"<>|\x00-\x1f]", "_", name).strip(". ")
    return name[:limit] or "unnamed"


def session_path(sid):
    return os.path.join(SESS_DIR, sid)


def drive_item_path(iid):
    return os.path.join(DRIVE_DIR, iid)


def dir_size(path):
    total = 0
    for root, _dirs, files in os.walk(path):
        for f in files:
            try:
                total += os.path.getsize(os.path.join(root, f))
            except OSError:
                pass
    return total


class Handler(BaseHTTPRequestHandler):
    server_version = "jimi-gallery/" + VERSION
    protocol_version = "HTTP/1.1"

    # ---------- helpers ----------
    def log_message(self, fmt, *args):
        syslog = " ".join([iso(), self.address_string(), fmt % args])
        try:
            with open(os.path.join(BASE, "access.log"), "a", encoding="utf-8") as f:
                f.write(syslog + "\n")
        except Exception:
            pass

    def send_json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def send_bytes(self, code, data, ctype="application/octet-stream", extra=None):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(data)

    def err(self, code, msg, **kw):
        obj = {"ok": False, "error": msg}
        obj.update(kw)
        self.send_json(code, obj)

    def read_body(self, limit):
        length = int(self.headers.get("Content-Length") or 0)
        if length <= 0:
            return b""
        if length > limit:
            raise ValueError("body_too_large")
        return self.rfile.read(length)

    def read_json(self, limit=MAX_JSON_BODY):
        raw = self.read_body(limit)
        if not raw:
            return {}
        try:
            return json.loads(raw.decode("utf-8"))
        except Exception:
            raise ValueError("bad_json")

    def authed(self, query):
        if not TOKEN:
            return False
        got = self.headers.get("X-API-Token") or ""
        if not got:
            got = (query.get("token") or [""])[0]
        # 상수 시간 비교
        if len(got) != len(TOKEN):
            return False
        diff = 0
        for a, b in zip(got, TOKEN):
            diff |= ord(a) ^ ord(b)
        return diff == 0

    # ---------- routes ----------
    def do_GET(self):
        self.route("GET")

    def do_POST(self):
        self.route("POST")

    def do_PUT(self):
        self.route("PUT")

    def do_DELETE(self):
        self.route("DELETE")

    def route(self, method):
        parsed = urlparse(self.path)
        path = parsed.path.rstrip("/") or "/"
        # nginx 가 /gallery/ 를 떼고 넘기지만, 직접 붙는 경우도 허용
        if path.startswith("/gallery"):
            path = path[len("/gallery"):] or "/"
        query = parse_qs(parsed.query)
        parts = [unquote(p) for p in path.split("/") if p]

        if path == "/health" and method == "GET":
            return self.h_health()
        if not self.authed(query):
            return self.err(401, "unauthorized")

        try:
            if parts[:1] == ["sessions"]:
                if method == "POST" and len(parts) == 1:
                    return self.h_create_session()
                if method == "GET" and len(parts) == 1:
                    return self.h_list_sessions(query)
                if method == "GET" and len(parts) == 2 and parts[1] == "pending":
                    return self.h_pending_sessions()
                if len(parts) >= 2 and SID_RE.match(parts[1]):
                    sid = parts[1]
                    rest = parts[2:]
                    if not rest and method == "GET":
                        return self.h_get_session(sid)
                    if not rest and method == "DELETE":
                        return self.h_delete_session(sid)
                    if rest == ["photos"]:
                        if method == "POST":
                            return self.h_upload_photos(sid)
                        if method == "GET":
                            return self.h_list_photos(sid, query)
                    if len(rest) == 3 and rest[0] == "photos" and rest[2] in ("thumb.jpg", "thumb"):
                        if method == "GET":
                            return self.h_thumb(sid, rest[1])
                    if rest == ["plan"]:
                        if method == "POST":
                            return self.h_put_plan(sid)
                        if method == "GET":
                            return self.h_get_plan(sid)
                    if rest == ["complete"] and method == "POST":
                        return self.h_complete(sid)
            if parts[:1] == ["drive"]:
                if method == "POST" and len(parts) == 1:
                    return self.h_drive_init()
                if method == "GET" and len(parts) == 1:
                    return self.h_drive_list()
                if len(parts) >= 2 and PID_RE.match(parts[1]):
                    iid, rest = parts[1], parts[2:]
                    if method == "PUT" and not rest:
                        return self.h_drive_chunk(iid, query)
                    if method == "POST" and rest == ["finish"]:
                        return self.h_drive_finish(iid)
                    if method == "GET" and rest == ["data"]:
                        return self.h_drive_data(iid)
                    if method == "POST" and rest == ["done"]:
                        return self.h_drive_done(iid)
                    if method == "DELETE" and not rest:
                        return self.h_drive_delete(iid)
            if path == "/stats" and method == "GET":
                return self.h_stats()
        except ValueError as e:
            return self.err(400, str(e))
        except Exception as e:  # noqa: BLE001
            return self.err(500, "internal", detail=type(e).__name__ + ": " + str(e)[:200])

        return self.err(404, "not_found")

    # ---------- health ----------
    def h_health(self):
        sess = []
        if os.path.isdir(SESS_DIR):
            sess = os.listdir(SESS_DIR)
        pending = 0
        for sid in sess:
            s = jload(os.path.join(session_path(sid), "session.json")) or {}
            if s.get("status") == "uploaded":
                pending += 1
        drive_items = len(os.listdir(DRIVE_DIR)) if os.path.isdir(DRIVE_DIR) else 0
        return self.send_json(200, {
            "ok": True,
            "service": "jimi-gallery-api",
            "version": VERSION,
            "time": iso(),
            "sessions": len(sess),
            "pending_plans": pending,
            "drive_queue": drive_items,
        })

    # ---------- sessions ----------
    def h_create_session(self):
        body = self.read_json(1024 * 1024)
        device = safe_name(body.get("device") or "android", 60)
        sid = "s" + now_kst().strftime("%Y%m%d-%H%M%S") + "-" + base64.urlsafe_b64encode(os.urandom(4)).decode().rstrip("=")
        path = session_path(sid)
        os.makedirs(os.path.join(path, "thumbs"), exist_ok=True)
        jsave(os.path.join(path, "session.json"), {
            "session_id": sid,
            "device": device,
            "created_at": iso(),
            "updated_at": iso(),
            "photo_count": 0,
            "status": "created",
            "note": str(body.get("note") or "")[:300],
        })
        jsave(os.path.join(path, "photos.json"), [])
        return self.send_json(200, {"ok": True, "session_id": sid, "created_at": iso()})

    def h_list_sessions(self, query):
        limit = int((query.get("limit") or ["20"])[0])
        rows = []
        if os.path.isdir(SESS_DIR):
            for sid in os.listdir(SESS_DIR):
                s = jload(os.path.join(session_path(sid), "session.json"))
                if not s:
                    continue
                has_plan = os.path.exists(os.path.join(session_path(sid), "plan.json"))
                rows.append({
                    "session_id": sid,
                    "device": s.get("device"),
                    "created_at": s.get("created_at"),
                    "updated_at": s.get("updated_at"),
                    "photo_count": s.get("photo_count", 0),
                    "status": s.get("status"),
                    "plan_ready": has_plan,
                })
        rows.sort(key=lambda r: r.get("created_at") or "", reverse=True)
        return self.send_json(200, {"ok": True, "sessions": rows[:limit]})

    def h_pending_sessions(self):
        rows = []
        if os.path.isdir(SESS_DIR):
            for sid in os.listdir(SESS_DIR):
                s = jload(os.path.join(session_path(sid), "session.json"))
                if not s or s.get("status") not in ("uploaded",):
                    continue
                if os.path.exists(os.path.join(session_path(sid), "plan.json")):
                    continue
                rows.append({"session_id": sid, "photo_count": s.get("photo_count", 0),
                             "created_at": s.get("created_at"), "device": s.get("device")})
        rows.sort(key=lambda r: r.get("created_at") or "")
        return self.send_json(200, {"ok": True, "pending": rows})

    def h_get_session(self, sid):
        path = session_path(sid)
        s = jload(os.path.join(path, "session.json"))
        if not s:
            return self.err(404, "session_not_found")
        plan = jload(os.path.join(path, "plan.json"))
        s["plan_ready"] = bool(plan)
        if plan:
            s["plan_summary"] = plan.get("summary")
            s["plan_created_at"] = plan.get("created_at")
        return self.send_json(200, {"ok": True, "session": s})

    def h_delete_session(self, sid):
        path = session_path(sid)
        if not os.path.isdir(path):
            return self.err(404, "session_not_found")
        shutil.rmtree(path, ignore_errors=True)
        return self.send_json(200, {"ok": True, "deleted": sid})

    def h_upload_photos(self, sid):
        path = session_path(sid)
        if not os.path.isdir(path):
            return self.err(404, "session_not_found")
        body = self.read_json()
        photos = body.get("photos") or []
        if not isinstance(photos, list) or not photos:
            return self.err(400, "no_photos")
        meta = jload(os.path.join(path, "photos.json"), []) or []
        have = {p["id"] for p in meta}
        thumbs = os.path.join(path, "thumbs")
        os.makedirs(thumbs, exist_ok=True)
        stored = 0
        with _lock:
            for p in photos:
                pid = str(p.get("id") or "")
                if not PID_RE.match(pid):
                    continue
                b64 = p.get("thumb") or ""
                if not b64:
                    continue
                try:
                    raw = base64.b64decode(b64.split(",")[-1])
                except Exception:
                    continue
                if not raw:
                    continue
                with open(os.path.join(thumbs, pid + ".jpg"), "wb") as f:
                    f.write(raw)
                if pid in have:
                    for i, q in enumerate(meta):
                        if q["id"] == pid:
                            meta[i] = self._photo_row(p, len(raw))
                            break
                else:
                    meta.append(self._photo_row(p, len(raw)))
                    have.add(pid)
                stored += 1
            jsave(os.path.join(path, "photos.json"), meta)
            s = jload(os.path.join(path, "session.json")) or {}
            s["photo_count"] = len(meta)
            s["status"] = "uploaded"
            s["updated_at"] = iso()
            jsave(os.path.join(path, "session.json"), s)
        return self.send_json(200, {"ok": True, "stored": stored, "total": len(meta)})

    @staticmethod
    def _photo_row(p, thumb_bytes):
        return {
            "id": str(p.get("id")),
            "name": safe_name(p.get("name"), 160),
            "taken_at": p.get("taken_at"),
            "size": p.get("size"),
            "bucket": p.get("bucket"),
            "rel_path": str(p.get("rel_path") or "")[:300],
            "mime": str(p.get("mime") or "image/jpeg")[:60],
            "width": p.get("width"),
            "height": p.get("height"),
            "hash": str(p.get("hash") or "")[:64],
            "cat_guess": str(p.get("cat_guess") or "")[:30],
            "thumb_bytes": thumb_bytes,
        }

    def h_list_photos(self, sid, query):
        path = session_path(sid)
        if not os.path.isdir(path):
            return self.err(404, "session_not_found")
        meta = jload(os.path.join(path, "photos.json"), []) or []
        items = []
        for p in meta:
            q = dict(p)
            q["thumb_url"] = "/gallery/sessions/%s/photos/%s/thumb.jpg" % (sid, p["id"])
            items.append(q)
        return self.send_json(200, {"ok": True, "count": len(items), "photos": items})

    def h_thumb(self, sid, pid):
        if not PID_RE.match(pid):
            return self.err(400, "bad_id")
        fp = os.path.join(session_path(sid), "thumbs", pid + ".jpg")
        if not os.path.isfile(fp):
            return self.err(404, "thumb_not_found")
        with open(fp, "rb") as f:
            data = f.read()
        return self.send_bytes(200, data, "image/jpeg")

    def h_put_plan(self, sid):
        path = session_path(sid)
        if not os.path.isdir(path):
            return self.err(404, "session_not_found")
        body = self.read_json()
        items = body.get("items")
        if not isinstance(items, list):
            return self.err(400, "items_required")
        clean = []
        for it in items:
            if not isinstance(it, dict):
                continue
            folder = str(it.get("folder") or "").strip()[:40]
            action = str(it.get("action") or "move").strip()
            if action not in ("move", "keep", "delete", "drive"):
                action = "move"
            clean.append({
                "id": str(it.get("id")),
                "folder": folder,
                "action": action,
                "note": str(it.get("note") or "")[:120],
                "drive_backup": bool(it.get("drive_backup")),
            })
        plan = {
            "session_id": sid,
            "created_at": iso(),
            "author": str(body.get("author") or "jimi")[:40],
            "summary": str(body.get("summary") or "")[:600],
            "items": clean,
            "stats": self._plan_stats(clean),
        }
        jsave(os.path.join(path, "plan.json"), plan)
        s = jload(os.path.join(path, "session.json")) or {}
        s["status"] = "planned"
        s["updated_at"] = iso()
        jsave(os.path.join(path, "session.json"), s)
        return self.send_json(200, {"ok": True, "plan": plan["stats"]})

    @staticmethod
    def _plan_stats(items):
        st = {"total": len(items), "move": 0, "keep": 0, "delete": 0, "drive": 0,
              "drive_backup": 0, "folders": {}}
        for it in items:
            st[it["action"]] = st.get(it["action"], 0) + 1
            if it.get("drive_backup"):
                st["drive_backup"] += 1
            if it["folder"]:
                st["folders"][it["folder"]] = st["folders"].get(it["folder"], 0) + 1
        return st

    def h_get_plan(self, sid):
        plan = jload(os.path.join(session_path(sid), "plan.json"))
        if not plan:
            return self.err(404, "no_plan_yet")
        return self.send_json(200, {"ok": True, "plan": plan})

    def h_complete(self, sid):
        path = session_path(sid)
        s = jload(os.path.join(path, "session.json"))
        if not s:
            return self.err(404, "session_not_found")
        body = self.read_json(1024 * 512)
        s["status"] = "applied"
        s["applied_at"] = iso()
        s["applied_count"] = int(body.get("applied") or 0)
        s["updated_at"] = iso()
        jsave(os.path.join(path, "session.json"), s)
        return self.send_json(200, {"ok": True})

    # ---------- drive queue ----------
    def h_drive_init(self):
        body = self.read_json(1024 * 1024)
        iid = "d" + now_kst().strftime("%Y%m%d%H%M%S") + "-" + base64.urlsafe_b64encode(os.urandom(4)).decode().rstrip("=")
        path = drive_item_path(iid)
        os.makedirs(path, exist_ok=True)
        meta = {
            "id": iid,
            "name": safe_name(body.get("name"), 160),
            "folder_hint": safe_name(body.get("folder_hint") or "지미 갤러리", 60),
            "taken_at": body.get("taken_at"),
            "size": int(body.get("size") or 0),
            "note": str(body.get("note") or "")[:200],
            "source": safe_name(body.get("source") or "앱", 40),
            "received": 0,
            "state": "uploading",
            "created_at": iso(),
        }
        jsave(os.path.join(path, "meta.json"), meta)
        return self.send_json(200, {"ok": True, "upload_id": iid})

    def h_drive_chunk(self, iid, query):
        path = drive_item_path(iid)
        if not os.path.isdir(path):
            return self.err(404, "upload_not_found")
        raw = self.read_body(MAX_RAW_BODY)
        offset = int((query.get("offset") or ["0"])[0])
        blob = os.path.join(path, "blob")
        mode = "r+b" if os.path.exists(blob) else "wb"
        with open(blob, mode) as f:
            f.seek(offset)
            f.write(raw)
        size = os.path.getsize(blob)
        meta = jload(os.path.join(path, "meta.json")) or {}
        meta["received"] = size
        jsave(os.path.join(path, "meta.json"), meta)
        return self.send_json(200, {"ok": True, "received": size})

    def h_drive_finish(self, iid):
        path = drive_item_path(iid)
        meta = jload(os.path.join(path, "meta.json"))
        blob = os.path.join(path, "blob")
        if not meta or not os.path.exists(blob):
            return self.err(404, "upload_not_found")
        h = hashlib.sha256()
        with open(blob, "rb") as f:
            for chunk in iter(lambda: f.read(1 << 20), b""):
                h.update(chunk)
        meta["sha256"] = h.hexdigest()
        meta["bytes"] = os.path.getsize(blob)
        meta["state"] = "queued"
        jsave(os.path.join(path, "meta.json"), meta)
        return self.send_json(200, {"ok": True, "id": iid, "bytes": meta["bytes"]})

    def h_drive_list(self):
        rows = []
        if os.path.isdir(DRIVE_DIR):
            for iid in os.listdir(DRIVE_DIR):
                meta = jload(os.path.join(drive_item_path(iid), "meta.json"))
                if meta:
                    rows.append(meta)
        rows.sort(key=lambda r: r.get("created_at") or "")
        return self.send_json(200, {"ok": True, "count": len(rows), "items": rows})

    def h_drive_data(self, iid):
        blob = os.path.join(drive_item_path(iid), "blob")
        if not os.path.isfile(blob):
            return self.err(404, "upload_not_found")
        meta = jload(os.path.join(drive_item_path(iid), "meta.json")) or {}
        ctype = "image/png" if str(meta.get("name", "")).lower().endswith(".png") else "image/jpeg"
        with open(blob, "rb") as f:
            data = f.read()
        return self.send_bytes(200, data, ctype)

    def h_drive_done(self, iid):
        path = drive_item_path(iid)
        meta = jload(os.path.join(path, "meta.json"))
        if not meta:
            return self.err(404, "upload_not_found")
        body = self.read_json(1024 * 64)
        meta["state"] = "done"
        meta["drive_path"] = str(body.get("drive_path") or "")[:300]
        meta["drive_url"] = str(body.get("drive_url") or "")[:400]
        meta["done_at"] = iso()
        jsave(os.path.join(path, "meta.json"), meta)
        return self.send_json(200, {"ok": True})

    def h_drive_delete(self, iid):
        path = drive_item_path(iid)
        if not os.path.isdir(path):
            return self.err(404, "upload_not_found")
        shutil.rmtree(path, ignore_errors=True)
        return self.send_json(200, {"ok": True, "deleted": iid})

    def h_stats(self):
        sessions = []
        if os.path.isdir(SESS_DIR):
            for sid in os.listdir(SESS_DIR):
                s = jload(os.path.join(session_path(sid), "session.json")) or {}
                sessions.append({"session_id": sid, "status": s.get("status"),
                                 "photo_count": s.get("photo_count", 0),
                                 "created_at": s.get("created_at")})
        sessions.sort(key=lambda r: r.get("created_at") or "", reverse=True)
        return self.send_json(200, {
            "ok": True,
            "version": VERSION,
            "time": iso(),
            "disk": {"sessions_bytes": dir_size(SESS_DIR), "drive_bytes": dir_size(DRIVE_DIR)},
            "sessions": sessions[:30],
        })


def main():
    os.makedirs(SESS_DIR, exist_ok=True)
    os.makedirs(DRIVE_DIR, exist_ok=True)
    if not TOKEN:
        raise SystemExit("GALLERY_API_TOKEN missing in .env")
    port = int(os.environ.get("GALLERY_PORT", "8788"))
    srv = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    srv.daemon_threads = True
    print("jimi-gallery-api %s listening on 127.0.0.1:%d" % (VERSION, port), flush=True)
    srv.serve_forever()


if __name__ == "__main__":
    main()
