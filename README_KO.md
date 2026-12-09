<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="170" alt="HUI">
</p>


<p align="center">
  <a href="https://github.com/HUIJUI-NEXT/SukiSU-HUI/releases/latest"><img src="https://img.shields.io/github/v/release/HUIJUI-NEXT/SukiSU-HUI?label=release&color=6ee7ff" alt="release"></a>
  <a href="https://github.com/HUIJUI-NEXT/SukiSU-HUI/actions/workflows/build-manager.yml"><img src="https://img.shields.io/github/actions/workflow/status/HUIJUI-NEXT/SukiSU-HUI/build-manager.yml?label=build" alt="build"></a>
  <a href="https://github.com/HUIJUI-NEXT/SukiSU-HUI/releases"><img src="https://img.shields.io/github/downloads/HUIJUI-NEXT/SukiSU-HUI/total?label=downloads" alt="downloads"></a>
  <a href="https://github.com/HUIJUI-NEXT/SukiSU-HUI/stargazers"><img src="https://img.shields.io/github/stars/HUIJUI-NEXT/SukiSU-HUI?style=flat" alt="stars"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/HUIJUI-NEXT/SukiSU-HUI" alt="license"></a>
  <br>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?logo=android&logoColor=white" alt="android">
  <img src="https://img.shields.io/badge/ABI-arm64--v8a%20%7C%20x86__64-555" alt="abi">
  <img src="https://img.shields.io/badge/KMI-5.10%20~%206.18-8b5cf6" alt="kmi">
  <img src="https://img.shields.io/badge/page%20size-16%20KB-6ee7ff" alt="16kb">
</p>

<h1 align="center">HUIJUI · 한국어</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---

## 무엇인가

**HUIJUI**(패키지명 `com.sukisu.hui`)는 SukiSU 기반 Android root 매니저 프런트엔드입니다.
스스로 root를 제공하지 않고, 이미 플래시된 **SukiSU 커널**(또는 LKM 모듈)에 연결해
슈퍼유저 권한, 모듈 설치, 커널 확장을 관리합니다.

2.5.0부터는 **HCL Pro HUI 커스텀판**(Minecraft Java 에디션 런처)을 같은 APK에 통합했습니다.
두 프레임워크는 각자 다른 프로세스에서 동작하며, 한 번 누르면 매니저에서 런처로,
뒤로 가면 다시 매니저로 돌아옵니다.

> 개인 포크이며 SukiSU 공식 배포판이 아닙니다. 커널과 모듈 플래시에는 위험이 있으니 먼저 백업하세요.

## 두 프레임워크, 하나의 앱

| | 매니저(HUI) | 런처(HCL Pro HUI 커스텀판) |
|---|---|---|
| 프로세스 | `com.sukisu.hui` | `com.sukisu.hui:hcl` (게임용 `:jvm` 포함) |
| 역할 | root 부여, 모듈, 커널 확장, 테마, 어시스턴트 | Minecraft Java 인스턴스, JRE와 렌더 백엔드 |
| root 필요 | 예 (커널이 없어도 UI는 열람 가능, 기능은 사용 불가로 표시) | 아니오, root 없이도 실행 가능 |
| 기술 | Kotlin + Jetpack Compose (Miuix / Material 두 셸) | Java + 내장 JRE 17/21, LWJGL |

프로세스별로 초기화를 분리했습니다. `:hcl` 프로세스는 매니저의 WebUI 예열, 패키지 브로드캐스트,
root 탐지를 수행하지 않고, 매니저 프로세스는 런처 UI 코드를 전혀 로드하지 않습니다.

## 주요 기능

### 슈퍼유저
- UID 그룹 단위 부여 (그룹 내 앱은 한 번의 승인으로 공유)
- 만료 시간과 사용 횟수가 있는 임시 root 리스
- 앱별 umount 정책으로 탐지 앱에 마운트 흔적을 노출하지 않음

