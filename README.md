# 지미 갤러리 (Jimi Gallery)

김동윤 님의 폰 사진을 **삼성 갤러리처럼 매일 보고, SD 카드로 정리하고, 지미에게 분류를 맡기는** 안드로이드 앱입니다.

- 설치 파일: Releases 의 `Jimi-Gallery-v2.2.6.apk` (같은 패키지·같은 키로 서명 → 덮어쓰기 업데이트)
- 서울 서버 API: `https://3-36-0-31.sslip.io/gallery` (health: `/gallery/health`)

## 핵심 원칙

- **원본 사진은 폰과 SD 카드에만 있습니다.** 서버에는 지미가 분류할 때 쓰는 썸네일(긴 변 640px, JPEG 70)과 사진 정보만 올라가고, 정리가 끝나면 앱에서 서버 썸네일을 지울 수 있습니다.
- 구글 드라이브 백업은 사용자가 직접 누를 때만 동작합니다(서울 서버 대기열 경유 또는 폰의 드라이브 앱 공유).
- API 토큰·서명 키는 코드/저장소에 넣지 않습니다. 토큰은 앱 설정 화면에서 입력하고 폰에만 저장됩니다.

## 선택 방식 (v1.0.6)

- **드래그 다중 선택**: 사진을 길게 누르면 선택되며 드래그 선택이 시작됩니다. 손을 떼지 않고 끌면
  지나간 구간이 연달아 선택(이미 선택된 사진에서 시작하면 연달아 해제)되고, 위·아래 가장자리에서는 자동 스크롤됩니다.
  되돌아가면 범위가 줄어듭니다. 손을 떼면 선택은 그대로 남습니다.
- **전체 선택 · 전체 해제 · 선택 해제**: 선택 바 첫 줄에 있으며, 지금 화면에 보이는 사진(`screenPhotos`) 기준입니다.
- 길게 누르기 전에 손가락이 움직이면 일반 스크롤로 처리되어 드래그 선택이 시작되지 않습니다.
- 드래그 중에는 목록을 다시 만들지 않고 보이는 칸의 ✓ 표시만 켜고 끕니다(손가락 밑 칸이 사라져 제스처가 끊기는 것을 막습니다).

## 기능 (v2.2.0)

| 탭 | 기능 |
| --- | --- |
| 사진 | **대표 사진 히어로(`최근 항목` + 이미지/동영상 수)**, 날짜 묶음 그리드(`오늘`·`어제`·날짜), **핀치로 3·4·5열**, **일/월/연도 보기**, 유형 칩, **정렬(최신·오래된·이름·크기)**, **앨범 거르기**, 검색(이름·폴더·연도·월·날짜·유형), **길게 눌러 끌면 한꺼번에 선택**, 썸네일 왼쪽 위 선택 원 + 오른쪽 아래 **⤢ 크게 보기**, 아래 알약 `만들기·공유·삭제·더보기` |
| 앨범 | **주요 앨범 + 모두 보기**, 스마트 앨범(최근 항목·동영상·즐겨찾기·스크린샷·휴지통) + 폰 폴더 3열 둥근 카드, **연도 위 배지 + 이름 두 줄**, **카메라/SD 배지**, **길게 눌러 앨범 선택 → 그룹 생성·이동·공유·삭제·더보기(이름·숨기기)**, 그룹(폴더 묶음) 화면 |
| 만들기 | **콜라주**(최대 9장·자동 배치), **GIF 애니메이션**(최대 30장·0.2/0.5/1초), **슬라이드쇼** |
| 정리 | 비울 수 있는 공간 요약, 중복·유사 사진(크기+촬영시각+해상도), 스크린샷, 10MB 이상 큰 사진, 휴지통(복원·영구 삭제·**비우기**, v2.2.2 부터 **폰 공용 휴지통**), SD 카드 폴더 지정 |
| 지미 | 진행 상황 카드(진행 바·퍼센트·건수), 썸네일 업로드 → 정리안 불러오기 → SD 카드에 적용, 즐겨찾기(★) 드라이브 백업, 세션(서버 썸네일) 삭제 |
| 보기 | 위 원형 뒤로가기 + 알약 캡슐(**슬라이드쇼·화면 맞춤/채우기·⋮**), 아래 5칸 알약(**♡ ✎ ⓘ 공유 🗑**), 좌우 스와이프 이전·다음, 핀치 줌·두 번 탭, **확대 중에는 이동만(확대 유지)**, 아래로 밀어 닫기, 위로 밀어 EXIF 정보, 동영상 내장 플레이어, **배경화면·PDF·인쇄·회전(보기)·이름·폴더 이동** |
| 편집 | 90도 회전·좌우 반전·자르기(자유/1:1/4:3/16:9)·밝기/대비/채도 + **필터 9종·글자·그리기·모자이크**, 사본 저장(원본 보존) |

