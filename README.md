# 어딨지? (Where Is It)

SU LEI LEI NAING · 2023105959 · Mobile/WebService FinalTerm

서비스: https://sulei2707.pythonanywhere.com/

소스: https://github.com/suleileinaing/where-is-it

물건을 선택하면 CCTV의 마지막 발견 장면과 이전 장면을 조회하거나, Android 카메라 영상을 로컬 Edge로 보내 물건을 찾습니다. YOLOv5s의 COCO 80개 클래스를 사용하며, 사용자에게는 자주 찾는 생활용품 목록을 먼저 보여 줍니다.

## 구성

| 폴더 | 역할 |
|---|---|
| `Edge_System/yolov5` | CCTV 검출·위치 변화 판단·cloud 게시, Phone WebSocket 검출 |
| `Service_System` | Django REST API, 웹 기록 조회, 좌표·시각·사진 보관 |
| `Client_System` | Android Java 앱, CameraX 촬영, OkHttp 통신 |

공통 기능은 YOLO 검출·Django 게시·Android 목록 조회입니다. 추가 기능은 F1 물건별 마지막 위치/이력 조회와 F2 촬영 품질 안내입니다. 빠른 선택과 최근 검색 5개는 UI 개선입니다.

## 실행 전 준비

- 아래 명령은 저장소 최상위에서 시작하는 macOS/Linux shell 예시입니다.
- 개발 환경: Python 3.13, Android Studio, Android SDK API 37 / Build Tools 36.0.0.
- Android Gradle JVM은 저장소의 `Client_System/gradle/gradle-daemon-jvm.properties`에 있는 JetBrains JDK 25 조건을 사용합니다. Java 소스 호환 버전 11과 Gradle 실행 JDK는 서로 다른 설정입니다.
- Python 패키지·Gradle·모델 최초 다운로드에는 인터넷이 필요합니다.
- 웹 기록 조회에는 cloud 서비스만 있으면 됩니다. 실시간 카메라 검색에는 로컬 `phone_server.py`, CCTV의 새 기록 생성에는 `detect.py`가 실행 중이어야 합니다.
- 카메라 권한을 허용하고 두 프로그램에 서로 다른 실제 카메라를 배정합니다.

## 설정 이름 (실제 값은 저장소에 넣지 않음)

| 구분 | 이름 | 용도 |
|---|---|---|
| Edge 환경변수 | `PHOTO_BLOG_HOST` | Django 서비스의 기본 주소. 각 Terminal에 설정 |
| Edge 환경변수, 선택 | `EODITJI_CAMERA_NAME` | 기록에 표시할 카메라 이름 |
| Django 환경변수 | `DJANGO_SECRET_KEY` | Django 비밀키. 없으면 로컬의 무시된 `.django-secret-key` 파일을 읽음 |
| Django 환경변수, cloud | `DJANGO_SETTINGS_MODULE` | PythonAnywhere WSGI에서 cloud 설정 모듈 선택 |
| Android 로컬 Gradle 속성 | `sdk.dir` | 본인 컴퓨터의 Android SDK 위치 |
| Android 로컬 Gradle 속성 | `PHOTO_BASE_URL` | Django 서비스 기본 주소 |
| Android 로컬 Gradle 속성 | `PHOTO_API_TOKEN` | 조회할 계정의 API 토큰 |
| Android 로컬 Gradle 속성 | `PHONE_EDGE_URL` | 로컬 Phone Edge WebSocket 주소 |

Android의 네 속성은 환경변수가 아니라 **`Client_System/local.properties`에서 읽는 값**입니다. 이 파일은 Git에서 제외합니다. 비어 있는 토큰으로는 본인 기록을 조회할 수 없습니다. Phone Edge에 로그인하는 계정과 앱 토큰의 계정이 같아야 합니다. Edge는 시작할 때 사용자명과 비밀번호를 대화식으로 입력받습니다. 비밀번호나 토큰을 명령줄에 쓰지 않습니다.

`local.properties`, `.django-secret-key`, `.env`, 개인 키 파일과 DB는 업로드하지 않습니다. 공개 `url.txt`에는 서비스·소스 URL과 비공개 계정 전달 안내만 둡니다. 계정 비밀번호는 `.private-grading/` 또는 LMS 비공개 제출로 별도 전달합니다.

## 1. 로컬 Django를 새로 실행할 때

