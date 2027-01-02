# compose-multiplatform-core-extended

GraalVM native-image 와 Kotlin/Native 에서 AWT 없이 동작하는 데스크톱 창을 갖춘 Compose Multiplatform 라이브러리입니다.

English: [README.md](https://github.com/thisisthepy/compose-multiplatform-core-extended/blob/extended/extended/README.md)

## 기능

상태는 2026-10-17 기준입니다. 진행 중이거나 계획인 항목은 아직 `extended` 에 없습니다.

- AWT 없는 데스크톱 애플리케이션으로 가는 두 경로: GraalVM native-image 와 Kotlin/Native. 어느 경로든 애플리케이션을 실행 파일 하나로 내보내며, 옆에 Java 런타임을 두지 않고 시작할 때 풀어내는 것도 없습니다.
- 두 경로의 AWT 없는 데스크톱 창. macOS 는 두 경로 모두 동작합니다(Kotlin/Native 창은 AppKit 과 Metal, GraalVM native-image 창). Linux(X11)도 두 경로 모두 동작합니다(GraalVM 창, 그리고 Xlib, GLX, XIM, AT-SPI 를 쓰는 Kotlin/Native 창). Windows 는 진행 중이며, 공유 Win32 창 `windows-shared` 는 아직 병합되지 않았습니다([#32](https://github.com/thisisthepy/compose-multiplatform-core-extended/pull/32)). 병합될 때까지 compose-rust 의 Kotlin/Native 렌더러가 자기 Windows 창을 유지합니다([DarkPyonix/compose-rust#26](https://github.com/DarkPyonix/compose-rust/issues/26)).
- 창 모듈: `extended/window` 아래에 있고 그룹은 `org.thisisthepy.compose.window` 입니다. 창, 포인터와 키와 IME 입력, 텍스트 메뉴와 편집 메뉴, 클립보드, 파일 드롭, 창 크롬이 어느 렌더러도 아닌 이곳에 있습니다. `common` 모듈에는 창 상태 기계, 최소 크기, 이벤트 정규화, 프레임 요청 병합, IME 조합 상태, 다크 모드와 DPI 가 있고, Kotlin 표준 라이브러리에만 의존합니다. 두 경로가 이를 함께 씁니다. 같은 검사를 양쪽에 실행하는 패리티 테스트는 계획입니다([#70](https://github.com/thisisthepy/compose-multiplatform-core-extended/issues/70)). [창 모듈](#창-모듈) 을 보십시오.
- Windows 실행 파일은 두 경로 모두 MSVC 가 링크합니다. JetBrains 가 Windows 용 Skia 를 MSVC 로 빌드하므로 최종 링크는 MSVC 의 것이고, MinGW 경로는 없습니다. 두 경로 모두 이렇게 링크합니다. GraalVM 의 native image 와, `org.thisisthepy.kotlin.native.desktop` 을 거치는 Kotlin/Native 입니다([MinGW x64 타깃](#mingw-x64-타깃) 참고).
- 디자인 시스템과 Liquid Glass: Material 3, Cupertino, Fluent, GNOME, Breeze, Deepin 테마와 Liquid Glass 소재를 `extended/design-systems` 의 독립 라이브러리로 제공합니다. 배포된 Compose 에만 의존하고 렌더러에는 절대 의존하지 않으므로, 따로 배포할 수 있습니다.
- JAWT 없는 skiko: native image 가 링크하는 정적 skiko 아카이브로, JDK 의 `libjawt` 에 의존하지 않습니다.
- AWT 없는 클립보드와 포인터 아이콘: AWT 없는 창도 복사, 붙여넣기, 커서 변경을 할 수 있습니다.
- Compose UI 모듈의 `linuxX64`, `linuxArm64`, `mingwX64` Kotlin/Native 소스 세트가 트리에 있습니다. Linux 것은 CI 에서 빌드합니다. "Extended window linux" 워크플로가 이를 먼저 배포한 다음 `native/linux` 를 빌드하고 테스트합니다. `mingwX64` 것을 빌드하는 CI 작업은 아직 없고, 이것으로 링크한 렌더러를 Windows 에서 실행하는 일은 [#3](https://github.com/thisisthepy/compose-multiplatform-core-extended/issues/3) 에서 열려 있습니다.
- 업스트림 공개 API 가드: 워크플로가 Compose 모듈의 공개 API 를 업스트림과 비교하므로 기존 Compose 코드가 계속 컴파일됩니다. 포크 자체의 API 는 `extended/` 아래 별도 모듈에 있습니다.

이를 쓰는 애플리케이션을 패키징하려면 Gradle 플러그인 포크
[compose-multiplatform-extended](https://github.com/thisisthepy/compose-multiplatform-extended/blob/extended/extended/README_ko.md)
를 보십시오.

## 이 포크에 대하여

[JetBrains/compose-multiplatform-core](https://github.com/JetBrains/compose-multiplatform-core)
를 thisisthepy 가 포크한 저장소입니다. 작업은 `extended` 브랜치에 있으며, JetBrains
의 태그 `v1.13.0`(`81dc2711`, Jetpack Compose 1.13.0 소스) 위에 쌓여 있습니다. 저장소 루트는
업스트림 그대로 두고, 업스트림의 포크 모드(`build-fork.gradle`, `settings-*-fork.gradle`, `buildSrc-fork/`)로
빌드합니다. 포크가 더한 것은 Compose 모듈 안의 플랫폼 소스 세트, 포크 모드 빌드 파일의 한 줄, 또는 `extended/`
아래의 스크립트입니다.

## 더한 것

| 항목 | 상태 | 위치 |
|---|---|---|
| Compose UI 모듈의 `linuxX64`, `linuxArm64` 타깃 | 구현 | 모듈 소스 세트 |
| Compose UI 모듈의 `mingwX64` 타깃과 그에 맞춘 skiko | 구현 | 모듈 소스 세트, [`extended/skiko`](https://github.com/thisisthepy/compose-multiplatform-core-extended/blob/extended/extended/skiko/README.md) |
| macOS 의 네이티브 텍스트 컨텍스트 메뉴 (`NSMenu`) | 구현 | `foundation` |
| GraalVM native image 용 정적 아카이브로 묶은 skiko JVM 네이티브 (macOS arm64, Linux x64, Windows x64) | 구현 | [`extended/skiko`](https://github.com/thisisthepy/compose-multiplatform-core-extended/blob/extended/extended/skiko/README.md) |
| Windows 정적 아카이브에 컴파일해 넣은 Skia 의 ICU 데이터 | 구현 | `extended/skiko/embedded_icu.cpp` |
| 툴킷 없는 native image 에 Swing 과 `UIManager` 가 남지 않도록 AWT 스위치를 단 skiko-awt | 구현 | `extended/skiko/build-skiko-awt.sh` |
| 창 모듈: 두 경로의 창, 입력, IME, 메뉴, 크롬 | macOS 와 Linux 구현, Windows 는 [#32](https://github.com/thisisthepy/compose-multiplatform-core-extended/pull/32) 에서 열려 있음 | [`extended/window`](#창-모듈) |
| Windows 용 Compose 창 프로시저 (캡션, 제목 표시줄, 아이콘) | 계획 | 브랜치 [`feature/windows-window-chrome`](https://github.com/thisisthepy/compose-multiplatform-core-extended/tree/feature/windows-window-chrome), [DarkPyonix/compose-rust#26](https://github.com/DarkPyonix/compose-rust/issues/26) |
| `org.thisisthepy.compose` 좌표, 한 버전 줄 `1.13.0-ext.<N>` | 구현됨 | [`extended/COORDINATES.md`](https://github.com/thisisthepy/compose-multiplatform-core-extended/blob/extended/extended/COORDINATES.md), [Maven 좌표](#maven-좌표) |
| compose-rust에 있던 그대로의 디자인 시스템 여섯 개와 Liquid Glass 재질 | 가져옴 | [`extended/design-systems`](https://github.com/thisisthepy/compose-multiplatform-core-extended/blob/extended/extended/design-systems/README.md) |
| `org.thisisthepy.compose.*` 라이브러리로 나오는 디자인 시스템 | 계획 | [DarkPyonix/compose-rust#39](https://github.com/DarkPyonix/compose-rust/issues/39) |

### Linux 타깃

JetBrains 는 Linux 용 Kotlin/Native 타깃을 배포하지 않습니다. 빌드할 수 없어서 빠진 것이 아니라,
다른 타깃에는 모두 있는 몇 가지 플랫폼 선언이 없을 뿐입니다. 포크가 그 선언을 채웁니다. 키 테이블,
로케일, 클립보드 (세션에 있는 `wl-copy`, `xclip`, `xsel` 중 하나), URI 핸들러 (`xdg-open`),
드래그 앤 드롭, 포커스, 포인터 아이콘, 트레이싱, 폰트 리졸버, 문자열 델리게이트입니다. 스냅샷 적용
알림을 보낼 디스패처도 따로 둡니다. Linux 에는 그 알림을 보낼 메인 런 루프가 없기 때문입니다.

### MinGW x64 타깃

Kotlin/Native 가 Windows 에서 지원하는 타깃은 MinGW 하나뿐인데, Compose 도 skiko 도 이 타깃을
배포하지 않습니다. 플랫폼 선언 대부분은 Linux 것을 그대로 씁니다. Windows 고유의 것은 여섯 가지로,
스레드 식별, 휠 이동량, 포인터 아이콘, URI 핸들러, 로케일, Win32 클립보드입니다.

skiko 는 ABI 가 다른 두 부분으로 나뉩니다. Kotlin 쪽은 고정한 skiko (v0.156.1) 에 패치를 적용해
`mingwX64` 로 빌드합니다. C++ 쪽은 MSVC 모드로 컴파일해 정적 라이브러리 `skiko-bridges.lib` 로
만듭니다. JetBrains 가 Windows 용 Skia 를 MSVC 로 빌드하기 때문입니다. skiko 를 포크하지 않은
이유와 두 부분이 만나는 방식은
[extended/skiko/README.md](https://github.com/thisisthepy/compose-multiplatform-core-extended/blob/extended/extended/skiko/README.md)
에 있습니다.

Windows 실행 파일의 최종 링크는 어느 경로로 빌드했든 MSVC 의 것입니다. Windows 의 GraalVM native
image 는 지금 MSVC 가 링크합니다. Kotlin/Native `mingwX64` 실행 파일도 같은 방식으로 링크합니다.
Kotlin/Native 의 MinGW 오브젝트를 MSVC 링커가 받아들이도록 고쳐 쓰고, MSVC 링커가 이를 Skia 와
skiko 의 MSVC 쪽과 함께 링크합니다. MinGW 경로는 없습니다. MinGW 만으로 링크하려면 MinGW 용으로
빌드한 Skia 가 있어야 하는데, JetBrains 는 이를 만들지 않기 때문입니다. **상태: 완료.** Gradle 플러그인
`org.thisisthepy.kotlin.native.desktop`
([compose-multiplatform-extended#31](https://github.com/thisisthepy/compose-multiplatform-extended/pull/31))
이 이 링크를 하며, skiko-mingwx64 의 `msvc` zip 에서 skiko 의 MSVC 쪽, Skia, ICU 데이터를 더하므로 프로그램은
파일 하나입니다. `extended-publish-local.yml` 이 게시된 저장소만으로 Compose 프로그램을 이렇게 링크해 Windows 에서
실행합니다.

이것으로 링크한 렌더러를 Windows 에서 직접 실행하는 확인은
[#3](https://github.com/thisisthepy/compose-multiplatform-core-extended/issues/3) 에 남아 있습니다.
지금까지는 Wine 에서만 실행했습니다.

### native image 용 정적 skiko

skiko 는 JVM 네이티브를 jar 안의 공유 라이브러리로 배포하고, 데스크톱 로더가 이를 풀어서 경로로
엽니다. 단일 실행 파일은 두 번째 파일을 가질 수 없습니다. 그래서 `build-skiko-static-jvm.sh` 가
그 라이브러리를 링크하는 오브젝트와 미리 빌드된 Skia 를 아카이브로 묶고, native image 가 이를 링크해
넣습니다. 오브젝트 하나만 바꿉니다. skiko 의 `jawt.o` 는 `<java.home>/lib/libjawt` 를 경로로 여는데,
native image 에는 `java.home` 이 없습니다. 그래서 `static_jawt.c` 가 링크된 `JAWT_GetAWT` 를 직접
부릅니다.

Windows 에서 Skia 는 실행 파일 옆의 `icudtl.dat` 를 찾고, 없으면 멈춥니다. `embedded_icu.cpp` 가 이
데이터를 `#embed` 로 아카이브에 컴파일해 넣고 메모리에서 ICU 에 넘깁니다. 그래서 실행 파일은 데이터
파일이 필요 없습니다.

이 아카이브를 쓰는 Gradle 플러그인 태스크는
[thisisthepy/compose-multiplatform-extended](https://github.com/thisisthepy/compose-multiplatform-extended/blob/extended/extended/README_ko.md)
의 `packageNativeImage` 입니다.

### 창 모듈

데스크톱 창 코드는 `extended/design-systems` 처럼 독립 Amper 프로젝트인 `extended/window` 에
있습니다. 창, 포인터와 키 입력, IME, 텍스트 컨텍스트 메뉴와 편집 메뉴, 클립보드, 파일 드롭, 창 크롬,
접근성이 모두 여기에 있습니다. 여기 있는 어떤 것도 렌더러나 그 와이어 프로토콜, 노드 테이블에 의존할
수 없습니다(`extended/window/project.yaml` 에 그렇게 적혀 있습니다). 그래서 어떤 Compose
애플리케이션이든 이것으로 창을 열 수 있습니다.

| 모듈 | 아티팩트 | 플랫폼 | 내용 |
|---|---|---|---|
| `common` | `org.thisisthepy.compose.window:common` | JVM, Android, `macosArm64`, `iosArm64`, `iosSimulatorArm64`, `linuxX64`, `linuxArm64`, `mingwX64` | `WindowPlatform`, 이벤트와 상태와 정책 타입, 모든 플랫폼 계층이 함께 쓰는 규칙. 툴킷도 Compose 도 없습니다 |
| `scene` | `org.thisisthepy.compose.window:scene` | JVM, `macosArm64`, `linuxX64`, `linuxArm64`, `mingwX64` | `WindowPlatform` 으로 연 창에 Compose 장면을 올립니다. 프레임 루프, Compose 의 플랫폼 텍스트 입력을 거치는 포인터, 키, IME 텍스트, 캡션(`LocalWindowCaption`, 플랫폼이 창 버튼을 그리지 않을 때 그리는 버튼, 그 버튼과 가장자리로 하는 이동과 크기 조절), 그리고 읽는 프로그램이 들을 때 플랫폼의 접근성 다리로 넘기는 semantics 와 그 프로그램이 요청한 동작의 실행 |
| `native/macos` | `org.thisisthepy.compose.window:native-macos` | `macosArm64` | Kotlin/Native 창: AppKit, Metal, 네이티브 텍스트 메뉴와 편집 메뉴, 창 크롬 |
| `apple-webview` | `org.thisisthepy.compose.window:apple-webview` | `macosArm64`, `iosArm64`, `iosSimulatorArm64` | `AppleWebViewHost` (macOS 와 iOS 가 같은 Kotlin): `common` 의 `WebViewHost` 뒤의 시스템 WKWebView. 네이티브 뷰 슬롯에 놓입니다(docs/webview-host.md). `native/macos` 와 따로 둡니다. WebKit 은 링크하지 않고 첫 웹뷰가 불러오므로, 웹 콘텐츠를 보이지 않는 애플리케이션은 WebKit 을 불러오지 않습니다(#384) |
| `native/linux` | `org.thisisthepy.compose.window:native-linux` | `linuxX64`, `linuxArm64` | Kotlin/Native 창: Xlib, GLX, XIM, D-Bus 위의 AT-SPI |
| `native/linux-scene` | `org.thisisthepy.compose.window:native-linux-scene` | `linuxX64`, `linuxArm64` | Kotlin/Native X11 창에서 `scene`이 그리는 GL 표면 `x11WindowSurface`. 창이 장면을 링크하지 않도록 `native/linux` 와 따로 둡니다 |
| `native/windows` | `org.thisisthepy.compose.window:native-windows` | `mingwX64` | `windows-shared` 의 Kotlin/Native Win32 창 위의 Compose 장면: `windowsWindowSurface`(Direct3D 12 위의 Skia, 창 크기를 끄는 동안은 CPU 프레임)와 `runWindowsWindow`. "Extended publish" 의 `windows` 잡이 배포합니다(docs/native-windows.md) |
| `graalvm/graalvm-macos` | `org.thisisthepy.compose.window:graalvm-macos` | JVM (native image) | native image 용 AppKit 창: `appkit_window.m` 과 그 Kotlin 쪽, 그리고 `scene`이 그리는 Metal 표면 `appKitWindowSurface` |
| `graalvm/graalvm-linux` | `org.thisisthepy.compose.window:graalvm-linux` | JVM (native image) | native image 용 X11 창: `x11_window.c` 와 그 Kotlin 쪽, 그리고 `scene`이 그리는 GL 표면 `x11WindowSurface` |
| `windows-webview` | `org.thisisthepy.compose.window:windows-webview` | `mingwX64` | `WindowsWebViewHost`: `common` 의 `WebViewHost` 뒤의 WebView2. 네이티브 뷰 슬롯에 놓이는 자식 창 안에 있습니다(docs/webview-host.md). C++ (`c/win32_webview.cpp`) 는 애플리케이션의 MSVC 링크가 `WebView2LoaderStatic.lib` 와 함께 링크하며, 그 라이브러리는 `fetch-webview2-sdk.sh` 가 받아 옵니다 |
| `linux-webview` | `org.thisisthepy.compose.window:linux-webview` | `linuxX64`, `linuxArm64` | `LinuxWebViewHost`: `common` 의 `WebViewHost` 뒤의, GtkPlug 안의 WebKitGTK 4.1. 네이티브 뷰 슬롯에 놓입니다(docs/webview-host.md). GTK, WebKitGTK, libsoup 은 `dlopen` 으로 열어 웹뷰를 만들기 전에는 아무것도 필요 없고, 웹뷰가 있는 동안 창 루프가 GTK 를 돌립니다 |
| `android-webview` | `org.thisisthepy.compose.window:android-webview` | Android | `AndroidWebViewHost`: `common` 의 `WebViewHost` 뒤의 android.webkit.WebView. 다른 시스템과 같은 `NativeWebViewHost` 아래에 있고, 문서 시작 스크립트, 출처를 아는 메시지, 이름 붙은 프로필에 androidx.webkit 을 씁니다. `viewOf(handle)` 가 놓을 `WebView` 를 줍니다 |
| `graalvm/graalvm-webview` | `org.thisisthepy.compose.window:graalvm-webview` | JVM (native image) | `GraalWebViewHost`: native image 의 웹뷰 호스트. 각 시스템의 웹뷰 C (`dxc_webview.h`) 를 이름으로 부릅니다. 시스템마다 이미지가 링크하는 것은 모듈의 README 에 있습니다 |

버전은 모두 포크의 한 버전 `1.13.0-ext.1` 이고 Maven Central 에 있습니다. 아직 나오지 않은 빌드를 쓰는 쪽을 위해
"Extended window publish" 워크플로가 이를 로컬 Maven 저장소에 배포합니다. 이 버전부터 Kotlin/Native Windows 창
(`windows-shared`, `native-windows`, `mingwX64` 의 `scene`)도 올라갑니다. `windows-webview` 는 아직 없습니다.

### Gradle 에서 쓰는 macOS Kotlin/Native 창

창 모듈은 Amper 로 빌드하고, Gradle 빌드는 Maven 좌표로 씁니다.
[`extended/window/samples/gradle-macos`](window/samples/gradle-macos) 는 Material 3 화면을 포크의 AppKit, Metal 창에
띄우는 `macosArm64` 실행 파일을 만드는 Kotlin Multiplatform 프로젝트입니다. 필요한 것은 모두 Maven Central 에 있습니다.

```sh
cd extended/window/samples/gradle-macos
./gradlew runDebugExecutableMacosArm64
```

- **창에 띄우기.** `native-macos` 에 의존합니다. `MacosWindow(...).setContent { }` 가 Compose 씬을 띄우고, `scene` 은
  함께 따라옵니다.
- **Material 3.** 이 포크의 `org.thisisthepy.compose.material3:material3` 를 나머지와 같은 버전으로 씁니다. JetBrains 의
  `org.jetbrains.compose.material3` 는 함께 쓰지 않습니다. JetBrains 의 Compose 를 하나 더 끌고 오기 때문입니다.
- **Kotlin.** 빌드의 Kotlin 은 klib 을 컴파일한 버전(`.module` 파일의 `kotlin-stdlib`) 이상이어야 합니다. 더 새 컴파일러가
  만든 klib 은 링크되지 않습니다.

### macOS 제목 표시줄과 접근성

두 macOS 창, `native/macos` 와 `graalvm/graalvm-macos` 는 같은 두 `WindowConfig` 옵션으로
`common` 의 한 규칙(`MacosTitleBar.of`)에 따라 제목 표시줄을 만듭니다. 그래서 같은 설정이면 어느
경로에서든 모서리, 버튼, 콘텐츠 시작 높이가 같습니다.

| `chrome` | `titleBar` | 창의 모양 |
|---|---|---|
| `WindowChrome.Modern` (기본값) | `TitleBarStyle.Normal` (기본값) | 콘텐츠가 투명한 제목 표시줄 아래까지 이어집니다. 제목은 앱 전환기를 위해 가지고 있지만 그리지 않습니다. 시스템의 닫기, 최소화, 확대 버튼은 그대로 있고, 통합 툴바가 두는 자리만큼 안쪽에 놓입니다. |
| `WindowChrome.Modern` | `TitleBarStyle.Simple` | 같은 모양에, 기본 제목 표시줄의 높이, 버튼 자리, 모서리 반지름을 씁니다. |
| `WindowChrome.System` | 무관 | 시스템의 제목 표시줄을 쓰고, 제목을 그리며, 콘텐츠는 그 아래에서 시작합니다. |

`WindowPlatform.caption()` 은 피해야 할 띠를 포인트 단위로 알려 줍니다. 표시줄 높이, 앞쪽 끝에서
버튼이 차지하는 폭, 창 모서리 반지름입니다. 버튼은 시스템의 것이므로 `buttonsDrawnByScene` 은
false 입니다. AppKit 에는 창 모서리 반지름을 알려 주는 공개 API 가 없으므로, 반지름은 러너가 있는
릴리스마다 CI 에서 잰 표에서 가져옵니다. macOS 14 와 15 는 두 스타일 모두 10.25 pt, macOS 26 은
`Normal` 이 26.75 pt, `Simple` 이 16.75 pt 입니다. 비공개 API 는 쓰지 않습니다.

`WindowPlatform.setAccessibility(elements)` 는 `AccessibleElement` 하나마다 AppKit 접근성 요소
하나를 VoiceOver 에 줍니다. 요소는 `parentId` 로 중첩되고, 역할과 하위 역할, 레이블, 값, 범위, 힌트,
사용 가능, 포커스, 선택 상태를 가집니다. 요소 객체는 `id` 가 같은 동안 유지됩니다. 읽기 프로그램의
누르기, 증가, 감소, 메뉴, 값 바꾸기(필드의 텍스트나 슬라이더의 값), 포커스 요청, 스크롤은
펌프하는 스레드에서 `WindowListener.onAccessibilityAction(id, action, argument)` 으로 옵니다.
`accessibilityActive` 는 읽기 프로그램이 창에 무엇이든 물었거나 VoiceOver 가 켜져 있으면 true 가
되므로, 듣는 이가 없는 동안 장면은 자신을 설명하는 일을 건너뛸 수 있습니다.

### macOS 네이티브 뷰

네이티브 뷰 슬롯이 하나라도 보이는 동안 `native/macos` 는 창의 배경 재질을 키 창이 아닌 창처럼
그립니다. 재질은 그대로지만 창 뒤의 내용을 실시간으로 흐리게 하지 않습니다. 이유는 합성입니다.
실시간 흐림이 켜져 있으면 창 서버가 네이티브 뷰의 새 자리와 같은 커밋의 장면 프레임을 언제나 함께
보여 주지는 않습니다. 키 창에서 둘은 합성된 그림 약 90장 가운데 2장에서 14장까지 어긋났고, 흐림을
멈추면 0장이었습니다. 이 차이는 장면이 반투명해서 재질이 비쳐 보이는 곳에서만 보입니다. 이 방식은
잠정적입니다([#233](https://github.com/thisisthepy/compose-multiplatform-core-extended/issues/233)).
택하지 않은 대안은 메인 창 뒤에 흐림 전용 창을 따로 두는 것입니다. 실시간 흐림은 남지만, 첫 창과
함께 순서를 맞추고 옮기고 크기를 바꿀 창이 하나 더 생깁니다.

### Linux 창 크롬과 접근성

두 Linux 창, `native/linux` 와 `graalvm/graalvm-linux` 는 `common` 의 `WindowConfig` 에서 크롬
옵션을 받고, `WindowPlatform` 의 크롬과 접근성 부분에 같은 방식으로 답합니다. 둘이 따르는 규칙은
`common` 에 있으므로(`X11Chrome`, `CaptionGesture`) 두 창은 똑같이 뜹니다.

| `WindowConfig` | Linux 에서 창이 하는 일 |
|---|---|
| `chrome = WindowChrome.Modern` (기본값) | 창 관리자의 프레임이 없습니다. 창은 `_MOTIF_WM_HINTS` 로 장식을 두지 말라고 요청합니다. `caption()` 은 장면이 캡션과 버튼을 그리는 띠를 알려 주며, `buttonsDrawnByScene = true` 이고 버튼은 끝쪽에 있습니다. |
| `chrome = WindowChrome.System` | 창 관리자 자신의 프레임과 제목 표시줄이 있고, 내용은 그 아래에 놓입니다. `caption()` 은 `WindowCaption.None` 입니다. |
| `titleBar = TitleBarStyle.Normal` (기본값) | 46 포인트 캡션입니다. GNOME 헤더 바의 높이입니다. |
| `titleBar = TitleBarStyle.Simple` | 32 포인트 캡션입니다. Linux 에서 두 스타일은 높이만 다릅니다. |
| `decorated = false` | 어느 크롬에서도 창 관리자의 프레임이 없습니다. |

이전과 달라진 점입니다. Linux 창은 장식을 두지 말라고 하지 않는 한 창 관리자의 프레임을 가졌습니다.
이제는 `decorated = true` 여도 기본으로 장식이 없고, 캡션은 장면이 그립니다. 창 관리자의 프레임을
쓰려면 `chrome = WindowChrome.System` 을 넘깁니다. [CHANGELOG_ko.md](CHANGELOG_ko.md) 를 보십시오.

창을 옮기고 크기를 바꾸는 일은 계속 창 관리자가 맡으므로, 관리자의 스냅과 키보드 이동도 그대로
적용됩니다. 장면은 캡션의 빈 곳을 누르면 `startMove()` 를, 가장자리를 누르면 `startResize(edge)`
를 부릅니다. 창은 버튼을 누른 채 포인터가 4 픽셀 움직이면 `_NET_WM_MOVERESIZE` 로 끌기를 관리자에게
넘깁니다. 누르는 순간에 넘기면, 빠른 클릭에서 관리자가 이미 지나간 놓기를 기다리게 됩니다. 캡션을
처음 누른 뒤 400 ms 와 5 픽셀 안에 다시 누르면 최대화하거나 되돌립니다. GTK 의 기본값과 같습니다.
`performCaptionAction` 은 최소화하거나, `_NET_WM_STATE_MAXIMIZED_*` 를 바꾸거나, 관리자의 닫기
버튼처럼 닫아도 되는지 리스너에게 묻습니다. 전체 화면 창에는 캡션이 없습니다.

`setAccessibility(elements)` 는 장면의 `AccessibleElement` 레코드를 AT-SPI 버스에 올립니다. 그래서
Orca 와 다른 모든 libatspi 클라이언트가 창을 읽습니다. 역할, 이름, 설명으로 쓰이는 힌트, 상태, 동작,
입력란의 텍스트(Text, EditableText), 범위의 숫자(Value) 를 알려 줍니다. 읽기 도구가 요청한 동작은
창의 스레드에서 `pump` 안에 `WindowListener.onAccessibilityAction` 으로 돌아옵니다. 창은 첫 프레임
뒤에 버스에 들어가므로, 접근성 버스가 느린 데스크톱에서도 창이 늦게 뜨지 않습니다.
`accessibilityActive` 는 데스크톱이 보조 기술이 켜졌다고 알리거나(`org.a11y.Status`) 읽기 도구가
무언가를 물으면 참이 됩니다. `NO_AT_BRIDGE=1` 은 다른 모든 툴킷의 브리지처럼 창을 버스에 넣지
않습니다.

CI 는 두 창을 Xvfb 와 openbox 에서 확인합니다. 프레임, 캡션 끌기, 각 가장자리와 모서리 끌기(낡거나
늘어난 프레임 없이), 더블 클릭입니다(`scripts/wm-chrome.sh`). 트리는 실제 at-spi2 레지스트리에서
libatspi 로 다시 읽습니다(`scripts/atspi-readback.c`). Orca 가 이를 잘 읽어 주는지는 데스크톱에서
사람이 확인합니다.

**바뀐 기본값.** `WindowConfig` 는 아무것도 말하지 않으면 `chrome = WindowChrome.Modern`,
`titleBar = TitleBarStyle.Normal` 을 씁니다. 콘텐츠가 창 맨 위까지 올라갑니다. macOS 에서는 시스템의
창 버튼이 투명한 타이틀바 위에 그대로 남습니다. Linux 에서는 시스템 타이틀바가 없고, 장면이 캡션과 그
버튼을 그리며 그것으로 창을 옮기고 크기를 바꿉니다. 플랫폼의 타이틀바를 그대로 두려면
`chrome = WindowChrome.System` 을 넘깁니다. 캡션에 맞춰 스스로 자리를 잡는 콘텐츠는 `LocalWindowCaption` 을
읽고 `padContentForCaption = false` 로 올리며, 그 밖의 콘텐츠는 호스트가 캡션 아래로 내려 줍니다.

### Windows 창 크롬 (계획)

`feature/windows-window-chrome` 브랜치는 Windows 용 Compose 창 프로시저를 정적 skiko 아카이브에
더합니다. 이것이 있으면 콘텐츠가 캡션 아래까지 들어가 제목 표시줄을 직접 그리고, 테두리 없는 창이 어느
가장자리에서든 최소 크기를 지키며, 소유자 없는 창에 애플리케이션 아이콘이 붙습니다. 아직 `extended` 에
병합되지 않았습니다.

### 디자인 시스템

compose-rust가 `design-systems/` 디렉터리에 두던 디자인 시스템은 바뀐 것 없이
[`extended/design-systems`](https://github.com/thisisthepy/compose-multiplatform-core-extended/blob/extended/extended/design-systems/README.md) 에 있습니다. 자기 래퍼와 자기 워크플로를 가진 독립 Amper 프로젝트이고,
이 저장소의 모듈이 아니라 배포된 Compose를 대상으로 빌드합니다. Liquid Glass 재질도 `liquid-glass`
모듈로 여기에 있습니다. 어느 것도 렌더러에 의존하지 않고, 그렇게 만들 것을 더해서도 안 됩니다. 그래야
디자인 시스템을 따로 배포할 수 있기 때문입니다. 여기서부터 라이브러리가 되며,
[DarkPyonix/compose-rust#39](https://github.com/DarkPyonix/compose-rust/issues/39) 에서 추적합니다.

- `org.thisisthepy.compose.designsystem`: 공통 계약 (`DesignSystem` 인터페이스, 역할 enum, 토큰).
- 1층, 시스템마다 하나씩: `org.thisisthepy.compose.material3` (`androidx.compose.material3` 위의
  어댑터), `.cupertino`, `.fluent`, `.gnome`, `.breeze`, `.deepin`, `.liquidglass`. 각각 자기
  `XxxTheme`, 색 구성표, 타이포그래피, 도형, 컴포넌트를 가집니다.
- 2층, `org.thisisthepy.compose.adaptive`: `AdaptiveTheme` 이 플랫폼의 시스템을 고르고, 중립
  컴포넌트가 1층에 위임합니다.

1층은 `adaptive` 에 의존하지 않습니다. `adaptive` 가 1층 전체에 의존하기 때문입니다. 창 크기 클래스를
다루는 JetBrains 의 `androidx.compose.material3.adaptive` 와는 다른 것입니다.

## 빌드

아래 명령은 `extended` 체크아웃의 저장소 루트에서 실행합니다. 따로 적지 않으면 `JAVA_HOME` 에 JDK 17
이 있어야 합니다. 모든 빌드는 로컬 Maven 저장소 (`~/.m2/repository`) 에 배포합니다.

### Linux, macOS 또는 데스크톱 JVM 용 Compose 모듈

```sh
extended/compose/publish-local.sh linuxX64          # 또는 macosArm64, linuxArm64, mingwX64, desktop
python3 extended/compose/check-local.py             # ~/.m2 에 남은 것이 빠짐없는지
```

애플리케이션이 그리는 데 쓰는 모듈 전부(foundation, Material 3, 그리고 그 둘이 닿는 것)를 지정한
타깃으로, `gradle.properties` 의 버전으로 배포합니다. `--list` 는 실행하지 않고 Gradle 태스크만
출력합니다. 모듈마다 배포가 두 개입니다. 하나는 klib 이나 jar 를 담은 타깃 자체의 배포이고, 하나는
어떤 타깃이 있는지 알려 주는 루트 배포입니다. 루트가 없으면 사용하는 쪽은 모듈이 그 플랫폼을 지원하지
않는다는 답을 받습니다. Material 2 의 navigation, adaptive 계열, navigation suite 는 목록에 없습니다.
각각 Linux 변형이 없는 배포 아티팩트에 의존하기 때문입니다.

`--ui-test` 를 주면 `ui-test` 도 배포합니다. Compose UI 시험(`runComposeUiTest`)을 Kotlin/Native 에서
돌리는 애플리케이션을 위한 것입니다. 데스크톱 JVM 에는 이 옵션이 없어도 들어 있습니다.

runtime 과 `runtime-saveable` 도 목록에 있습니다. 클래스는
없습니다. JetBrains 의 것과 같이 androidx 아티팩트를 가리키는 호환 스텁이고, 위 모듈들이 이 포크의
버전으로 그것들을 찾기 때문입니다.

창 모듈을 빌드하는 CI 작업은 `.github/actions/fork-compose` 로 이것을 실행하고, Compose 소스가 바뀔
때까지 결과를 캐시합니다.
[compose-rust 의 `build-compose.sh`](https://github.com/DarkPyonix/compose-rust/blob/develop/renderer/scripts/build-compose.sh)
가 포크의 고정 커밋에 대해 이것을 실행합니다.

### mingwX64

skiko 를 먼저, 그다음 Compose 모듈을 빌드합니다. Compose 빌드는 `org.jetbrains.skiko` 를 Maven Central
보다 로컬 Maven 저장소에서 먼저 읽습니다 (`buildSrc/repos.gradle`). 먼저 찾은 루트 메타데이터가 이기고,
`mingw_x64` 를 담은 것은 로컬 쪽뿐이기 때문입니다.

```sh
extended/skiko/build-skiko-mingw.sh <work-dir>          # 처음부터 다시 하려면 --clean
```

이 스크립트는 `org.jetbrains.skiko:skiko-mingwx64:0.156.1` 을 배포하고, C++ 쪽을
`<work-dir>/out/windows-x64/` (`skiko-bridges.lib`, `skia/`, `skia-include/`) 에 씁니다. git, curl,
unzip, python3, JDK 17 또는 21, `~/.konan` 의 Kotlin/Native LLVM, 그리고 cargo-xwin 이 배치한 MSVC
런타임과 Windows SDK 가 필요합니다 (`cargo xwin build --target x86_64-pc-windows-msvc` 를 한 번
실행하거나 `XWIN_DIR` 을 지정합니다).

그다음 위와 같이 모듈마다 배포하되, Linux 태스크 대신 `publishMingwX64PublicationToMavenLocal` 을 쓰고,
`extended/skiko/republish-skiko-mingw.py` 를 실행합니다. 이 스크립트는 skiko 를 이 fork 의 그룹
`org.thisisthepy.compose.skiko:skiko-mingwx64` 로 쓰고, C++ 쪽과 Skia 를 그 `msvc` zip 으로 붙이며,
Compose 의 mingwX64 모듈이 이것을 가리키게 합니다. Maven Central 에 있는 JetBrains 의 skiko 루트에는
`mingw_x64` 가 없기 때문입니다. `extended/publish-local-all.sh` 가 이 전부를 합니다. 프로그램은
`org.thisisthepy.kotlin.native.desktop` 으로 링크하며, 이 플러그인이 `msvc` zip 을 MSVC 링크에 더합니다.

### native image 용 정적 skiko

```sh
extended/skiko/build-skiko-static-jvm.sh <work-dir>
```

실행하는 호스트용으로 빌드합니다. macOS arm64, Linux x64, Windows x64 중 하나입니다. 결과는
`<work-dir>/out/<os>-<arch>/` 에 있는 `libskiko-static.a` (Windows 에서는 `skiko-static.lib`) 와
`skia/` 입니다. 각각을 어떻게 링크해야 하는지는 skiko README 에 있습니다.

- 모든 호스트: git, 그리고 `JAVA_HOME` 의 JDK 17 또는 21.
- Linux x64: g++, ar, 그리고 X11, GL, fontconfig, dbus 개발 헤더.
- Windows x64: MSVC 도구가 PATH 에 있는 Git Bash (Developer 프롬프트), 그리고 PATH 의 `clang-cl`.
  skiko 가 Windows 바인딩을 `clang-cl` 로 컴파일하기 때문입니다 (`winget install LLVM.LLVM`).
  `clang-cl` 이 없으면 스크립트가 처음에 멈춥니다.

## Maven 좌표

이 포크가 빌드하는 것은 모두 `org.thisisthepy.compose` 아래로 배포하고, JetBrains 그룹으로는 내지
않습니다. JetBrains 가 빌드하지 않은 `org.jetbrains.compose` 아티팩트는 진짜와 구별할 수 없고, 둘 중
버전이 높은 쪽이 말없이 다른 쪽을 대신하기 때문입니다. 아티팩트 이름, 패키지, 클래스, 시그니처는
JetBrains 의 것 그대로이고 그룹과 버전만 다릅니다. 모든 좌표는 [`COORDINATES.md`](COORDINATES.md)
에 있습니다.

| 대상 | 좌표 |
|---|---|
| Compose 모듈 | `org.thisisthepy.compose.<group>:<artifact>:1.13.0-ext.1`. 예: `org.thisisthepy.compose.ui:ui:1.13.0-ext.1` 과 그 타깃 `ui-desktop`, `ui-linuxx64`, `ui-mingwx64`, `ui-macosarm64` |
| Material 3 | `org.thisisthepy.compose.material3:material3:1.13.0-ext.1` |
| JetBrains 가 `org.jetbrains.androidx.*` 로 내는 라이브러리 | `org.thisisthepy.compose.androidx.<library>`. 예: `org.thisisthepy.compose.androidx.navigation:navigation-compose:1.13.0-ext.1` |
| runtime, `runtime-saveable` | `org.thisisthepy.compose.runtime:runtime:1.13.0-ext.1` 등. JetBrains 의 것과 같이 클래스 없이 `androidx.compose.runtime` 을 가리키는 스텁입니다 |
| 창 모듈 | `org.thisisthepy.compose.window:<module>:1.13.0-ext.1` |
| `mingwX64` 용 skiko | `org.thisisthepy.compose.skiko:skiko-mingwx64:1.13.0-ext.1`. C++ 쪽, Skia, ICU 데이터는 그 `msvc` zip 에 있고, Compose 의 mingwX64 모듈이 이것에 의존합니다 |
| 실제로 도는 Compose runtime | `androidx.compose.runtime:runtime` `1.13.0`(Google 의 것). JetBrains 의 Compose 1.13.0 과 같습니다 |
| AWT 스위치를 단 skiko-awt | `org.thisisthepy.compose.skiko:skiko-awt:1.13.0-ext.1`. `extended/skiko/build-skiko-awt.sh` 가 만들고, `org.jetbrains.skiko:skiko-awt` 를 대신합니다 |

runtime 의 클래스는 Google 의 것입니다. 이 포크는 시작한 JetBrains 릴리스에 비해 `compose/runtime` 아래를
바꾸지 않았고, JetBrains 자신의 `org.jetbrains.compose.runtime:runtime:1.13.0` 도
`androidx.compose.runtime:runtime:1.13.0` 에 의존하는 스텁입니다. 포크의 스텁도 같은 아티팩트를 가리킵니다
(`artifactRedirection.version.androidx.compose`). 그 옆에 runtime 이 하나 더 있으면 같은 클래스가 두 번
들어가므로, `extended/compose/consumer-check` 가 그 좌표를 고정합니다. JVM 과 모든 Kotlin/Native 타깃에서
runtime 은 그 버전의 `androidx.compose.runtime` 에서만 와야 하고, 포크나 JetBrains 그룹의 어떤 것에서도
와서는 안 됩니다.

모든 것이 한 버전 줄 `<Compose Multiplatform version>-ext.<N>`(`1.13.0-ext.1`)에 있습니다. Compose
라이브러리와 다른 라이브러리 줄, 창 모듈, skiko-awt, Gradle 플러그인이 모두 그렇습니다. 그래서 사용하는
쪽은 한 벌만 고정합니다. `N` 은 그 Compose 에 대한 이 포크의 릴리스 횟수입니다. 각 아티팩트의 소스가
어느 업스트림 버전인지는 POM 의 description 에 있습니다. 릴리스가 아닌 로컬 빌드는
`-Pextended.publication.dev=true` 를 주고 `-ext.<N>-dev` 로 배포합니다. 접미사가 없는 버전은
거부합니다. `extended/publish-local-all.sh` 가 이 모두를 로컬에 배포합니다. 그 번호로는 태그
`v<version>` 이 붙은 커밋만 배포하고, 다른 커밋은 `--dev` 를 주어야 합니다.

skiko 는 JetBrains 그룹을 유지합니다. 모든 Compose 모듈이 skiko 를 그 그룹으로 찾기 때문입니다. 다만
패치한 skiko-awt 는 이 포크의 `org.thisisthepy.compose.skiko:skiko-awt` 입니다. 그 메타데이터의 각 variant 는
자기 좌표만 capability 로 선언합니다(Amper 는 그 외를 받지 않습니다). 포크의 모듈은 모두
`org.thisisthepy.compose.skiko:skiko` 에 의존하고, 이 루트가 데스크톱은 이 jar 로, 다른 타깃은 JetBrains 의
klib 으로 보냅니다. 그래서 클래스패스에는 skiko-awt 가 하나만 올라오고, 공유 코드에서 `org.jetbrains.skia` 가 보입니다. 네이티브는 JetBrains 의 `0.156.1` 런타임 jar 입니다.

라이브러리는 Maven Central 에 있습니다.

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}
```

```kotlin
// build.gradle.kts, Kotlin Multiplatform 프로젝트
kotlin {
    linuxX64()
    sourceSets.commonMain.dependencies {
        implementation("org.thisisthepy.compose.foundation:foundation:1.13.0-ext.1")
        implementation("org.thisisthepy.compose.material3:material3:1.13.0-ext.1")
    }
}
```

[compose-multiplatform-extended](https://github.com/thisisthepy/compose-multiplatform-extended/blob/extended/extended/README_ko.md)
의 Gradle 플러그인은 별칭(`compose.foundation`, `compose.desktop.currentOs` 등)을 이 좌표로 풉니다.

치르는 값: 서드파티 Compose 라이브러리는 `org.jetbrains.compose` 에 맞춰 빌드되어 있습니다. 이 포크와
함께 쓰면 JetBrains 의 Compose UI 가 한 벌 더 들어오고, 그룹이 달라 어떤 리졸버도 둘을 합치지
못합니다. 이 포크와 함께 쓰는 것은 이 포크에 맞춰 빌드해야 합니다.

## GitHub Packages 의 개발 빌드

2026-11-14 부터 `extended` 에 병합해도 아무것도 배포하지 않고, 태그를 올려도 마찬가지입니다.
`extended-publish.yml` 은 수동 실행(dispatch)으로만 시작하고, 업로드하는 워크플로가 푸시, 풀 리퀘스트,
일정으로 시작될 수 있으면 `extended/publish/check_publish_triggers.py` 가 실행을 실패시킵니다. 그 전에 배포한
`<version>-dev.<commit>` 빌드는
<https://github.com/orgs/thisisthepy/packages?repo_name=compose-multiplatform-core-extended> 에 남아
있습니다(GitHub Packages 는 공개 패키지라도 다운로드마다 `read:packages` 토큰을 요구합니다). 로컬
빌드는 `extended/publish-local-all.sh` 입니다.

## Maven Central 릴리스

릴리스는 태그 `v<version>` 이 붙은 병합 커밋입니다. 태그만으로는 아무것도 올리지 않습니다. 그 태그를
지정해 `.github/workflows/extended-publish.yml` 을 수동 실행하면 서명해서 Sonatype Central Portal 로
올리고, 수동 실행에서 `AUTOMATIC` 을 고르지 않는 한 누군가 Publish 를 누를 때까지 그곳에서 기다립니다.
태그 없는 수동 실행(그리고 `suites: extended_publish` 로 실행한 CI)은 시험 실행입니다. 같은 번들을 그
실행만을 위해 만든 키로 서명하고 Central 과 같은 기준으로 검사하며, 어디에도 올리지 않습니다.

Sonatype 는 네임스페이스가 한 달에 올리는 파일 수와 바이트를 모두 세고, Central 의 버전은 바꿀 수
없습니다. 그래서 이렇게 정했습니다.

- 릴리스에는 업스트림이 내는 타깃을 모두 담습니다. 이 포크는 업스트림 Compose Multiplatform 을 그대로 대신하기 때문입니다.
  1.13.0-rc01-ext.2 까지 뺐던 tvOS 와 watchOS 도 1.13.0-ext.1 부터 들어갑니다. 워크플로의 `CENTRAL_SKIP_TARGETS` 에
  타깃을 적으면 빌드는 하되 번들에서 뺍니다(`central_bundle.py stage --skip-target`). 지금은 비어 있고, 업스트림이 내는
  타깃을 적으면 `extended/publish/check_skip_targets.py` 가 배포 워크플로의 계획 단계를 실패시킵니다.
- 파일마다 Central 이 요구하는 `.md5`, `.sha1` 과 `.asc` 만 붙이고, 선택인 `.sha256`, `.sha512` 는
  붙이지 않습니다(`central_bundle.py sign --all-checksums` 가 붙입니다).
- Javadoc jar 는 Central 이 허용하는 대로 비어 있고, sources jar 는 실제 소스입니다.
- 릴리스마다 모든 모듈이 하나의 버전으로 나갑니다. 바뀌지 않은 모듈도 마찬가지입니다. 각 모듈의
  메타데이터가 형제 모듈을 바로 그 버전으로 가리키므로, 하나라도 빠지면 아무도 배포하지 않은 좌표를
  가리키게 됩니다. 변경은 한 릴리스로 모아서 냅니다.

1.11.1-ext.6 기준으로 17,844 개 파일, 287 MB 가 9,356 개 파일, 약 256 MB 가 됩니다.