## 백그라운드 업로드 (v1.0.1)

- '지미에게 정리 맡기기'는 `JimiUploadService`(포그라운드 서비스, `foregroundServiceType="dataSync"`)에서 돈다.
  화면을 나가거나 꺼도 업로드가 이어지고, 알림창에 `24 / 120장 업로드 중 · 20%` 가 표시된다(알림에서 취소 가능).
- 진행 상태는 `JimiJobStore`(SharedPreferences `jimi_gallery`)에 저장돼 앱을 다시 열면 복원되고,
  중단됐으면 `이어서 업로드`로 남은 장부터 보낸다. 서버는 같은 사진 ID를 겹쳐 받아도 한 장으로 유지한다.
- Android 13+ `POST_NOTIFICATIONS` 런타임 권한, `FOREGROUND_SERVICE`·`FOREGROUND_SERVICE_DATA_SYNC`·`WAKE_LOCK` 선언.
- 이미 돌고 있는 작업은 다시 시작하지 않는다(서비스 실행 플래그).
| 사진 크게 보기 | 좌우 밀기 이전·다음, 위로 밀기 삭제, 아래로 밀기 닫기, ★ 중요, 드라이브 공유 |

큰 글씨(15~22sp), 높은 대비, 한국어 UI — 노안에 맞춘 화면입니다. Android 8.0(API 26) 이상.

## SD 카드 정리 방식

1. 설정 → **SD 카드 폴더 고르기** (SAF `ACTION_OPEN_DOCUMENT_TREE`)로 폴더를 한 번 지정합니다.
2. 앱이 그 아래 `가족`, `부동산·토지`, `세방·업무`, `영수증·계약서`, `차량·버스`, `일상`, `스크린샷` 폴더를 만들고 사진을 정리합니다.
   - **지정한 폴더 안(SD 카드)에 이미 있는 원본은 `DocumentsContract.moveDocument` 로 복사 없이 폴더만 옮깁니다.**
   - 다른 저장소(폰 내부)의 사진은 복사하고, 대상 폴더에 같은 이름·크기의 파일이 이미 있으면 건너뜁니다.
3. 정리가 끝난 원본만 Android 의 `MediaStore.createDeleteRequest` 확인 창을 거쳐 삭제합니다(사용자가 취소하면 원본 유지).

## 사진 편집 (v2.1.0)

- 뷰어 아래 알약 메뉴의 **편집**(`ic_tune`)에서 `PhotoEditorActivity` 가 열린다.
- 90도 회전(좌/우), 좌우 반전, 자르기(자유·1:1·4:3·16:9, 모서리·변 손잡이), 밝기·대비·채도 슬라이더.
- **사본으로 저장**(원본 폴더 또는 `Pictures/JimiGallery`, `이름_편집_날짜.jpg`)이 기본이고,
  원본 덮어쓰기는 Android 11+ 에서 `MediaStore.createWriteRequest` 확인창을 거친다.
- 미리보기와 저장이 `PhotoRenderer` 하나를 쓰고, 회전·자르기 값은 `core/PhotoEdit.kt`(`EditSpec`·`CropRect`·`CropMath`)에
  들어 있어 화면 없이도 계산을 테스트한다.

## 화면 구성 (v2.0.0)

- **다크 One UI**: 순수 검정(`#000000`) + 정교한 표면(`#121214`·`#1C1C1F`) + 파란 포인트(`#4C8DFF`).
  테두리·카드를 걷어내고 사진이 주인공이 되도록 여백과 간격(1~2dp)으로 구분합니다.
- **반투명 플로팅 알약 네비게이션**: `사진 · 앨범 · 정리 · 지미`, 선택 탭은 파란 아이콘 + 알약 배경.
- **콜랩싱 헤더**: 큰 제목이 스크롤에 따라 작아지고 부제가 사라집니다.
- **앨범 탭**: 스마트 앨범 가로 타일 + 폰 폴더 3열 정사각 둥근 카드(대표 사진 + 아래쪽 그라데이션 + 이름 + 장수).
- **큰 글씨**: 모든 제목·버튼·시트가 `sp`·`wrap_content`·`maxLines`·`ellipsize`로 글씨 2배에서도 잘리지 않습니다.
- **표준 뒤로가기**(`OnBackPressedDispatcher`): 선택 해제 → 결과·휴지통 닫기 → 앨범 목록 → 검색 해제 → 필터 해제 → 사진 탭 → (맨 위에서) 두 번 눌러 종료(2초 이내).