이미 배포된 cloud를 이용하는 경우 이 로컬 서버는 동시에 실행할 필요가 없습니다.

```bash
python3.13 -m venv .venv
source .venv/bin/activate
python -m pip install -r Service_System/requirements.txt
export DJANGO_SECRET_KEY="$(python -c 'from django.core.management.utils import get_random_secret_key; print(get_random_secret_key())')"
python Service_System/manage.py migrate
python Service_System/manage.py createsuperuser
python Service_System/manage.py runserver 127.0.0.1:8000
```

`createsuperuser`는 로컬 관리자 초기 설정용입니다. 교수님에게 관리자 계정을 제공하지 않습니다. Android API 토큰은 Django admin의 Tokens에서 해당 테스트 계정에 생성하고 본인 `local.properties`에만 입력합니다.

## 2. Edge 설치 (최초 한 번)

```bash
python3.13 -m venv .venv-edge
source .venv-edge/bin/activate
python -m pip install -r Edge_System/yolov5/requirements.txt
```

`yolov5s.pt`는 Git에서 제외합니다. 기본 실행 시 YOLOv5의 모델 다운로드 경로를 사용합니다. 내려받지 못하면 공식 YOLOv5 pretrained `yolov5s.pt`를 `Edge_System/yolov5/`에 준비한 뒤 다시 실행합니다.

## 3. CCTV (Terminal A)

```bash
source .venv-edge/bin/activate
export PHOTO_BLOG_HOST='<Django 서비스 기본 주소>'
python Edge_System/yolov5/detect.py --source 0 --source-type cctv --view-img --nosave
```

`<...>`는 설명용 자리이므로 본인 환경에서 바꿉니다. `--source`는 OpenCV의 카메라 번호입니다. 번호는 연결 상태에 따라 바뀝니다. 두 카메라를 사용한 마지막 개발 시험에서는 Mac camera가 `--source 1`이었습니다. `--source 0`을 모든 컴퓨터에 고정된 Mac camera라고 가정하지 않습니다.

지원되는 IP camera 스트림 주소를 `--source`에 넣는 구성도 가능하지만, 실제 IP CCTV 연결은 이번 시험에서 검증하지 않았습니다. `--nosave`는 YOLO 로컬 영상 저장을 끄며 Django 기록 게시를 끄는 옵션이 아닙니다.

CCTV는 실행 중 프레임을 계속 검사합니다. 한 종류의 정규화 중심 위치가 기준 이상 이동하거나 검출 개수가 달라지면 확인 절차 후 새 이력을 저장합니다. 다른 종류만 움직이면 정지한 물건의 이력은 늘리지 않고 마지막 발견 시각을 갱신합니다. 이는 클래스 중심 비교이며 개별 물건의 ID 추적이 아닙니다.

## 4. Phone Edge (별도 Terminal B)

```bash
source .venv-edge/bin/activate
export PHOTO_BLOG_HOST='<Django 서비스 기본 주소>'
python Edge_System/yolov5/phone_server.py
```

기본 수신은 Mac의 loopback WebSocket, TCP 8765입니다. Android emulator에서는 호스트 Mac을 `10.0.2.2`로 접근합니다. `PHOTO_BASE_URL`은 cloud HTTPS 주소이고 `PHONE_EDGE_URL`은 로컬 Edge 주소로, 용도가 다릅니다. 앱은 `PHONE_EDGE_URL`을 `local.properties`에서 읽으며 기본값은 emulator용 주소입니다.

실제 Android 단말에서 사용할 경우 같은 LAN의 Edge 주소를 `PHONE_EDGE_URL`에 설정하고 서버에 `--host 0.0.0.0`을 지정해야 합니다. 이 물리 단말 구성과 외부망 원격 접속은 이번 제출에서 검증하지 않았습니다. 현재 WS 서버는 로그인한 단일 계정용이며 여러 사용자별 Edge 배정과 공개 WSS 서비스는 구현 범위 밖입니다.

## 5. Android 실행

1. Android Studio에서 **`Client_System` 폴더**를 엽니다.
2. SDK와 Gradle JDK를 준비하고 Gradle Sync를 완료합니다.
3. 본인 `Client_System/local.properties`에 위 설정 이름들의 값을 입력합니다. 파일을 캡처하거나 Git에 추가하지 않습니다.
4. API 33 이상 장치 또는 emulator를 선택하고 Run을 누릅니다.
5. 카메라 권한을 허용하고 물건을 선택합니다.
6. `방에서 찾기`는 cloud CCTV 기록을, `카메라로 찾기`는 Phone Edge를 사용합니다.

