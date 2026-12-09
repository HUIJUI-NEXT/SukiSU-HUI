<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="170" alt="HUI">
</p>

<h1 align="center">HUIJUI · 한국어</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---


### 무엇인가

HUIJUI는 root 관리자의 프런트엔드입니다. root 자체를 제공하지 않고, 기기에 이미 설치된
SukiSU 커널(또는 로드된 LKM 모듈)과 통신하여 권한·모듈·커널 확장을 관리합니다.

해당 커널이 없어도 앱은 실행되어 화면을 둘러볼 수 있지만, 권한이나 커널과 관련된 기능은
사용할 수 없음으로 표시되며 성공한 것처럼 보이지 않습니다.

### 주요 기능

- **슈퍼유저 관리**: UID별 그룹화, 임시 root 리스, 앱별 umount 정책
- **모듈 관리**: 내장 저장소 또는 로컬 zip에서 설치(크기와 SHA-256 검증)
- **핫 설치**: 변경 종류에 따라 필요한 최소 재시작 단계를 안내
- **SuSFS**: 경로·마운트·로그·버전 은폐 설정
- **KPM**: 커널 모듈 로드와 boot 이미지 패치
- **테마 스토어**: 테마 패키지 탐색·다운로드·적용
- **H123 어시스턴트**: 선택형 대화 기능. 엔드포인트와 키는 직접 설정합니다

### 설치

1. 커널이 SukiSU를 지원하는지 확인(또는 LKM 모듈 준비)
2. APK 설치
3. 앱을 열고 커널 측 승인 완료
4. 커널 모듈이 필요하면 커널 모듈 화면에서 `kernelsu.ko`를 로드

### 빌드

```bash
cd manager
./gradlew :app:assembleDebug
```

### 개인정보

사용 데이터를 수집하지 않습니다. 어시스턴트는 엔드포인트와 키를 설정하기 전까지 통신하지 않으며,
키는 기기에만 저장됩니다.

---


---

## 截图 / Screenshots

| 首页 Home | 导航 Navigation | 助手 Assistant |
|---|---|---|
| ![home](docs/screenshots/home.png) | ![nav](docs/screenshots/nav.png) | ![ai](docs/screenshots/ai.png) |

## License

见 `LICENSE` / See `LICENSE`. 内核与上游组件遵循其各自许可。
