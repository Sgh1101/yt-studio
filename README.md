# YT Studio

유튜브 음원·영상 다운로드, 구간 자르기, 그리고 내장 영상·음원 편집 스튜디오를 한곳에 담은 **Windows 데스크톱 앱**과 **Android 앱**입니다.

토스 디자인 시스템(TDS) 스타일의 깔끔한 UI로 제작했으며, 별도의 외부 서버 없이 내 기기 안에서 `yt-dlp`와 `FFmpeg`가 직접 동작합니다.

## 다운로드 (Releases)

[최신 릴리스 페이지](https://github.com/Sgh1101/yt-studio/releases/latest)에서 설치 파일을 바로 받을 수 있습니다.

- **Windows (PC)**: `YT-Studio-Setup.exe` — Python과 FFmpeg가 모두 내장되어 있어 설치만 하면 바로 실행됩니다. (관리자 권한 불필요)
- **Android (폰)**: `YT-Studio-Mobile.apk` — 안드로이드 8.0 이상, ARM 64비트/32비트 기기 지원

## 주요 기능

### 1. 유튜브 음원 · 영상 다운로드
- **음원 추출**: `MP3`, `M4A`, `WAV`, `FLAC`, `OPUS` 포맷 및 음질(`320 / 256 / 192 / 128 kbps`) 선택
- **영상 다운로드**: `MP4`, `MKV`, `WEBM` 포맷, 지원 해상도 자동 감지(`4K / 1440p / 1080p / 720p` 등), 자막 포함(PC)
- **구간 자르기 (트림)**: 플레이어로 재생하며 원하는 시작·종료 구간만 선택해 저장, 유튜브 챕터 원클릭 선택(PC)
- **추가 옵션**: 앨범 아트(썸네일)·메타데이터 태그 자동 삽입, 페이드 인/아웃, 음량 균일화(정규화), 재생 배속(`0.5x ~ 2.0x`), 재생목록 일괄 다운로드(PC)

### 2. 폰 링크 자동 인식 (Android)
- 유튜브·유튜브 뮤직·쇼츠에서 **`공유 → YT Studio`** 선택 시 즉시 영상 분석
- 유튜브 링크 복사 후 앱을 열면 클립보드에서 자동으로 링크 감지
- 일반 문장이 섞여 있어도 유튜브 주소만 자동 추출
- 받은 파일은 `Music/YT Studio`, `Movies/YT Studio`, `Pictures/YT Studio`에 자동 등록되어 뮤직·갤러리 앱에 바로 표시

### 3. 영상 · 음원 편집 스튜디오 (PC & Android)
- 다운로드한 파일 또는 기기에 저장된 로컬 영상·음원 파일을 열어 바로 편집
- **영상 편집**: 구간 자르기, 화면 비율 크롭(`16:9`, `9:16 쇼츠`, `1:1 정사각`, `4:3`), 회전(`90° / 180° / 270°`), 좌우 반전, 음소거, 해상도 축소, **GIF 움짤 변환**, **영상 → 음원 추출**
- **음원 편집**: 구간 자르기, 배속(`0.5x ~ 2.0x`), 볼륨(`0% ~ 200%`), 페이드 인/아웃, 음량 정규화, 저음 강조(Bass Boost), 포맷 변환

## 폴더 구조

```text
├── pc/        # Windows 데스크톱 앱 (Python · FastAPI · pywebview · yt-dlp · FFmpeg)
└── android/   # Android 앱 (Kotlin · Jetpack Compose · youtubedl-android · FFmpeg)
```

## 직접 실행 (개발용)

### PC (Windows)
```bash
cd pc
python -m venv .venv
.venv\Scripts\activate
pip install fastapi uvicorn yt-dlp pywebview pillow
python app.py --desktop
```
> FFmpeg가 시스템 `PATH`에 설치되어 있어야 합니다.

### Android
`android/` 폴더를 Android Studio에서 열고 빌드하거나 아래 명령으로 APK를 생성합니다.
```bash
cd android
./gradlew assembleRelease
```

## 안내
- 본 프로그램은 개인 소장 및 합법적으로 허용된 범위 내의 콘텐츠 이용을 목적으로 제작되었습니다.
- 저작권자의 허락 없이 타인의 콘텐츠를 무단 배포하거나 상업적으로 이용하지 마세요.