## 휴지통 — 폰 공용 휴지통 (v2.2.2)

- 사진을 지우면 **폰의 공용 휴지통**(`MediaStore.createTrashRequest`)으로 옮깁니다. 시스템 확인창에서 '허용'을 한 번 누르면 됩니다.
- 옮긴 사진은 **지미 갤러리와 삼성 갤러리 모두의 목록에서 즉시 빠집니다** — 같은 사진을 두 번 지울 필요가 없습니다.
- 30일 뒤에는 폰이 자동으로 지웁니다(`MediaStore.MediaColumns.DATE_EXPIRES`). 그 전에 앱의 **휴지통** 화면에서 골라
  **복원**(`createTrashRequest(..., false)`)하거나 **영구 삭제**(`createDeleteRequest`)할 수 있습니다.
- 확인창은 800장씩 나눠 띄웁니다(`core/TrashPolicy.BATCH_SIZE`, API 상한 2,000장). 4,683장도 차례로 처리합니다.
- 안드로이드 정책상 휴지통에 들어간 사진은 **다른 앱의 목록에서는 보이지 않습니다**(그래서 삼성 갤러리에서도 사라집니다).
  복원·영구 삭제는 지미 갤러리의 휴지통 화면에서 합니다.
- **안드로이드 10 이하**에는 공용 휴지통 API 가 없어 예전처럼 앱 안에서 '지운 표시'로 감춥니다(`core/TrashLog`).
  예전 버전에서 앱 휴지통에 남은 사진은 휴지통 화면의 **[공용 휴지통으로 옮기기]** 로 한 번에 모을 수 있습니다.
- 코드: `SystemTrash`(API 30+ 연결·테스트 스위치), `core/TrashPolicy`(버전 기준·묶음·안내 문구),
  `PhotoRepository.loadTrashed()`(기본 조회는 `MATCH_EXCLUDE`, 휴지통 화면은 `MATCH_ONLY`).

## '지미' 탭 = 한 번에 1단계 (v1.0.4)

- 맨 위 카드에 상태별 **핵심 버튼 하나**(필요할 때만 보조 하나)만 둔다:
  `지미에게 정리 맡기기` → (`업로드 취소`) → `정리안 지금 확인` → `SD 카드에 적용`(+`미리보기`) →
  (`적용 중단`) → `남은 옛날 원본 정리하기` / `새로 정리 맡기기`, 실패 시 `이어서 하기`·`처음부터 다시 하기`.
- `지미 정리안` 카드의 중복 버튼(`정리안 불러오기`·`SD 카드에 적용`)은 없앴다.
- 서버 주소·토큰·연결 확인·서버 썸네일 지우기는 **설정** 화면으로 옮겼다(토큰이 없을 때만 맨 위에 안내 한 줄).
- `중요 사진 드라이브 백업` 카드는 ★ 사진이 없으면 한 줄로 접힌다.

## SD 카드 적용 백그라운드화 (v1.0.3)

- `SD 카드에 적용`은 `JimiApplyService`(포그라운드 서비스, `foregroundServiceType="dataSync"`)에서 돈다.
  화면을 나가거나 꺼도 끝까지 진행되고, 알림창에 `12 / 4,683장 복사 중 · 0% · 지금: 폴더` 가 표시된다(알림에서 멈추기 가능).
- 진행 상태(복사한 장수·현재 폴더)는 `JimiJobStore`(SharedPreferences `jimi_gallery`, 키 `job_op`/`job_current_folder`)에 남는다.
- 중단 후 다시 적용하면 이미 정리된 사진은 건너뛰고 나머지만 이어서 한다(중복 사본을 만들지 않는다).
- 복사가 끝나면 지울 원본 ID 를 `apply_pending_delete` 에 저장하고
  `SD 카드 복사 완료! 앱을 열어 원본 정리를 마무리해 주세요` 알림을 띄운다. 앱의 `지미` 탭에서 800장씩 확인창을 띄워 정리한다.
- 서버 `complete()` 보고는 서비스가 끝나는 시점에 한 번 수행한다.

## 서버 API (요약)

