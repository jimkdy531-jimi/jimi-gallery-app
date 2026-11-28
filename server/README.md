# 지미 갤러리 서버 API

`gallery_api.py` — 표준 라이브러리만 쓰는 단일 파일 API 서버(Python 3.12). 원본 사진은 저장하지 않고,
앱이 올린 썸네일(긴 변 640px/JPEG 70)과 메타데이터, 그리고 사용자가 직접 누른 드라이브 백업 대기열만 다룬다.

## 서울 서버 배치 (2026-11-28 기준)

```
/home/ubuntu/jimi_gallery/
  gallery_api.py
  .env                     GALLERY_API_TOKEN=<32자 랜덤>   (chmod 600)
  data/sessions/<sid>/     session.json · photos.json · thumbs/<id>.jpg · plan.json
  data/drive/<id>/         meta.json · blob (지미가 드라이브로 옮긴 뒤 삭제)
```

`/etc/systemd/system/jimi-gallery-api.service`

```ini
[Unit]
Description=Jimi Gallery API (thumbnail sync for smart gallery app)
After=network.target

[Service]
User=ubuntu
WorkingDirectory=/home/ubuntu/jimi_gallery
ExecStart=/usr/bin/python3 /home/ubuntu/jimi_gallery/gallery_api.py
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
```

`/etc/nginx/sites-available/live_api` 의 `server {}` 안, `location /` 앞에 추가:

```nginx
location /gallery/ {
    client_max_body_size 70m;
    proxy_pass http://127.0.0.1:8788/;
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
    proxy_read_timeout 180s;
    proxy_send_timeout 180s;
}
```

## 운영 명령

```bash
sudo systemctl status jimi-gallery-api
curl -s https://3-36-0-31.sslip.io/gallery/health

# 종단 테스트(인증·업로드·정리안·드라이브 대기열·삭제)
GALLERY_TOKEN=... python3 test_api.py

# 지미가 쓰는 도우미
GALLERY_TOKEN=... python3 jimi_gallery_cli.py pending
GALLERY_TOKEN=... python3 jimi_gallery_cli.py fetch <session_id>     # 썸네일 + photos.json 내려받기
GALLERY_TOKEN=... python3 jimi_gallery_cli.py plan <session_id> plan.json
GALLERY_TOKEN=... python3 jimi_gallery_cli.py drive                  # 드라이브 백업 대기열
```

## 정리안(plan.json) 형식

```json
{
  "author": "jimi",
  "summary": "가족 사진은 가족 폴더로, 스크린샷은 삭제 추천",
  "items": [
    {"id": "123", "folder": "가족", "action": "move", "note": "생일", "drive_backup": true},
    {"id": "124", "folder": "스크린샷", "action": "delete", "note": ""}
  ]
}
```

`action` 은 `move` / `keep` / `delete` / `drive`. 앱은 move·drive 만 SD 카드로 복사하고,
복사가 끝난 원본과 delete 대상만 MediaStore 삭제 확인 창에 넘긴다.