### 모듈
- 내장 저장소 또는 로컬 zip에서 설치, 크기와 SHA-256 검증
- 상용 모듈 84개의 오프라인 목록 내장, 네트워크 없이도 열람
- 핫 플래시: 설치 후 변경 종류에 따라 최소 재부팅 단계(앱 / SystemUI / Framework / 전체)를 안내

### 커널 확장
- **SuSFS**: 숨김 경로, 마운트, 로그, 버전 위장
- **KPM**: 커널 모듈 로드와 boot 이미지 패치
- 숨김 상태 페이지: 커널의 실제 반환값 5개를 0–5 진행도로 표시

### 인터페이스
- **Miuix**와 **Material** 두 셸을 언제든 전환, 각자의 상태를 기억
- 테마 스토어: 탐색·다운로드·가져오기 (외형 / 적응형 / 홈 상태 형식)
- 카드 3D 기울기, 스윕 하이라이트, 홈의 별가루 파티클 — 모두 카드 내부에만 그립니다
- 모션 3단계, 저사양 기기에서는 끌 수 있습니다

### H123 어시스턴트
- 대화형으로 기기 상태 확인, 모듈 검색, 확인된 작업 실행
- 첨부: 이미지 최대 100 MB, 파일 최대 500 MB (자체 엔드포인트 사용 시 무제한)
- 내장 중계 서버와 모델, 또는 원하는 OpenAI 호환 엔드포인트 사용 가능
- 권한은 실제 탐지 결과로 단계 구분 (채팅 전용 / Shizuku / Root)

### 환경 자가 점검
33개 항목(root 출처, SELinux, Zygisk, LSPosed, 마운트 흔적, 에뮬레이터 특징 등)을 검사해
4단계로 평가하고 대응 방안을 제시합니다. "안전해 보이는" 가짜 초록불은 표시하지 않습니다.

## 스크린샷

| 홈 | 홈(카드) | 슈퍼유저 | 모듈 |
|---|---|---|---|
| ![home](docs/screenshots/home.png) | ![cards](docs/screenshots/home-cards.png) | ![superuser](docs/screenshots/superuser.png) | ![modules](docs/screenshots/modules.png) |

| 설정 | H123 어시스턴트 | 런처 | 런처 게임 설정 |
|---|---|---|---|
| ![settings](docs/screenshots/settings.png) | ![assistant](docs/screenshots/assistant.png) | ![hcl](docs/screenshots/hcl.png) | ![hcl-game](docs/screenshots/hcl-game.png) |

## 설치

1. 커널이 SukiSU를 지원하는지 확인 (또는 LKM 모듈 준비)
2. APK 설치 (약 200 MB, 런처의 JRE와 네이티브 라이브러리 포함)
3. 앱을 열고 안내에 따라 커널 측 부여를 완료
4. 커널 모듈이 필요하면 커널 모듈 화면에서 `kernelsu.ko` 로드
5. Minecraft: 홈을 아래로 스크롤해 Minecraft 카드에서 실행 (Java 17/21 내장)

첫 실행 시 게임 에셋을 내려받아야 합니다. Java 8 런타임(구버전 MC용)은 런처의
"설정 → 실행 환경"에서 한 번 설치하세요.

## 소스에서 빌드

```bash
# 1) 런처의 네이티브 + JRE 에셋 받기 (약 204 MB, 저장소에는 포함하지 않음)
./scripts/fetch-hcl-assets.sh

# 2) .so를 16 KB 페이지 경계로 정렬 (Android 15+ 요구 사항)
./scripts/ci-align-native.sh

# 3) 빌드: -Phcl은 지원 모듈, -PhclApp은 런처를 같은 APK에 포함
cd manager
./gradlew :app:assembleDebug -Phcl=true -PhclApp=true -Phui.skipNative=true
```

런처 없이 순수 매니저만 빌드하려면 두 `-P` 인자를 빼면 됩니다.

## 커뮤니티

- 채널: https://t.me/HuiJuiSU
- 그룹: https://t.me/Huijuiforge
- 작성자: https://github.com/huijui123neo

## License

`LICENSE` 참고. 커널과 업스트림 구성 요소는 각자의 라이선스를 따릅니다.
