# 어딨지? (Where Is It)

SU LEI LEI NAING · 2023105959 · Mobile/WebService FinalTerm

물건을 선택하여 CCTV의 마지막 발견 장면과 이전 기록을 조회하거나 Android 카메라로 주변 물건을 찾는 앱입니다.

- 서비스: https://sulei2707.pythonanywhere.com/
- 소스코드: https://github.com/suleileinaing/where-is-it
- 웹 조회 계정: 저장소 최상위 `url.txt` 참고

## 주요 기능

- **F1 물건별 마지막 위치·이력 조회:** 사진 속 위치와 발견 시각을 표시하고 계정·종류·CCTV/Phone별 최근 10건을 보관합니다.
- **F2 촬영 품질 안내:** Phone 검색 중 어두움·저상세 입력에 촬영 안내를 표시합니다.
- **UI 개선:** 빠른 선택, 최근 검색 5종, 검색 진행 표시와 중복 클릭 방지를 제공합니다.

## 프로젝트 구성

| 폴더 | 역할 |
|---|---|
| `Edge_System/yolov5` | YOLOv5 검출, CCTV 기록 게시, Phone WebSocket 서버 |
| `Service_System` | Django 웹·REST API, 사진·좌표·발견 시각 저장 |
| `Client_System` | Android Java 앱, 카메라 검색·기록 조회 |

## 실행 환경

- 개발 환경: macOS, Android Studio
- 로컬 Django 환경 (`.venv`): Python 3.11.4
- 로컬 YOLO/Edge 환경 (`.venv-edge`): Python 3.13.7
- PythonAnywhere 배포 환경: Python 3.13으로 구성. 콘솔에서 `python --version`으로 확인합니다.
- Android: API 33 이상 장치 또는 emulator, compile SDK 37, Build Tools 36.0.0
- Gradle 실행 JVM: JetBrains JDK 25 (`Client_System/gradle/gradle-daemon-jvm.properties`)
- Python 패키지·Gradle·YOLO 모델 최초 다운로드에는 인터넷이 필요합니다.
- 실시간 검색에는 Django 서버와 로컬 Edge가 필요합니다. 배포된 웹의 기존 기록 조회에는 Edge 실행이 필요하지 않습니다.

아래 명령은 macOS/Linux shell 기준이며 저장소 최상위에서 시작합니다. Windows에서는 venv 활성화 명령과 경로를 환경에 맞게 바꿉니다.

```bash
git clone https://github.com/suleileinaing/where-is-it.git
cd where-is-it
```

## 설정

| 위치 | 이름 | 용도 |
|---|---|---|
| Edge 환경변수 | `PHOTO_BLOG_HOST` | Django 서비스 기본 주소 |
| Edge 환경변수, 선택 | `EODITJI_CAMERA_NAME` | 기록에 표시할 카메라 이름 |
| Django 환경변수 | `DJANGO_SECRET_KEY` | 비밀키. 없으면 로컬 `.django-secret-key` 파일 사용 |
| Django 환경변수, 배포 | `DJANGO_SETTINGS_MODULE` | WSGI 설정 모듈 |
| `Client_System/local.properties` | `sdk.dir` | 본인 Android SDK 경로 |
| `Client_System/local.properties` | `PHOTO_BASE_URL` | Android에서 접근할 Django 주소 |
| `Client_System/local.properties` | `PHOTO_API_TOKEN` | 조회·저장할 계정의 API token |
| `Client_System/local.properties` | `PHONE_EDGE_URL` | Phone Edge WebSocket 주소 |

Edge 시작 시 사용자명과 비밀번호를 입력합니다. Android token과 Edge 로그인은 같은 계정이어야 합니다. `local.properties`, `.django-secret-key`, `.env`, DB와 개인 키 파일은 Git에서 제외합니다. `url.txt`에는 전용 read-only 조회 계정만 제공하며 개인·관리자 비밀번호와 API token은 공개하지 않습니다.

## 1. Django 서버

배포된 서비스의 기존 기록은 `url.txt`의 조회 계정으로 확인합니다. 본인 카메라로 새 기록을 만들려면 아래와 같이 로컬 서버와 일반 계정을 준비합니다. 로컬 기록은 PythonAnywhere에 올라가지 않습니다.