빌드 확인:

```bash
cd Client_System
./gradlew assembleDebug
```

### Mac webcam과 iPhone을 나눠 사용한 emulator 시험

macOS Continuity Camera로 연결한 iPhone을 emulator 입력으로 사용했습니다. 이는 iPhone에서 Android 앱을 직접 실행한 것이 아닙니다. 두 카메라가 모두 연결된 상태에서 다음을 확인합니다.

```bash
~/Library/Android/sdk/emulator/emulator -webcam-list
```

개발 당시 iPhone이 `webcam1`로 나열되었을 때, 종료된 AVD를 다음과 같이 시작했습니다.

```bash
~/Library/Android/sdk/emulator/emulator -avd Medium_Phone -camera-back webcam1 -camera-front webcam1 -no-snapshot
```

카메라 번호와 AVD 이름은 본인 환경에 맞춥니다. 앱에서 iPhone 렌즈를 가려 실제 입력을 확인한 뒤 CCTV의 Mac 입력을 확인합니다. iPhone에서 Disconnect를 누르거나 다른 AVD를 새로 시작하면 다시 배정해야 할 수 있습니다.

## 6. PythonAnywhere

- Django WSGI: `mysite.settings_cloud`를 사용합니다.
- WSGI에서 프로젝트 경로를 등록하고 secret을 비공개 설정으로 준비합니다.
- Web 탭에서 선택한 virtualenv의 Python 버전과 패키지를 맞춥니다.
- 배포 후 migrate / collectstatic을 실행하고 Reload합니다.
- `/static/`은 해당 프로젝트의 `Service_System/staticfiles`, `/media/`는 `Service_System/media`에 연결합니다. 이전 프로젝트 경로를 사용하지 않습니다.
- 모델 검출과 Phone WebSocket 서버는 PythonAnywhere WSGI에서 실행하지 않고 로컬 Edge에서 실행합니다.

cloud source directory에서 실행:

```bash
python manage.py migrate --settings=mysite.settings_cloud
python manage.py collectstatic --noinput --settings=mysite.settings_cloud
python manage.py check --settings=mysite.settings_cloud
```

비밀키를 환경변수로 설정하는 경우 WSGI worker에도 있어야 합니다. Bash console에서만 `export`한 값은 웹 worker로 자동 전달되지 않습니다. 기존 DB와 media를 덮어쓰지 않습니다.

## 7. 검증

```bash
source .venv-edge/bin/activate
cd Edge_System/yolov5
python -m unittest test_phone_server
```

별도 Terminal, 저장소 최상위에서:

```bash
source .venv/bin/activate
python Service_System/manage.py test blog
```

Android 품질 단위 테스트:

```bash
cd Client_System
./gradlew testDebugUnitTest
```

수동 시험: 정지한 bottle 주변에서 사람만 이동해도 bottle 이력이 늘지 않는지, bottle을 실제로 이동하면 새 이력이 생기는지, 어둠/저상세 안내 및 정상 입력에서 안내 해제를 확인합니다. 자동 테스트는 실제 카메라·cloud 연결을 대신하지 않습니다.

## 한계 및 제출

- COCO 80종 지원 모델 사용과 80종 각각의 실물 검증은 다릅니다. 이번 실행 시험은 bottle/laptop 등 일부 물건으로 진행했습니다.
- 안경·열쇠와 완전히 가려진 물건을 인식하지 못합니다. 같은 종류의 서로 다른 물건을 구분하지 못합니다.
- 종류·계정·CCTV/Phone별 최근 10건을 보관합니다. 사진 한 장은 같은 순간 저장 대상이 된 여러 종류가 공유할 수 있습니다.
- 검출 흔들림·가림·같은 종류의 검출 개수 변화가 추가 이력을 만들 수 있습니다. Edge 재시작 시 메모리의 위치 기준은 초기화됩니다.
- 촬영 품질 안내는 밝기·경계량 추정입니다. 거리나 가림을 직접 측정하지 않습니다.
- 서버와 조회용 계정을 채점 종료일까지 유지합니다. 로컬 Edge는 실시간 시연 동안 별도로 실행해야 합니다.
- 제출 폴더는 대소문자까지 `Edge_System`, `Service_System`, `Client_System`을 유지합니다. README와 url.txt는 저장소 최상위에 둡니다. 공개 조회용 계정과 개인·관리자 계정의 자격정보를 구분합니다.
- `url.txt`의 계정은 조회할 기록을 실제로 볼 수 있어야 합니다. 현재 기록은 작성자별로 분리하므로, 빈 새 계정에는 기존 계정의 기록이 보이지 않습니다. 관리자가 만든 demo viewer 그룹은 지정한 소유자의 published camera records만 읽을 수 있고 API 및 웹 쓰기는 거부합니다. 관리자 비밀번호나 API 토큰을 공개하지 않습니다.