| 메서드 | 경로 | 설명 |
| --- | --- | --- |
| GET | `/health` | 상태(인증 없음) |
| POST | `/sessions` | 세션 생성 |
| POST | `/sessions/{id}/photos` | 썸네일+메타데이터 업로드 |
| GET | `/sessions/{id}/photos` | 사진 목록 |
| GET | `/sessions/{id}/photos/{pid}/thumb.jpg` | 썸네일 |
| GET/POST | `/sessions/{id}/plan` | 지미 정리안 조회/작성 |
| POST | `/sessions/{id}/complete` | 적용 완료 표시 |
| DELETE | `/sessions/{id}` | 세션·썸네일 삭제 |
| GET | `/sessions/pending` | 정리안이 필요한 세션 |
| POST | `/drive` → `PUT /drive/{id}?offset=` → `/finish` | 고화질 백업 대기열 |
| GET | `/drive/{id}/data` | 지미가 내려받아 드라이브로 업로드 |

모든 요청(health 제외)은 `X-API-Token` 헤더가 필요합니다.

## 빌드

```bash
# 로컬
printf 'storeFile=keystore/jimi-gallery.p12\nstorePassword=...\nkeyAlias=jimigallery\nkeyPassword=...\n' > keystore.properties
gradle :app:testReleaseUnitTest :app:assembleRelease
```

GitHub Actions(`Build APK`)는 secrets `JIMI_KEYSTORE_BASE64`, `JIMI_KEYSTORE_PASSWORD` 를 사용해 테스트 → 린트 → 릴리스 APK → GitHub Release(`v2.1.0`)까지 자동으로 합니다.

> 이 개발 환경처럼 Maven 다운로드가 막힌 곳에서 로컬 빌드할 때는 SDK 의 aapt2 를 지정합니다:
> `gradle :app:assembleRelease --offline -Pandroid.aapt2FromMavenOverride=$ANDROID_HOME/build-tools/34.0.0/aapt2`

## 릴리스 APK (`release/`)

- `release/Jimi-Gallery-v<버전>.apk` 는 **릴리스 키로 서명한 배포본**입니다(같은 키로 서명해 덮어쓰기 업데이트 유지).
  CI 가 시크릿 릴리스 키로 서명하지 못하는 환경에서도 Release 에 올바른 서명 APK 가 올라가도록 두는 파일입니다
  (`ci/publish.sh` 가 이 파일을 우선 업로드).
- 릴리스 키(`keystore/`)·비밀번호는 저장소에 넣지 않습니다(`.gitignore`).

## 구조

```
app/src/main/java/com/kimdongyun/jimigallery/
  core/            순수 로직(JSON, 분류, 중복 탐지, 정리안 파싱, 업로드 계산, 진행률 문구, 앨범 이름 연도, 편집 계산) — JVM 단위 테스트 대상
  MainActivity     사진·폴더·정리·지미 4탭
  PhotoActivity    사진 크게 보기(스와이프·확대 이동)
  PhotoEditorActivity 사진 편집(회전·반전·자르기·밝기/대비/채도, 사본/덮어쓰기 저장)
  CropOverlayView  자르기 손잡이·비율 고정 화면
  PhotoRenderer    편집 값을 사진에 그리는 한 곳(미리보기=저장)
  SettingsActivity 서버 주소·토큰·SD 폴더·폴더 이름
  SdCardStore      SAF 폴더 생성·복사
  JimiClient       서울 서버 API
  JimiUploadService 백그라운드 업로드(포그라운드 알림·진행률)
  JimiApplyService 백그라운드 SD 카드 정리(포그라운드 알림·진행률·원본 정리 대기열)
  JimiJobStore     업로드 진행 상태 영속 저장(SharedPreferences)
  ThumbnailBuilder 썸네일 생성(640px/JPEG 70, ImageDecoder 폴백)
```

## 0장 업로드 방지 (v1.0.2)

- 업로드가 끝나면 **실제 올라간 장수**와 **서버 `photo_count`** 를 확인하고, 0장이면 `FAILED` 로 끝낸다
  (`UploadGuard.verdict` — 순수 Kotlin, 단위 테스트 대상). 절대 `WAITING_JIMI`(지미 분류 대기)로 넘기지 않는다.
- 썸네일 실패는 `ThumbAttempt` 에 단계별 사유(사진 이름·MIME·예외 클래스명·메시지)를 모아 화면·알림에 남긴다.
- 폴백: BitmapFactory → ImageDecoder(API 28+, HEIC/AVIF·EXIF 회전) → MediaStore `EXTERNAL_CONTENT_URI` URI 재시도.
- Android 14+ '일부 사진만 허용'(`READ_MEDIA_VISUAL_USER_SELECTED`) 상태를 구분해 안내한다.