### 설치 및 DB 초기화

```bash
python3.11 -m venv .venv
source .venv/bin/activate
python -m pip install -r Service_System/requirements.txt
python -c 'from pathlib import Path; from django.core.management.utils import get_random_secret_key; p=Path("Service_System/.django-secret-key"); p.exists() or p.write_text(get_random_secret_key(), encoding="utf-8")'
python Service_System/manage.py migrate
```

### 로컬 계정 생성

```bash
python Service_System/manage.py shell -c '
from getpass import getpass
from django.contrib.auth import get_user_model
from django.contrib.auth.password_validation import validate_password
from django.core.management.base import CommandError
User = get_user_model()
name = input("Choose local username: ").strip()
if not name or User.objects.filter(username=name).exists():
    raise CommandError("Enter a new, non-empty username.")
password = getpass("Password: ")
if password != getpass("Confirm password: "):
    raise CommandError("Passwords do not match.")
user = User(username=name, is_staff=False, is_superuser=False)
validate_password(password, user=user)
user.set_password(password)
user.save()
print("Local account created.")
'
```

기존 로컬 계정이 있으면 생성 단계는 생략합니다. 비밀번호 검증 오류가 나면 다른 비밀번호로 다시 실행합니다.

### API token 생성

```bash
python Service_System/manage.py shell -c '
from django.contrib.auth import get_user_model
from rest_framework.authtoken.models import Token
name = input("Existing local username: ").strip()
user = get_user_model().objects.get(username=name, is_active=True)
token, created = Token.objects.get_or_create(user=user)
print("Local API token (keep private):", token.key)
'
```

출력된 token은 본인 `local.properties`에만 입력하고 캡처하거나 커밋하지 않습니다.

### 서버 실행 — Terminal A

```bash
python Service_System/manage.py runserver 0.0.0.0:8000
```

브라우저에서 `http://127.0.0.1:8000/api-auth/login/`에 접속하여 로컬 계정으로 로그인합니다. 새 계정은 기록이 없습니다. 이 개발 서버는 로컬 시험용입니다.

## 2. Edge 설치

새 Terminal을 열고 저장소 최상위에서 실행합니다.

```bash
python3.13 -m venv .venv-edge
source .venv-edge/bin/activate
python -m pip install -r Edge_System/yolov5/requirements.txt
```

`yolov5s.pt`는 최초 실행 시 자동 다운로드합니다. 실패하면 공식 YOLOv5 pretrained `yolov5s.pt`를 `Edge_System/yolov5/`에 준비합니다. 모델 파일은 Git에서 제외합니다.

## 3. Phone Edge — Terminal B

```bash
source .venv-edge/bin/activate
export PHOTO_BLOG_HOST=http://127.0.0.1:8000
python Edge_System/yolov5/phone_server.py
```

1단계의 로컬 계정으로 로그인합니다. `Phone Edge ready at ws://127.0.0.1:8765`가 나오면 서버를 켜 둡니다.

## 4. Android 앱

1. Android Studio에서 `Client_System` 폴더를 엽니다.
2. SDK와 Gradle JDK를 준비합니다.
3. `Client_System/local.properties`에서 Android Studio가 만든 `sdk.dir`는 유지하고 다음 값을 설정합니다.

```properties
PHOTO_BASE_URL=http://10.0.2.2:8000
PHOTO_API_TOKEN=<본인 로컬 계정의 API token>
PHONE_EDGE_URL=ws://10.0.2.2:8765
```

4. token 설명을 실제 로컬 token으로 바꾸고 Gradle Sync 후 Run으로 다시 빌드합니다.
5. Emulator의 rear camera에 실제 webcam을 배정하고 앱의 카메라 권한을 허용합니다.
6. 홈에서 `병(bottle)`을 선택하고 `카메라로 찾기`를 누릅니다.
7. 발견 후 box·저장 결과를 확인하고 `발견 기록`에서 bottle / Phone Camera로 조회합니다.