## 교수님용 읽기 전용 계정

배포 후 해당 cloud source/virtualenv에서 실행합니다. DB migration은 추가하지 않습니다.

```bash
python manage.py create_demo_viewer --settings=mysite.settings_cloud
```

기존 demo 사진 소유자의 username을 입력하고 새 viewer 비밀번호를 두 번 입력합니다. 기본 viewer 이름은 `prof5959`입니다. 기존 사용자 이름이 있으면 덮어쓰지 않고 중단합니다. 두 이름을 명시하려면 `create_demo_viewer OWNER VIEWER`를 사용합니다. 비밀번호를 명령줄 인자로 넘기거나 API 토큰을 공개하지 않습니다.

이 계정은 지정한 소유자의 공개 시연용 published CCTV/Phone 기록을 읽습니다. DB나 사진을 복사하지 않으며, 다른 소유자·draft·기존 일반 blog 기록은 볼 수 없습니다. 소유자의 미래 published camera 기록도 보이므로 개인 자료가 없는 demo owner만 지정합니다. 업로드, PUT/PATCH/DELETE, seen 갱신, web new/edit는 서버가 거부합니다. 비관리자이므로 admin에 접근할 수 없습니다. 그룹 배정은 Django 관리자만 변경합니다.

실제 cloud에서 login/list/detail 및 쓰기 거부를 확인한 뒤 url.txt의 조회용 계정 안내를 완성합니다. 보통 계정으로 새 기록을 만드는 Edge/Android 시연과 read-only viewer 시험을 구분합니다. 실시간 Phone Edge에 viewer 계정을 쓰지 않습니다.


## 채점 시 무엇을 직접 시험할 수 있나요?

| 시험 | 계정·실행 조건 |
|---|---|
| Cloud 웹 목록·물건/입력 필터·상세 사진 | url.txt에 안내한 `prof5959` 읽기 전용 계정으로 가능 |
| Android에서 cloud 기록 조회 | 교수님 로컬 빌드의 PHOTO_BASE_URL과 조회 계정 API token을 비공개 local.properties에 설정해야 함 |
| 새로운 Phone 카메라 검색·저장 | 쓰기 가능한 별도 계정, Android 앱, 도달 가능한 로컬 Phone Edge, 카메라 필요 |
| CCTV 새 기록 생성 | 쓰기 가능한 별도 계정, 카메라와 detect.py 실행 필요 |

**배포한 웹 주소나 기존 APK만으로 교수님 컴퓨터에서 실시간 검출이 자동으로 시작되지는 않습니다.** 현재 APK에는 빌드 당시의 계정/Edge 설정이 들어갑니다. 앱 내 회원가입·로그인 화면, 사용자별 Edge pairing, 공개 인터넷 WSS inference 서비스는 구현하지 않았습니다.

교수님이 자신의 환경에서 새 영상을 시험할 때는 다음 순서를 따릅니다.

1. 본인 Django 인스턴스를 위 로컬 실행 절차로 준비하고, 본인 쓰기 가능한 시험 계정과 API token을 생성합니다. 또는 배포 운영자에게 별도의 비공개 writer 시험 계정을 요청합니다. 공개 prof5959 계정을 writer로 바꾸지 않습니다.
2. 자신의 두 Terminal에서 PHOTO_BLOG_HOST를 그 Django 주소로 지정하고 detect.py와 phone_server.py를 실행합니다. 두 프로세스는 같은 writer 계정으로 로그인합니다.
3. Client_System/local.properties의 PHOTO_BASE_URL, PHOTO_API_TOKEN, PHONE_EDGE_URL을 그 환경에 맞게 설정하고 Android 앱을 다시 빌드합니다. 토큰 파일은 제출/Git 업로드하지 않습니다.
4. Android emulator에서 같은 컴퓨터의 Edge는 10.0.2.2로 접근합니다. 실제 Android 단말은 같은 LAN의 Edge IP와 --host 0.0.0.0 설정이 필요합니다. 공개 인터넷을 통한 접속은 별도 네트워크/WSS 구성이 필요하며 이번 제출에서 검증하지 않았습니다.
5. 서로 다른 카메라를 CCTV와 Android에 배정한 뒤 본인 물건으로 시험합니다. prof5959는 업로드 권한이 없어 Edge 로그인 계정으로 사용하지 않습니다.

현재 검증 범위는 Mac에서 CCTV/Phone Edge를 실행하고, Mac camera와 iPhone Continuity Camera를 Android emulator 입력으로 나누어 사용하는 구성입니다. 실제 IP CCTV 및 실제 Android 단말 시험과 다릅니다. Cloud 기록은 로컬 Edge가 꺼져도 조회할 수 있지만, 새로운 실시간 검출은 Edge가 실행되어 있어야 합니다.

## Android 기록 화면의 요청 시점

기록 화면을 열기만 하면 사진이나 목록을 자동 요청하지 않습니다. 물건을 선택하고 `기록 찾기`를 눌러야 해당 물건의 최근 사진을 최대 10장 내려받습니다. `전체 기록 보기`를 명시적으로 누르면 물건·입력 필터를 전체로 바꾸고 보관 중인 camera 기록을 내려받습니다. `전체 80종 보기`는 검색할 물건 이름 목록을 넓히는 기능으로 전체 사진 요청과 다릅니다. 로딩 중에는 진행 표시와 사진 건수를 보여 줍니다.

## ch08 출현 규칙 비교 측정

`tools/compare_ch08.py`는 제출용 측정 도구이며 제품 기능이 아닙니다. Baseline은 ch08 8–11쪽의 클래스 미검출(0)→검출(1) 게시 규칙을 재현합니다. 원본 강의 전체를 그대로 실행하는 것은 아니며 현재 YOLO inference·인증·REST 저장 모듈을 양쪽에서 공통으로 씁니다. 보고서에 이 차이를 명시합니다.

본인이 촬영한 30–60초 원본 video에서 bottle이 계속 보이도록 유지한 채 충분히 떨어진 세 위치로 옮기고, 각 위치에서 5초 이상 손을 치워 멈춥니다. 두 실행에 같은 파일을 사용합니다. `--classes`는 측정 도구 내부에서 bottle의 COCO index 39로 동일하게 제한합니다. 제품의 COCO 80종 지원을 바꾸지 않습니다.

**실제 cloud 게시가 발생하며 최근 10건 보관 규칙이 적용됩니다. 기존 demo 증거를 지우지 않도록 별도의 측정용 writer 계정으로 로그인합니다. prof5959는 사용할 수 없습니다.** 동시에 돌고 있는 CCTV와 Phone 서버는 측정 동안 중지해 다른 업로드가 섞이지 않게 합니다. 입력은 screen recording이 아니라 물건을 직접 촬영한 원본 video여야 합니다.

```bash
source .venv-edge/bin/activate
export PHOTO_BLOG_HOST='<측정용 Django 서비스 주소>'
python tools/compare_ch08.py --mode baseline --source '/원본영상의/전체경로/bottle_test.mp4' --view-img
python tools/compare_ch08.py --mode current --source '/원본영상의/전체경로/bottle_test.mp4' --view-img
```

`<...>` 및 video 경로를 본인 환경으로 바꿉니다. 각 run 후 `5959 MEASURED RESULT`에 실제 성공한 게시 건수가 출력됩니다. 각 run의 terminal 화면과 웹의 기록된 서로 다른 위치를 직접 캡처합니다. 게시 건수가 많다는 것만으로 개선이라고 판단하지 말고, 실제 위치 변경을 얼마나 남겼는지 비교합니다. 입력 영상 길이·위치 변경 횟수·두 run 결과·공통 inference/REST 재사용 사실을 보고서에 기록합니다. 아직 이 영상 실험의 수치는 측정하지 않았습니다.