Emulator의 `10.0.2.2`는 같은 컴퓨터의 서버에 접근하는 주소입니다. 컴퓨터의 Edge에는 `127.0.0.1`, emulator의 앱에는 `10.0.2.2`를 사용합니다. 다른 Django 서버를 사용할 때는 Edge와 Android 주소, 계정/token을 함께 맞춥니다.

기록 화면은 처음 열 때 사진을 자동으로 불러오지 않습니다. 물건을 선택하고 `기록 찾기`를 누르면 최대 10건, `전체 기록 보기`를 누르면 보관 중인 전체 camera 기록을 조회합니다. `전체 80종 보기`는 물건 선택 목록만 확장합니다.

### macOS camera 배정

개발 시 Mac camera를 CCTV 대용으로, iPhone Continuity Camera를 emulator 입력으로 사용했습니다. iPhone에서 Android 앱을 실행한 구성은 아닙니다.

```bash
~/Library/Android/sdk/emulator/emulator -webcam-list
```

AVD를 종료한 뒤 실제 목록의 번호와 AVD 이름을 사용합니다. 아래는 iPhone이 `webcam1`이었던 개발 환경 예시입니다.

```bash
~/Library/Android/sdk/emulator/emulator -avd Medium_Phone -camera-back webcam1 -camera-front webcam1 -no-snapshot
```

## 5. CCTV Edge — Terminal C

```bash
source .venv-edge/bin/activate
export PHOTO_BLOG_HOST=http://127.0.0.1:8000
python Edge_System/yolov5/detect.py --source 0 --source-type cctv --view-img --nosave
```

같은 로컬 계정으로 로그인합니다. `--source 0`은 예시이므로 본인 OpenCV camera 번호로 바꿉니다. 개발 환경에서 Mac camera는 `--source 1`로 동작했습니다. `--nosave`는 로컬 영상 저장만 끄며 Django 게시를 막지 않습니다.

- bottle을 비추고 Terminal의 저장 로그와 로컬 웹 기록을 확인합니다.
- bottle을 다른 위치로 옮기고 손을 치운 뒤 잠시 기다립니다. 위치·개수 변화가 확인되면 새 기록을 저장합니다.
- Android의 `방에서 찾기`와 `발견 기록`에서 bottle / CCTV 기록을 확인합니다.

두 camera를 동시에 쓰려면 서로 다른 장치를 배정합니다. camera가 하나면 Phone 검색과 emulator를 종료하여 장치를 해제하고 CCTV를 실행합니다. CCTV 종료 후 emulator를 다시 열어 저장된 기록을 조회할 수 있습니다.

## 테스트

Edge:

```bash
source .venv-edge/bin/activate
cd Edge_System/yolov5
python -m unittest test_phone_server
```

Django — 저장소 최상위의 별도 Terminal:

```bash
source .venv/bin/activate
python Service_System/manage.py test blog
```

Android:

```bash
cd Client_System
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

## 동일 영상 비교 실행

`tools/compare_ch08.py`는 ch08의 클래스 미검출→검출 게시 규칙과 현재 위치 이력 규칙을 같은 영상으로 비교합니다. 두 모드는 현재 YOLO 추론·인증·REST 저장 코드를 공통으로 사용하므로 강의 원본 시스템 전체의 비교가 아닙니다. bottle(COCO 39), confidence 0.25로 고정합니다.

먼저 위 절차로 Django와 쓰기 가능한 로컬 계정을 준비합니다. 다른 CCTV/Phone 업로드를 중지한 뒤 저장소 최상위에서 다음을 실행합니다.

```bash
source .venv-edge/bin/activate
export PHOTO_BLOG_HOST=http://127.0.0.1:8000
python tools/compare_ch08.py --mode baseline --source '/path/to/your_video.mp4' --view-img
python tools/compare_ch08.py --mode current --source '/path/to/your_video.mp4' --view-img
```

두 명령에는 같은 본인 촬영 영상 경로를 지정합니다. 각 실행에서 쓰기 가능한 계정으로 로그인합니다. `prof5959` 조회 계정은 사용할 수 없습니다. 실제 Django 게시와 최근 10건 보관 규칙이 적용되므로 기존 시연 자료와 분리된 로컬 계정을 사용합니다.

실행 후 `MEASURED RESULT`의 성공 게시 건수를 확인합니다. 게시 건수가 많다는 것만으로 개선을 판단하지 않고, 기록한 서로 다른 위치와 중복·이동 중 장면을 함께 확인합니다. 제출자의 측정은 baseline 2건, current 4건이며 저장 효율의 개선은 입증하지 못했습니다. 영상과 비밀번호·token은 공개하지 않습니다.

## PythonAnywhere 배포

- WSGI 설정 모듈: `mysite.settings_cloud`
- WSGI에서 프로젝트 경로, virtualenv 및 비공개 secret을 설정합니다.
- `/static/`은 `Service_System/staticfiles`, `/media/`는 `Service_System/media`에 연결합니다.
- 배포 source의 `Service_System` 폴더에서 다음 명령을 실행하고 Web 탭에서 Reload합니다.

```bash
python manage.py migrate --settings=mysite.settings_cloud
python manage.py collectstatic --noinput --settings=mysite.settings_cloud
python manage.py check --settings=mysite.settings_cloud
```

Edge 검출·WebSocket 서버는 PythonAnywhere WSGI가 아닌 로컬 컴퓨터에서 실행합니다. Bash console의 환경변수는 WSGI worker에 자동 전달되지 않으므로 worker에도 secret을 설정해야 합니다.

기존 demo owner의 기록을 읽는 전용 조회 계정은 운영자가 다음 명령으로 생성합니다. 이미 제공된 조회 계정을 사용하는 경우 실행할 필요가 없습니다.

```bash
python manage.py create_demo_viewer OWNER VIEWER --settings=mysite.settings_cloud
```

`OWNER`는 기록 소유자, `VIEWER`는 새 조회 계정 이름으로 바꿉니다. 이 계정은 지정 소유자의 published CCTV/Phone 기록만 읽으며 업로드·수정·삭제는 거부합니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 로그인 실패 | Django 주소와 로컬/cloud 계정을 혼동하지 않았는지 확인 |
| HTTP 401 | Android token과 Edge 계정이 같은지 확인하고 설정 변경 후 재빌드 |
| 연결 실패 | Django 8000·Phone Edge 8765 실행 여부, emulator 주소와 네트워크 확인 |
| 검은 camera 화면 | 카메라 권한, 실제 webcam 배정, 다른 프로그램의 장치 사용 여부 확인 |
| 빈 기록 | 새 계정은 비어 있음. 저장 성공 후 같은 물건·입력 종류로 조회 |

각 서버는 해당 Terminal에서 `Ctrl+C`로 종료합니다.

## 한계

- COCO 80종 지원 모델을 사용하며 bottle/laptop 등 일부 물건으로 실행했습니다. 80종 모두를 실물로 검증한 것은 아닙니다.
- 같은 종류의 개별 물건 ID를 구분하지 못하며 가림·오검출·검출 개수 변화로 중복이나 누락이 생길 수 있습니다. 안경·열쇠 등 미지원 물건과 완전히 가려진 물건은 검출할 수 없습니다.
- 종류·계정·입력별 최근 10건 이전 기록은 삭제됩니다. Edge 재시작 시 메모리의 위치 기준은 초기화됩니다.
- F2는 밝기·경계량 추정이며 실제 거리·가림·초점 실패를 확정하지 않습니다.
- 실시간 검색에는 Edge가 필요합니다. 앱 내 회원가입·로그인, 사용자별 Edge pairing, 공개 인터넷 WSS 서비스는 구현하지 않았습니다.
- 실제 Android 단말과 IP CCTV 연결은 검증하지 않았습니다. 물리 단말은 같은 LAN의 컴퓨터 IP, Django ALLOWED_HOSTS, Phone Edge `--host 0.0.0.0` 및 방화벽 설정이 추가로 필요합니다.
- 동일 영상 비교에서 기본 출현 규칙 재현은 2건, 현재 방식은 4건을 저장했습니다. 현재 방식에 이동 중 장면이 포함되어 저장 효율의 개선을 입증하지 못했습니다. 비교 script는 `tools/compare_ch08.py`로 제공하며 개인 원본 영상은 제출 Git에 포함하지 않습니다.
