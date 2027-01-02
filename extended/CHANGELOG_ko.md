# 포크 자체 모듈(`extended/`) 의 변경

`compose/` 아래의 upstream 변경 기록은 upstream 의 것입니다. 이 문서는 이 포크가 더한 모듈의 변경을 적습니다.
영어판은 [CHANGELOG.md](CHANGELOG.md) 입니다.

## 미출시 (1.13.0-ext.2)

### 창 모듈 (`org.thisisthepy.compose.window`)

- **추가.** 목록은 보이지 않는 줄까지 세어 몇 줄인지, 항목은 자기가 몇 번째인지 화면 낭독기에 알립니다(#506).
  `AccessibleElement` 에 `rowCount` 와 `rowIndex` 가 생겼고, `CollectionInfo` 와 `CollectionItemInfo` 에서
  채웁니다. macOS 는 `AXRowCount` 와 `AXIndex` 로, Windows 는 Grid 패턴의 줄 수와 집합 안의 위치와 크기로,
  Linux 는 객체 속성 `rowcount`, `posinset`, `setsize` 로 알립니다. 줄과 칸이 여럿인 격자는 수를 알리지 않습니다.
- **변경.** 투명을 요청하지 않은 Kotlin/Native macOS 창에는 `NSVisualEffectView` 가 없습니다(#507). 전에는 모든 창의
  콘텐츠 뷰가 그 뷰였고, 꺼진 채 그림에 가려져 있었습니다. 이제 콘텐츠 뷰는 보통 뷰이고, 투명한 창은 그 안의 맨
  아래에 효과 뷰를 둡니다. 콘텐츠 뷰를 `NSVisualEffectView` 로 여기는 코드는 그 자리에서 찾아야 합니다.
- **수정.** 제목 막대가 더 높을 때도 캡션 버튼은 Windows 의 버튼처럼 위쪽 32 dp 만 차지하고, 그 아래의 띠는 창을
  옮깁니다. 최대화 버튼의 Snap Layouts 자리가 띠만큼 높았습니다(compose-rust#1413).

### 디자인 시스템

- **호환 깨짐.** `org.thisisthepy.compose.adaptive` 의 중립 컴포넌트가 material3 와 같은 이름을 씁니다
  (compose-rust#39). `AdaptiveButton` 은 `Button`, `AdaptiveText` 는 `Text`, `AdaptiveSurface` 는 `Surface`
  입니다. `AdaptiveDivider` 는 material3 처럼 둘로 나뉩니다. `HorizontalDivider` 와, `vertical = true` 이던
  `VerticalDivider` 입니다. 옛 이름은 없습니다. material3 의 것도 함께 가져오는 파일은 둘 중 하나에 별칭을
  붙여야 합니다.
- **추가.** `CaptionStyle.buttonsAtTop` 은 캡션이 버튼보다 높을 때 버튼을 위에 붙인다는 뜻입니다. Fluent 에서
  참입니다(compose-rust#1413).
- **호환되지 않는 변경.** `CaptionTitlePlacement` 와 `CaptionStyle.titlePlacement` 를 없앴습니다. 자기 막대가 있는
  macOS 창은 시스템 제목을 보여 주지 않으므로, 상단 막대는 macOS 를 포함한 모든 플랫폼에서 제목을
  그립니다(compose-rust#1412). 이 값을 읽거나 정하던 코드는 그 줄을 지우면 됩니다.

## 1.13.0-ext.1 (2027-01-02)

### 기반과 좌표

- **바뀐 것.** 포크가 JetBrains 의 안정판 `v1.13.0`(upstream `81dc27113bb`; Jetpack Compose 1.13.0 과
  Material 3 1.5.0 리다이렉트, Kotlin 2.4.20 과 skiko 0.156.1 은 rc01 과 같음) 위에 있고, 모든 것이
  `1.13.0-ext.1` 로 배포됩니다 (#350). rc 줄은 `1.13.0-rc01-ext.3` 에서 끝납니다. rc 에서 안정판으로 가는
  호환 계층은 없고 rc 버전은 다시 배포하지 않습니다. 소비자는 한 버전을 옮깁니다.
- **없앤 것.** upstream 안정판은 Material 3 의 실험적 `ComponentStyles` 와 `ComponentProperties` 를
  없앱니다 (androidx material3 1.5.0). rc01 에서 이를 쓰던 코드는 더 이상 컴파일되지 않습니다.

### Compose 모듈 (`org.thisisthepy.compose`)

- **고친 것.** skiko 타깃(데스크톱, 네이티브, 웹)의 `ui-test` 에서 `performTouchInput` 과
  `performMouseInput` 의 `cancel()` 이 Android 의 `ACTION_CANCEL` 처럼 콘텐츠의 제스처를 취소합니다. 눌린
  포인터는 소비된 up 으로 끝나므로 `tryAwaitRelease()` 가 false 를 돌려주고 탭은 일어나지 않습니다. 이전에는
  아무 일도 하지 않았습니다. 취소 뒤의 마우스 이벤트는 눌린 상태가 아닙니다. (#196)

### 창 모듈 (`org.thisisthepy.compose.window`)

- **수정.** Kotlin/Native macOS 창이 `MacosWindow.onElements` 를 다시 부릅니다. 리더에 요소 목록이
  주어질 때마다 전체 목록을 넘깁니다. 선언만 되어 있고 불리지 않았습니다 (#228).
- **기능.** macOS 창이 CSS cursor 키워드로 포인터를 정합니다 (#301). Kotlin/Native 의
  `MacosWindow.setCursorShape(CursorShape)` 와 GraalVM 의 `setPointerShape(CursorShape)`
  (C `dxc_native_set_cursor_appkit`) 가 `CursorShape.appKit` 이 가리키는 `NSCursor` 를 씁니다. 세로 I-beam,
  컨텍스트 메뉴, 드래그 복사와 링크, 금지, 한쪽 방향 크기 조절까지 포함하고, `None` 이면 포인터를 숨깁니다.
  여섯 모양의 `setPointerShape(Int)` 는 그대로입니다.
- **기능.** GraalVM Linux 와 Windows 창이 CSS cursor 키워드로 포인터를 정합니다 (#283).
  `X11Window.setCursorShape(CursorShape)` 는 `CursorShape.x11Font` 가 가리키는 X 커서 폰트 글리프를 새 C
  함수 `dxc_native_set_cursor_font` 로, `Win32GraalWindow.setCursorShape(CursorShape)` 는
  `CursorShape.win32Idc` 가 가리키는 시스템 커서를 `dxc_native_set_cursor_id` 로 씁니다. Kotlin/Native 창과 같은
  표와 같은 호출입니다. 모든 키워드가 제 모양을 갖고, `None` 이면 포인터를 숨깁니다. 여섯 모양의
  `setCursor(Int)` 는 그대로입니다.
- **기능.** 웹뷰가 호출을 받는지 알립니다. `WebView.state` 가 `WebViewState.Creating`, `Ready`, `Gone` 중
  하나이고, `WebViewListener.onStateChanged` 가 바뀔 때마다 `onReady`, `onFailed`, `onProcessGone` 보다 먼저
  알립니다. Ready 가 아니면 `focus` 와 `destroy` 말고는 아무 일도 하지 않고, `evaluateJavaScript` 는 바로
  실패합니다. 페이지의 프로세스가 끝날 때 돌던 스크립트는 그 이유와 함께 실패합니다. 프로세스가 끝난 뷰는
  모든 시스템에서 다시 Ready 가 되지 않습니다. 없애고 새로 만듭니다. WebView2 는 iframe, GPU, 도우미 프로세스가
  끝난 것을 더 이상 `onProcessGone` 으로 알리지 않습니다. 페이지가 그대로 있기 때문입니다. Creating 동안 요청한
  `focus` 는 Ready 가 된 뒤 `onReady` 다음에 합니다. `focus(Next)` 와 `focus(Previous)` 는 모든 시스템에서
  페이지의 첫 요소나 마지막 요소에 포커스를 둡니다. `WebView` 에 `state` 가 새로 생겼으므로 포크 밖의 구현은
  이것을 더해야 합니다. `window/docs/webview-host.md` §4.1, §5 를 보세요. (#360)
- **기능.** 웹뷰 호스트가 `WebViewConfig.allowedOrigins` 를 받습니다 (#357): 호스트와 말을 주고받는
  페이지의 출처(origin)들로, `scheme://host[:port]` 꼴입니다. 다른 페이지의 메시지는 `onMessage` 에
  닿지 않고, `postMessage` 도 그 페이지에 아무것도 보내지 않습니다. 기본값 null 은 예전처럼
  애플리케이션 자신의 출처이고, 집합을 주면 그것이 목록 전부입니다. 형식이 틀린 출처는 config 를
  만들 때 실패합니다.
- **수정.** Windows 에서 페이지가 애플리케이션 자신의 스킴으로 보낸 `fetch` 와 `XMLHttpRequest` 가 끝납니다.
  호스트가 이유 문구(reason phrase) 없이 답해서 WebView2 가 오류도 없이 계속 기다리게 했고, 문서만 열렸습니다.
  로컬 폴더(`WebViewConfig.folder`)의 파일을 읽는 것도 이 경로입니다 (#359).
- **기능.** 웹뷰 호스트가 로컬 폴더를 내어줍니다, `WebViewConfig.folder = WebViewFolder(path, origin)`
  (#359). `file://` 이 아니라 `site://app` 같은 사용자 정의 스킴의 출처에서: 폴더 아래의 파일만, GET
  에만, 확장자에 따른 `Content-Type` 으로 답하고, 폴더·없는 파일·폴더를 벗어나는 경로는 목록 없이
  404 입니다. C 계약에 `dxc_webview_respond_file` 이 더해져 모든 백엔드와 네이티브 이미지가 구현하고,
  `NativeWebViewCalls` 에 `respondFile` 이 더해졌습니다: 직접 구현한 곳은 이것을 더해야 합니다.
- **수정.** 캡션 막대의 버튼에서 시작한 끌기가 macOS 창을 옮기면서 버튼까지 누르던 문제를 Kotlin/Native
  창과 GraalVM 창에서 고쳤습니다 (#432). 이제 두 창은 장면이 `startMove()` 로 넘긴 누름으로만 움직입니다.
  창은 포인터가 움직이면 누른 지점을 포인터 아래에 둔 채 따라가고, 두 번 클릭하면 시스템 설정에서 제목
  막대에 고른 동작을 합니다. 시스템이 포인터를 가져갈 때 장면은 누름이 끝났다는 알림을 받습니다. GraalVM
  창에서 아무 일도 하지 않던 `dxc_native_window_begin_drag(0)` 도 같은 일을 합니다.
- **기능.** `native/windows`(새 모듈, `org.thisisthepy.compose.window:native-windows`, `mingwX64`):
  `windows-shared` 의 Kotlin/Native Win32 창 위의 Compose 장면입니다. `windowsWindowSurface` 는 창의
  스왑체인에 Direct3D 12 위의 Skia 로 그리고, 가장자리를 끄는 동안은 창의 비트맵에 CPU 로 그립니다.
  `runWindowsWindow` 는 `runMacosWindow` 처럼 창을 열고 돌립니다. `scene` 에 `mingwX64` 가 더해지고,
  `Win32WindowPlatform.nativeWindow` 가 연 `Win32NativeWindow` 를 줍니다. "Extended publish" 워크플로는
  새 `windows` 잡(windows-2022)에서 `native-windows` 와 `windows-shared` 를 배포하고 번들에 둘 다
  요구합니다. `window/docs/native-windows.md` 를 보세요. (#343)
- **수정.** Windows 창에서 새 크기의 그리기 텍스처를 만들지 못하면, 그 크기를 다음 프레임들이 다시
  요청합니다(연속 세 번까지). 전에는 창이 다른 크기를 받을 때까지 그 크기를 잃었습니다.
  `dxc_native_frame_begin` 에서 스왑체인 리핏이 거부된 경우를 다루던 분기와 그 로그는 지웠습니다.
  DirectComposition 한 경로에서는 그 분기에 들어갈 일이 없습니다.

### 디자인 시스템 (`org.thisisthepy.compose.designsystem`)

- **추가.** 모든 디자인 시스템을 포크의 Windows 타깃인 `mingwX64` 로도 배포합니다. 지금까지는 창과 Compose 는 있는데
  디자인 시스템은 없어서 Windows Kotlin/Native 애플리케이션이 가져다 쓸 수 없었습니다. adaptive 테마는 Windows 에서
  Fluent 를 고릅니다.

### 배포

- **수정.** 데스크톱과 네이티브 타깃이 함께 쓰는 코드에서, skiko 의존성을 따로 적지 않아도
  `ui-graphics` 를 통해 `org.jetbrains.skia` 를 쓸 수 있습니다(#436). 데스크톱 모듈은 포크의
  `skiko-awt` 를, 나머지는 JetBrains 의 `skiko` 를 가리켰는데, 공유 코드에는 모든 타깃이 같은
  모듈에서 받는 것만 보입니다. 이제 모든 모듈이 `org.thisisthepy.compose.skiko:skiko` 를 가리키고, 이
  루트가 데스크톱은 포크의 `skiko-awt` 로, `mingwX64` 는 포크의 `skiko-mingwx64` 로, 나머지는 JetBrains
  의 klib 으로 보냅니다. `mingwX64` 모듈의 POM 도 JetBrains 가 배포하지 않는 좌표 대신 이
  `skiko-mingwx64` 를 가리킵니다.
- **더한 것.** Maven Central 릴리스에 업스트림처럼 `runtime`, `runtime-saveable`, `navigation-common`,
  `navigation-runtime` 의 tvOS 와 watchOS(`tvosArm64`, `tvosSimulatorArm64`, `watchosArm64`, `watchosArm32`,
  `watchosSimulatorArm64`)를 담습니다(#434).

### 포크 빌드

- **검사.** 전체 공개 API 검사(`check-public-api.yml`, ci.yml 의 `check_public_api`)가 Windows
  (`mingwX64`)를 포함한 모든 타깃의 klib 덤프를 검사합니다. mingwX64 용 skiko 의 Kotlin 절반을
  (`extended/skiko/build-skiko-mingw.sh --kotlin-only`) 빌드한 뒤 어떤 타깃도 끄지 않고 `jbApiCheck` 를
  실행합니다. mingwX64 타깃이 있는 모듈은 collection, runtime 계열, ui 계열(ui-backhandler, ui-skiko 포함),
  animation, animation-core, foundation, foundation-layout, material, material-icons-core, material-ripple,
  material3, material3-ripple, 그리고 여기서 빌드하는 lifecycle, navigationevent, navigation3 모듈이며, 각 klib
  덤프(`api/*.klib.api`)는 `mingwX64` 를 적습니다. Material 의 navigation, adaptive 계열, navigation suite,
  material3-window-size-class, animation-graphics, navigation-compose 는 Linux 타깃이 없는 것과 같이(f6cc96d)
  mingwX64 타깃이 없습니다. Windows 변형이 없는 아티팩트를 요구하기 때문입니다.
  `extended/compose/tests/public-api-mingw.test.sh` 가 이를 지키고, 검사가 먼저 실행합니다 (#120).

## 1.13.0-rc01-ext.3 (2026-12-28)

이 버전은 로컬 Maven 저장소에만 배포하고 Maven Central 에는 올리지 않습니다. 아래 디자인 시스템의
변경은 `1.13.0-rc01-ext.2` 에 맞춘 코드와 호환되지 않습니다.

### Compose 모듈 (`org.thisisthepy.compose`)

- **변경.** Skia 데이터로 만드는 글꼴은 이제 ui-skiko 의 `SkiaDataFont(identity, getData, weight,
  style, variationSettings)` 입니다. `Font(identity, data, weight, style)` 를 대신합니다. 글꼴은
  typeface 를 읽을 때마다 데이터를 요청하고 직접 보관하지 않으므로, Compose 의 캐시에 글꼴이 남아
  있어도 파일을 놓아줄 수 있습니다. 가변 글꼴 설정도 받습니다 (compose-rust#1042).

### 디자인 시스템 (`org.thisisthepy.compose.designsystem`)

- **추가.** 모든 모듈을 Linux arm64(`linuxArm64`)와 Windows(`mingwX64`)로도 냅니다 (compose-rust#39).
  `designsystem-adaptive` 는 Windows 에서 Fluent 를 고릅니다.
- **변경 (호환되지 않음).** `DesignSystem` 은 한 배색의 토큰과 `rules` 를 가집니다. 컨트롤의 모양은
  `ComponentRules` 가 `DesignTheme` 을 읽어 답합니다 (compose-rust#39). `system.button(variant)` 는
  `system.rules.button(variant, SystemTheme(system))` 이고, 재질, 움직임, 배지, 분할 화면, 코드 편집기도
  같은 방식으로 옮겼습니다. `ButtonStyle` 은 역할이 아니라 `Shape` 를 가지고, 테두리가 없으면 null 이
  아니라 너비가 0 입니다. 물결 효과는 `rules.press(theme)` 이고, `rules.elevation` 은 `Modifier` 를
  돌려줍니다.

  옛 이름과 새 이름입니다. `1.13.0-rc01-ext.2` jar 의 공개 API 와 이 버전의 공개 API 를 비교해 만들었습니다.
  이 표는 `DesignSystem` 인터페이스와 `ext.2` 에 있던 여섯 시스템(Material 3, Cupertino, Fluent, GNOME,
  Breeze, Deepin)에 똑같이 맞습니다. 여섯의 멤버가 모두 같았고 같은 방식으로 바뀌었습니다. `theme` 은
  `DesignTheme` 이고 `SystemTheme(system)` 으로 만듭니다.

  | `ext.2` | `ext.3` | |
  |---|---|---|
  | `id` | `id` | 그대로 |
  | `isDark` | `isDark` | 그대로 |
  | `color(ColorRole)` | `color(ColorRole)` | 그대로 |
  | `type(TypeRole)` | `type(TypeRole)` | 그대로 |
  | `shape(ShapeRole)` | `shape(ShapeRole)` | 그대로 |
  | `space(SpaceRole)` | `space(SpaceRole)` | 그대로 |
  | 없음 | `rules` | 새 이름 |
  | `button(ButtonVariant)` | `rules.button(ButtonVariant, theme)` | 옮김. `ButtonStyle` 의 필드가 다름 |
  | `badge()` | `rules.badge(theme)` | 옮김. `BadgeStyle` 의 필드가 다름 |
  | `codeEditor()` | `rules.codeEditor(theme)` | 옮김. `CodeEditorStyle` 의 필드가 다름 |
  | `splitPane(WidthClass)` | `rules.splitPane(WidthClass, theme)` | 옮김. `SplitPaneStyle` 의 필드가 다름 |
  | `motion` | `rules.motion` | 옮김. `Motion` 의 필드가 늘어남 |
  | `elevation(Dp, Color)` | `rules.elevation(Modifier, Dp, Shape, theme)` | 옮김. `ElevationStyle` 이 아니라 `Modifier` 를 돌려줌 |
  | `material(ColorRole)` | `rules.material(MaterialRole, theme)` | 옮김. `Thin`, `Regular`, `Thick`, `Chrome` 을 받음 |
  | `control(ControlKind)`, `progress(Boolean)`, `divider()` | `rules.controls(theme)` | `ControlsStyle` 하나로 옮김 |
  | `field()` | `rules.field(theme)` | 옮김 |
  | `scroll()` | `rules.scroll(theme)` | 옮김 |
  | `icons()` | `rules.icon(IconRole, theme)` | 옮김. 아이콘마다 물음 |
  | `picker(PickerKind)` | `rules.pickers` | 옮김 |
  | `overlay(OverlayKind)` | `rules.container(ContainerRole, theme)`, `rules.sheet(WidthClass, theme)`, `rules.overlayMotion(OverlayKind, theme)` | 나눔 |
  | `navigation(NavigationKind)` | `rules.navigation(WidthClass, theme)`, `rules.tabs(theme)` | 나눔 |

  동반 객체의 이름과 서명은 바뀌지 않았습니다.

  | 시스템 | `Companion`, `Light`, `Dark` | `of(isDark)` |
  |---|---|---|
  | `Material3DesignSystem` | 그대로 | 전에도 없음 |
  | `CupertinoDesignSystem` | 그대로 | 전에도 없음 |
  | `FluentDesignSystem` | 그대로 | 전에도 없음 |
  | `GnomeDesignSystem` | 그대로 | 그대로 |
  | `BreezeDesignSystem` | 그대로 | 그대로 |
  | `DeepinDesignSystem` | 그대로 | 그대로 |
  | `LiquidGlassDesignSystem` | 새 이름 | 새 이름 |

  `cupertino.shape(ShapeRole.Medium)` 은 전처럼 부릅니다. 재질은 아래처럼 부릅니다. 재질이 따로 없던 역할은
  전처럼 `cupertino.color(role)` 입니다.

  ```kotlin
  // ext.2
  cupertino.material(ColorRole.Surface)
  // ext.3: Surface 와 SurfaceContainer 는 Thick 이나 Chrome, SurfaceVariant 는 Thin 이나 Regular
  cupertino.rules.material(MaterialRole.Thick, SystemTheme(cupertino))
  ```

  없어진 이름: `LocalDesignSystem`(이제 `LocalDesignTheme`), `ElevationStyle`, `ControlKind`,
  `ControlStyle`, `NavigationKind`, `OverlayStyle`, `OverlayPresentation`, `OverscrollBehaviour`,
  `PickerKind`, `PickerPresentation`, `PickerStyle`, `SplitHandleStyle`(이제 `SplitHandle`),
  `TabIndicator`, `TitleAlignment`, `IconRole.Remove`, `IconRole.Copy`, `IconRole.Paste`, Cupertino 의
  `CupertinoSurface`, `cupertinoInsetSurface`, `cupertinoShadow` 와 `CupertinoDesignSystem` 의 상수,
  Fluent 의 `fluentSurface`.

- **추가.** `ComponentRules` 가 컨테이너, 시트, 내비게이션, 탭, 칩, 플로팅 액션, 메시지, 입력란, 선택기,
  캡션, 메뉴, 오버레이 움직임도 답하고, `ControlWidgets` 가 컨트롤을 그립니다. Liquid Glass 는 별도의
  시스템 `LiquidGlassDesignSystem` 이며, Cupertino 대신 macOS 와 iOS 의 기본값입니다. 웹의 기본값은
  Material 3 대신 Fluent 입니다.
- **변경.** 토큰은 compose-rust 의 렌더러가 그리는 값과 같습니다. Cupertino 컨트롤의 모서리는 10 dp,
  Fluent 의 간격은 2 dp 부터이고, Material 3 는 expressive 단계의 모서리를 씁니다. Fluent 의 재질은
  아크릴이고, Cupertino 의 유리는 네 가지 두께로 나옵니다.

### 창 모듈 (`org.thisisthepy.compose.window`)

- **변경.** Kotlin/Native macOS 창이 5초 동안 아무것도 그리지 않으면 레이어의 표면을 창과 똑같은 크기로
  맞춥니다. 크기가 바뀌는 동안에는 지금처럼 256픽셀 단위로 올려, 끄는 동안 표면이 많이 생기지 않게
  합니다. 레이어는 표면을 세 장 가지므로, 1440x900 창이라면 계산으로 18.0 MB가 14.8 MB가 됩니다. 새 크기마다
  한 프레임을 더 그리고, Skia의 GPU 캐시는 그다음 쉴 때 비웁니다.
- **수정.** 앱의 실행 고리가 끝날 때 닫히는 macOS 창이 화면에서 사라집니다 (#491). AppKit은 닫히는 창을
  서서히 지우는데 그 일을 실행 고리가 하므로, 지금까지는 프로세스가 끝날 때까지 창이 남았습니다.
  `NSApplication.run()`을 쓰는 앱은 새 `MacosApplicationLoop.run()`을 부릅니다.
- **수정.** Kotlin/Native macOS 창이 창 위로 끌고 온 파일, 창을 나간 파일, 놓은 파일을 다른 창처럼
  알립니다 (`FILES_ENTERED`, `FILES_EXITED`, `FILES_DROPPED`, #489). 지금까지는 놓은 파일을 받기만 하고
  알리지 않았습니다. 파일은 파일마다 하나씩 실린 파일 주소(URL)로 읽습니다.
- **수정.** X11 창에 어떤 크기의 아이콘이든 줄 수 있습니다 (#493). 한 변을 256픽셀까지로 줄여 보냅니다.
  전에는 창마다 원래 크기로 서버에 보냈고, 2048픽셀 아이콘은 요청 하나의 한도를 넘어 프로세스가 끝나게
  됩니다. Kotlin/Native에는 `X11Window.setIcon(rgba, width, height)`가 새로 생겼고, GraalVM 창의 호출은
  그대로입니다.

- **추가.** `COMPOSE_WINDOW_POINTER_LOG=1` 이면 Kotlin/Native macOS 창이 마우스 사건마다 표준 오류에 한
  줄을 적습니다. AppKit 이 보낸 것, 시스템에서 눌려 있는 단추, 장면에 준 것을 적습니다. 자리와 단추,
  시각만 적고 글자는 적지 않습니다 (dioxus-compose#374).

- **기능.** macOS 창이 앱이 제목 막대 자리에 그리는 바의 높이를 받습니다 (compose-rust#1302).
  `WindowConfig.titleBarHeight`, Kotlin/Native의 `MacosWindow.setTitleBarHeight(points)`, GraalVM의
  `NativeWindow.setTitleBarHeight(points)`입니다. 창 단추가 그 높이의 가운데에 오고 캡션의 높이도 같아집니다.
  크기를 바꾸거나 제목과 모양을 바꾸거나 전체 화면을 나온 뒤에도 그대로입니다. 높이는 28포인트와 시스템
  막대의 높이 사이로 맞춥니다. 주지 않으면 지금과 같습니다.

- **수정.** macOS 앱을 끝내라는 요청이 이제 앱의 루프를 돌아오게 하므로, 앱이 루프 뒤에 둔 마무리가
  돕니다. AppKit의 기본 동작은 루프 안에서 프로세스를 끝냅니다 (compose-rust#1308). Dock의 종료, 로그아웃,
  시스템 종료, 앱 메뉴의 종료(⌘Q)가 모두 같습니다. Kotlin/Native에서 `NSApplication.run()`으로 도는 앱은 먼저
  새 `MacosApplicationLoop.install()`을 부릅니다. 이 함수는 가리기와 종료가 있는 메뉴도 답니다.
  `quitRequested`로 종료 요청과 마지막 창 닫힘을 구별합니다. GraalVM에서는 `isWindowClosed()`가 true를
  답합니다. 이름 없이 부른 `installApplicationMenu()`는 앱의 이름을 씁니다.
- **수정.** Windows, Linux, macOS 의 화면 읽기 프로그램이 편집할 수 있는 콤보박스가 가리키는 선택지를
  읽습니다. 창이 콤보박스의 값으로 선택지를 찾았는데, 편집할 수 있는 콤보박스의 값은 입력한 글자입니다.
  이제 선택지의 id 인 `AccessibleElement.activeOptionId` 를 따릅니다. `struct dxc_element` 는 끝에
  `active_option_id` 가 붙어 504 바이트입니다 (compose-rust#942).
- **수정.** `common` 을 JVM 전용 모듈로도 컴파일할 수 있습니다 (#441). `Win32Idc` 를 Objective-C 헤더에서
  빼던 주석은 Kotlin 이 공통 소스에서만 받으므로, 주석 대신 `internal` 로 바꿨습니다. 커서 번호는
  `CursorShape.win32Idc` 로 읽습니다.

- **수정.** 창 모듈과 디자인 시스템의 모든 klib에 짧은 이름을 줍니다(`window-common`,
  `window-apple-webview`, `designsystem-cupertino`). 짧은 이름이 없으면, 공개 Kotlin에 이 형식이 나오는
  iOS 앱이나 프레임워크의 Objective-C 헤더에 Maven 좌표가 콜론까지 그대로 들어가 컴파일되지
  않았습니다 (compose-rust#1233).

- **수정.** Kotlin/Native macOS 창이 창 크기를 끌어서 바꾼 마지막 프레임 뒤에도 화면 낭독기에 위치를
  알립니다. 지금까지는 디스플레이 시계가 그린 프레임만 알려서, 그 뒤로 그리는 것이 없으면 낭독기에
  옛 위치가 남았습니다 (compose-rust#1148).

- **기능.** `WindowSteps.listener`(`org.thisisthepy.compose.window.scene`)가 창의 첫 프레임이 화면에 나올 때까지
  끝난 단계를 하나씩 받습니다. GPU 장치와 큐와 컨텍스트, 창, 장면, 드로어블, 그리기, Skia 의 flush, GPU 완료,
  화면에 넘기기입니다. GPU, 창, 드로어블, 스케줄 단계는 Kotlin/Native macOS 창만 알립니다 (compose-rust#1250).
- **기능.** `SceneFramePhases.listener`(`androidx.compose.ui.scene`, 내부 API)가 프레임의 각 단계가 언제
  시작하고 끝나는지 받습니다. 단계는 재구성, 레이아웃, 그리기이고, 데스크톱 창에서는 버퍼를 화면에 넘기는
  단계도 있습니다. iOS 와 웹을 포함해 툴킷이 그리는 모든 창에서 동작합니다 (compose-rust#1146).

- **수정.** GraalVM macOS 창도 Kotlin/Native 창처럼 전체 화면에서 빈 툴바를 숨깁니다. 그래서 내용 위를
  덮는 불투명한 띠가 생기지 않습니다. 전체 화면이 끝나거나 들어가지 못할 때까지 제목 표시줄이 없다고
  알립니다 (compose-rust#1170).
- **기능.** 가려진(비밀번호) 텍스트 필드를 그렇게 다룹니다 (#416, 접근성은 #392). 필드의 입력 세션이
  시작될 때 장면이 `ImeOptions.keyboardType`(Password 또는 NumberPassword)을 읽어 새
  `WindowPlatform.setMaskedTextInput(true)` 를, 끝나면 `false` 를 부릅니다. macOS 창(Kotlin/Native 와
  GraalVM)은 그동안 `EnableSecureEventInput` 을 켜고 입력기를 끕니다(ASCII 입력 소스만, 조합 없음).
  GraalVM 창의 편집 > 잘라내기와 복사하기는 비활성화됩니다. Windows 편집 메뉴는
  `DXC_EDIT_MENU_MASKED`(`EditMenuState(masked = true)`)를 받아 잘라내기와 복사하기를 회색으로
  둡니다. `window/docs/masked-text-field.md` 참고.

### 디자인 시스템 (`org.thisisthepy.compose.designsystem`)

- **추가.** `ColorRole.StackFrameHighlight` 와 `ColorRole.FocusedStackFrameHighlight` (compose-rust 의 47, 48,
  ordinal 46, 47, `HoverHighlight` 다음): 디버거가 멈춘 스택 프레임 줄과 포커스된 프레임 줄 뒤에 칠하는 비치는
  강조색입니다 (compose-rust #1082). 모든 시스템이 Code-OSS 의 `editor.stackFrameHighlightBackground`
  (밝은 모드 `0x33FFFF66`, 어두운 모드 `0x33FFFF00`)와 `editor.focusedStackFrameHighlightBackground`
  (밝은 모드 `0x73CEE7CE`, 어두운 모드 `0x4D7ABD7A`)를 ARGB 로 그대로 씁니다. Liquid Glass 는
  Cupertino 의 값을 씁니다. (#415)

### 배포

- **변경.** `extended/publish-local-all.sh` 는 그 번호의 태그가 붙은 커밋에서만 그 번호로 배포합니다.
  다른 커밋의 빌드는 로컬 저장소의 릴리스를 같은 번호로 덮어쓰거나 릴리스로 오인되기 때문입니다.
  `--dev` 를 주면 `<version>-dev` 로 배포합니다. "Extended publish local" 워크플로는 이때 스스로
  `--dev` 를 고릅니다.
- **변경.** 릴리스 태그를 올려도 Maven Central 업로드가 시작되지 않습니다. 그 태그를 지정한 수동
  실행만 업로드합니다.
- **고친 것.** Maven Central 릴리스에 Kotlin/JS 를 다시 담습니다(#325). 1.11.1-ext.6 은 `js` 를 뺐으므로
  (`CENTRAL_SKIP_TARGETS`) Kotlin/JS 소비자는 "No matching variant" 를 받았고, Gradle 플러그인의 JS 통합
  테스트 12개가 실패했습니다. 이 포크는 업스트림 Compose Multiplatform 을 그대로 대신하므로, 업스트림이
  UI 스택을 내는 타깃(desktop, macosArm64, iosArm64, iosSimulatorArm64, js, wasmJs)을 릴리스가 빼면
  `extended/publish/check_skip_targets.py` 가 배포 워크플로의 계획 단계를 실패시킵니다. tvOS, watchOS 는
  그대로 뺍니다.

## 1.13.0-rc01-ext.2 (2026-12-05)

### Compose 모듈 (`org.thisisthepy.compose`)

- **수정.** 툴킷이 꺼져 있으면 데스크톱에서 링크를 열 때 `java.awt.Desktop` 에 닿지 않습니다.
  `createPlatformUriHandler()` 는 `ExtendedAwt.available` 일 때만 `DesktopUriHandler` 를, 아니면
  `xdg-open`, `open`, `rundll32 url.dll,FileProtocolHandler` 를 실행하는 `CommandUriHandler` 를
  돌려줍니다. `-Dcompose.awt=false` 로 만든 GraalVM native image 가 텍스트 링크를 누를 때 Linux
  (`Desktop.isDesktopSupported` 의 `ParsingError`)나 macOS(금지된 `java.awt.Component`)에서 더 이상
  실패하지 않습니다. (#403, DarkPyonix/compose-rust#1176)
- **기능.** 임베더가 스크롤 가능 요소처럼 마우스 휠로 스크롤할 수 있습니다.
  `mouseWheelScrollDelta(event, bounds)` 가 델타를, `MouseWheelScrollRun(node, dispatch)` 가 휠
  한 번의 흐름을 끝까지 돌립니다. 둘 다 `@InternalFoundationApi` 입니다 (#371, #377).
- **수정.** 스크롤 가능 요소의 끝에서 트랙패드로 당기면 터치 드래그처럼 중첩 스크롤(`onPostScroll`)과
  `OverscrollEffect` 에 닿습니다. 휠은 그대로입니다 (#372, #378, DarkPyonix/compose-rust#1116).

### 창 모듈 (`org.thisisthepy.compose.window`)

- **기능.** 트랙패드 스크롤은 손을 떼는 순간이 있는 팬입니다. macOS 창(Kotlin/Native 와 GraalVM)과 Windows 창이
  `SCROLL` 대신 `WindowEvent.PAN_START`, `PAN_MOVE`, `PAN_END` (25, 26, 27)를 보내고, scene 은 이를 포인터 위치의
  `PanStart`, `PanMove`, `PanEnd` 로 Compose 에 넘깁니다. 그래서 스크롤 가능한 것이 손가락을 따라 움직이고 손을 떼면
  플링합니다. macOS 는 NSEvent 의 `phase` 를 읽고 손을 뗀 뒤의 모멘텀을 버립니다(두 번 스크롤하지 않습니다). 판단은
  common 의 `appKitScroll` 하나로 두 창이 함께 씁니다(GraalVM 창의 큐는 원본 `scrollWheel:` 기록, kind 64 를 싣고
  꺼낼 때 판단합니다). Windows 는 정밀 터치패드를 DirectManipulation 으로 읽습니다(`c/win32_direct_manipulation.cpp`,
  `c/win32_pan.h`). DirectManipulation 은 지원하는 모든 Windows 에 있으므로 설정 실패는 오류입니다. 창은
  `compose-rust: error: DirectManipulation <call> failed hr=0x<hr>; trackpad stays SCROLL` 을 한 번 기록하고
  터치패드는 `SCROLL` 로 남습니다. 마우스 휠은 전처럼 `SCROLL` 이고 Linux X11 은 바뀌지 않습니다.
  `dxc_win32_window.lib` 를 직접 링크하는 소비자는 `win32_direct_manipulation.obj` 를 더합니다.
  `window/docs/trackpad-pan.md` 를 보세요. (#401, DarkPyonix/compose-rust#1116)
- **기능.** Windows 창이 시스템 미디어 전송 컨트롤을 가집니다. 미디어 키와 Now Playing 플라이아웃
  (`c/win32_media_controls.c`, `dxc_media_controls_*`)이 Kotlin/Native cinterop 과 GraalVM 이미지
  (`Win32MediaControls`, `@InternalWindowApi`) 모두에 있습니다. 애플리케이션은 창이 보인 뒤 한 번 시작하고,
  재생 중인 것을 알려 주고, `dxc_media_controls_set_wake` 로 등록한 깨우기 뒤에 UI 스레드에서 재생, 일시정지,
  탐색, 건너뛰기 누름을 꺼냅니다. 부르지 않는 애플리케이션에는 바뀌는 것이 없습니다.
  (DarkPyonix/compose-rust#1168)
- **기능.** Windows 창이 보이지 않게 된 때를 알립니다. 최소화되거나 세션이 잠기면
  `WindowEvent.WINDOW_HIDDEN`, 복원·최대화되고 잠금이 풀리면 `WindowEvent.WINDOW_SHOWN` 이 오고, 이유
  (`HIDDEN_MINIMISED`, `HIDDEN_SESSION_LOCKED`)는 `keyCode` 에 담깁니다. Kotlin/Native 와 GraalVM 창 모두 같은
  C 창에서 보냅니다. 창의 상태만 알릴 뿐이며, FR-96 에 따라 데스크톱 플레이어는 창이 가려지거나 최소화되어도
  계속 재생합니다 (백그라운드에서 멈추는 것은 iOS 와 Android 뿐입니다).
  세션 잠금은 `wtsapi32.dll` 을 이름으로 불러 쓰는 `WTSRegisterSessionNotification` 으로 받고(새로 링크할 것
  없음), 창이 없어질 때 등록을 풉니다 (#387).
- **수정.** Kotlin/Native X11 창의 `pump(ms)` 가 기본 GLib 메인 컨텍스트도 기다리고, 준비된 것을 같은 호출에서
  X 읽기 뒤, 전달 전에 처리합니다. WebKitGTK 뷰의 이벤트(로드 완료, 스크립트 메시지)가 더 이상 한 턴 늦지
  않습니다 (#358). GLib 은 `dlopen(RTLD_NOLOAD)` 로 찾고 프로세스가 이미 올렸을 때만 씁니다. 링크하지 않으며,
  없으면 펌프는 그대로입니다. GLib 콜백 안에서의 펌프는 GLib 을 다시 돌리지 않고, 다른 스레드가 가진 컨텍스트는
  건드리지 않습니다. `native-linux` 를 링크하는 애플리케이션은 `-ldl -lpthread` 를 링크합니다(glibc 2.34
  이후에서는 빈 라이브러리).
- **기능.** Kotlin/Native 와 GraalVM 두 X11 창이 `pump(timeoutMillis, extraDescriptors: IntArray)` 를
  받습니다. 디스크립터는 X 연결과 같은 poll 에 `POLLIN` 으로 들어가고, 읽을 수 있는 것이 있으면 기다림이
  끝나며, 펌프는 그것을 읽지 않습니다. 앱 루프가 WebView 호스트의 `pollDescriptors()` 를 기다리는 방법입니다
  (compose-rust #1127). `pump(timeoutMillis)` 는 디스크립터 없는 같은 호출입니다. GraalVM C 라이브러리는
  `dxc_native_pump_fds(double, int32_t *fds, int32_t count)` 를 내보내고 `dxc_native_pump` 가 이것에
  맡깁니다. 기다림이 `select` 가 아닌 `poll` 이라 `FD_SETSIZE` 보다 큰 디스크립터도 기다립니다.
- **기능.** GraalVM X11 창이 Kotlin/Native 창처럼 네이티브 뷰를 놓습니다. `X11Window.nativeViews` 가
  `@CFunction` 으로 묶은 linux-shared 의 `x11_native_views.c` 위에 있습니다 (#362). `graalvm-linux` 를 쓰는
  native image 는 그 파일을 컴파일해 넣고 `-lX11 -lGL` 옆에 `-lXext` 를 링크합니다. SHAPE 호출 때문에
  `-lXext` 는 필수이고, Kotlin/Native 처럼 서버에 SHAPE 1.1 이 필요합니다. 포커스는 서버가 말하는 대로여서,
  뷰가 포커스를 가져가도 창의 포커스가 풀리지 않고 `onFocusChanged` 와 `isKey` 는 최상위 창을 따릅니다.
  `close` 는 창을 닫기 전에 붙인 순서대로 모든 뷰를 떼고, 그 뒤 `parentHandle` 은 0 입니다.
- **추가.** OS 웹뷰 호스트 (`docs/webview-host.md`, #332). `common` 에 `WebViewHost`, `WebView`,
  페이지 쪽 다리 스크립트(`window.darkpyonix.postMessage` 와 그 `message` 이벤트)가 있습니다. 새
  모듈 `apple-webview` 의 `AppleWebViewHost` 는 시스템 WKWebView 이며, macOS 와 iOS 가 같은
  Kotlin 을 씁니다. 그 뷰는 `NativeViews.attach` 로 네이티브 뷰 슬롯에 놓입니다. 사용자 스킴은 나중에, 어느
  스레드에서든 답할 수 있고, 다리는 애플리케이션 자신의 출처에서만 동작합니다.
- **추가.** `windows-webview` (`org.thisisthepy.compose.window:windows-webview`): Windows 의 웹뷰
  호스트 `WindowsWebViewHost`. 네이티브 뷰 슬롯에 놓이는 자식 창 안의 WebView2 입니다. C++ 는
  `WebView2LoaderStatic.lib` (`fetch-webview2-sdk.sh`) 와 링크되어 애플리케이션 옆에 로더 DLL 을
  두지 않습니다. 페이지에서 Tab 으로 나가는 것과 제목은 이제 어느 페이지에서든 받고, 메시지는
  여전히 애플리케이션 자신의 페이지에서만 받습니다.
- **추가.** 웹뷰 호스트의 Android: `android-webview` (`AndroidWebViewHost`), 같은 `NativeWebViewHost`
  아래의 android.webkit.WebView 이며 androidx.webkit 1.17.1 을 씁니다. `common` 도 Android 로
  빌드됩니다.
- **추가.** native image 의 웹뷰 호스트: `graalvm/graalvm-webview`
  (`org.thisisthepy.compose.window:graalvm-webview`) 의 `GraalWebViewHost` 가 각 시스템의 웹뷰 C 를
  이름으로 부릅니다. 세 시스템은 이제 하나의 C 계약 `dxc_webview.h` 를 함께 쓰고(모든 콜백에 뷰 태그,
  모든 시스템에 `pump`/`poll_fds`), WKWebView 는 Kotlin/Native 에서도 공통 `NativeWebViewHost` 아래의
  Objective-C (`apple_webview.m`) 입니다.
- **추가.** 웹뷰 호스트의 iOS: `apple-webview` (전의 `native/macos-webview`, 아직 출시 전) 가 같은
  `AppleWebViewHost` (전의 `MacosWebViewHost`) 를 `iosArm64` 와 `iosSimulatorArm64` 로도 빌드합니다.
  `common` 도 두 타깃으로 빌드됩니다.
- **바뀐 것.** `apple-webview` 가 더 이상 WebKit 을 링크하지 않습니다 (#384, compose-rust #1127 NFR-2).
  첫 호스트가 `dlopen` 으로 열고 클래스를 이름으로 찾으므로, 모듈을 링크했지만 웹뷰를 만들지 않는 macOS 나
  iOS 애플리케이션은 WebKit 을 올리지 않습니다. WebKit 을 올릴 수 없으면 호스트를 만들 때 이유를 말하는
  `IllegalStateException` 을 던집니다. `apple_webview.m` 을 컴파일하는 native image 도 링크에서
  `-framework WebKit` 을 뺍니다.
- **추가.** `linux-webview` (`org.thisisthepy.compose.window:linux-webview`): Linux 의 웹뷰 호스트
  `LinuxWebViewHost`. 네이티브 뷰 슬롯에 놓이는 GtkPlug 안의 WebKitGTK 4.1 입니다. GTK, WebKitGTK,
  libsoup 은 `dlopen` 으로 열고, 뷰가 있는 동안 창 루프가 `pollDescriptors()` 를 기다리고 `pump()` 를
  부릅니다. Windows 와 Linux 는 하나의 C 계약과 그 위의 Kotlin 계층, 공통 `NativeWebViewHost` 를
  함께 씁니다.
- **기능.** GraalVM Windows 창이 Kotlin/Native 창처럼 네이티브 뷰를 놓습니다. `Win32GraalWindow.nativeViews`
  가 같은 `dxc_native_view_*` C 위에 있습니다. `Win32GraalWindow.close` 는 창을 없애기 전에 붙인 순서대로 모든
  뷰를 떼고, 그 뒤 `parentHandle` 은 0 입니다 (#363).
- **수정.** Kotlin/Native X11 창의 네이티브 뷰가 공통 계약을 따릅니다 (#361). 각 뷰는 창 자신의 컨테이너 창에
  들어가, 크기를 바꾸지 않고 잘리며 그리기와 포인터 모두에서 구멍을 둘러 모양이 잡힙니다. 배치는 프레임이
  표시되기를 기다립니다. 포커스는 서버가 말하는 대로(`XGetInputFocus`)여서 포커스가 뷰로 옮겨도 창의 포커스가
  풀리지 않습니다. 포인터가 뷰로 들어가면 장면은 `POINTER_EXIT` 를, 구멍으로 들어가면 `POINTER_ENTER` 를
  받습니다. 호출자가 없앤 뷰의 X 오류가 더 이상 프로세스를 끝내지 않습니다. 서버에 SHAPE 1.1 이 필요하며,
  없으면 `attach` 가 모든 뷰를 거부하고 표준 오류에 한 번 알립니다. 모듈을 빌드하려면
  `X11/extensions/shape.h`(libXext 개발 헤더)가 필요합니다. `close` 뒤 `parentHandle` 은 0 입니다.
- **바뀐 것.** X11 네이티브 뷰의 요청과 오류 트랩이 하나의 C 파일
  `extended/window/linux-shared/c/x11_native_views.c` 에 있고, `native-linux` 는 이를 klib 에, GraalVM X11
  창은 이미지에 컴파일해 넣습니다 (#374). `native-linux` 를 링크하는 애플리케이션은 `-lX11 -lXext` 를
  링크합니다. SHAPE 호출 때문에 `-lXext` 는 필수입니다. 트랩은 프로세스마다 하나인 X 오류 처리기로, 앞의
  처리기에 이어집니다.
- **수정.** 구멍이 전부를 덮는 Kotlin/Native X11 네이티브 뷰가 더 이상 통째로 보이지 않습니다.
  GraalVM 창처럼 컨테이너의 그리기·입력 셰이프가 비어 있습니다(#379). 빈 셰이프는 이제 개수 0의
  NULL이 아닌 버퍼로 `dxc_native_view_place`에 전달되며, 헤더는 이를 셰이프를 지우는 NULL과 구분해 적습니다.
- **바뀐 것.** 네이티브 뷰의 슬롯 로직이 common 의 것, 작은 백엔드 위의 `NativeViewSlots` 입니다.
  `@InternalWindowApi`(어기면 오류인 opt-in)로 표시되어, 플랫폼 층이 나누지만 약속하지 않는 것입니다.
  `Win32NativeWindow.nativeViews` 의 타입은 `NativeViews` 입니다 (#363).
- **없앤 것.** `WindowsNativeViews` 와 `Win32NativeViewsBackend`(windows-shared). 이 저장소 밖에 호출자가
  없던 공개 타입입니다. `Win32NativeWindow.nativeViews` 와 `Win32GraalWindow.nativeViews` 가 돌려주는
  `NativeViews` 인터페이스를 쓰세요. `attached` 와 `detachAll` 은 이제 창이 닫을 때 스스로 합니다 (#363).
- **기능.** GraalVM macOS 창이 Kotlin/Native 창처럼 네이티브 뷰를 놓습니다. `nativeViews` 슬롯은
  장면 위에 있고, Metal 뷰를 담는 평범한 루트 뷰 위에 놓입니다 (#364, #380).
- **성능.** 스크린 리더가 듣는 동안 장면은 바뀐 것만 알립니다. 시맨틱스가 바뀌면 그 소유자의 트리를,
  레이아웃이 바뀌면 그 아래 노드만 다시 설명하고, 둘 다 없는 프레임은 아무것도 설명하지 않습니다
  (`WindowPlatform.updateAccessibility`). `AccessibilityCache` 는 없어지고 `describeForReaders()` 는
  쓰이지 않던 `drew` 인자를 잃습니다 (#367, #370, DarkPyonix/compose-rust#1148).
- **수정.** macOS Kotlin/Native 창은 창마다 하나의 시계, 디스플레이의 시계로 그립니다
  (`WindowPlatform.drawsOnDisplayClock`). 애니메이션이 더 이상 디스플레이 주사율보다 빨리 그리지
  않습니다 (#365, #366, DarkPyonix/compose-rust#1144).
- **없앤 것.** 아무도 부르지 않던 macOS 창 자체의 시맨틱스 순회(`NativeSemantics` 와 그 도우미).
  `DeclaredElementRoles` 는 남습니다 (#369).
- **수정.** macOS 세로 크기 조절 프로브가 중간에 잡힌 얇은 조각이 아닌, 전체 높이의 표시 사각형만
  받아들입니다 (#393, #394).

### 포크 빌드

- **수정.** Node 는 nodejs.org 에서, Yarn 은 GitHub 릴리스에서만 받습니다. Maven Central 의
  `429 Too Many Requests` 로 Web 빌드가 더 이상 실패하지 않습니다 (#376, #391).
- **수정.** `extended/skiko/build-skiko-mingw.sh` 가 `maven-mirror.init.gradle` 에서 더 이상 스택
  넘침을 일으키지 않습니다. 다시 더한 Central 을 이름이 아닌 정체로 압니다 (#352).

## 1.13.0-rc01-ext.1 (2026-12-03)

### 기반과 좌표

- **바뀐 것.** 포크가 JetBrains 의 `v1.13.0-rc01`(Jetpack Compose 1.12.0-beta01 소스, Kotlin 2.4.20,
  skiko 0.156.1) 위에 있고, 모든 것이 `1.13.0-rc01-ext.1` 로 배포됩니다 (#349). 소비자는 한 버전을 옮기고
  Kotlin 2.4.20 으로 빌드합니다.
- **없앤 것.** Lifecycle, SavedState, NavigationEvent, WindowManager 와 내부용 annotation, collection
  라이브러리는 더 이상 `org.thisisthepy.compose` 아래로 배포하지 않습니다. JetBrains 도 멈췄습니다 (#3357,
  #3151). Google 의 `androidx.*` 아티팩트를 쓰면 됩니다. 이 포크가 내는 모든 타깃, Linux 와 MinGW 까지
  덮습니다.
- **추가.** 업스트림의 새 모듈 `ui-skiko` 와 `material3-ripple` 을 포크의 Linux, MinGW 타깃과 함께
  배포합니다. `Font(identity, SkData)` 는 이제 `ui-skiko` 에 있습니다.

### 창 모듈 (`org.thisisthepy.compose.window`)

- **수정.** 수정 키만 눌렀다 떼도 장면에 키로 도착하고, `LocalWindowInfo.current.keyboardModifiers` 가
  포인터 이동이나 포커스된 필드 없이도 눌린 키를 따릅니다 (#337, compose-rust #1089). 두 macOS 창은
  `flagsChanged:` 를 그 키의 누름이나 뗌으로 바꾸고(공유 `AppKitModifierKeys`), X11 창은 수정 키의
  keysym 에 번호를 붙이며, 장면의 창 정보는 AWT 창만 설정하던 Compose 전역값 대신 창이 들은 것을
  읽습니다. 키보드를 잃으면 모든 수정 키를 뗀 것으로 봅니다.
- **바뀐 것.** Win32 창의 이벤트가 macOS 와 X11 창처럼 공유 번호 체계를 씁니다. 키는 AppKit 키 코드로,
  수정 키는 NSEvent 비트로 옵니다(공통 `Win32Keys`, 두 리더 모두 적용). Shift, Control, Alt 는 좌우를
  구분합니다. 원래 가상 키와 1/2/4/8 수정 비트를 직접 해석하던 소비자는 이제 공유 값을 읽습니다.
  장면은 문장 부호 키와 Caps Lock 도 압니다.
- **수정.** macOS Kotlin/Native의 전체 크기 콘텐츠 창은 전체 화면에서 도구 막대와 캡션을 숨겨 콘텐츠 위의
  불투명한 띠를 없앱니다. 전체 화면을 종료하거나 AppKit이 전체 화면에 진입하지 못하면 도구 막대가 보이던 상태와
  창 모드의 캡션을 복원합니다. (#323)

### 디자인 시스템 (`org.thisisthepy.compose.designsystem`)

- **추가.** `ColorRole.HoverHighlight`: 코드 편집기에서 마우스를 올린 범위나 찾은 범위 뒤에 칠하는 비치는
  강조색입니다 (compose-rust #1090). 각 시스템의 강조색을 Code-OSS 처럼 밝은 모드 15 %, 어두운 모드 25 %
  로 씁니다. Fluent 는 Code-OSS 의 `editor.hoverHighlightBackground` 그대로이고, Liquid Glass 는
  Cupertino 의 값을 씁니다.

### 패키징 템플릿 (`extended/packaging`)

- **바뀐 것.** 템플릿이 compose-rust 패키저가 실제로 내보내는 것을 담습니다. 그 패키저들이 템플릿을
  채우고(compose-rust FR-22.6 기준 11) 템플릿이 채운 것에 더하기만 할 수 있기 때문입니다. 규칙은
  `metadata-map.md`에 있습니다.
  - `flatpak-manifest.json.in`은 모든 Flathub 매니페스트에 공통인 부분입니다. Flathub가 받지 않는
    `dir` 소스가 없고, 페이로드(URL과 SHA-256의 압축 파일, patchelf 모듈, 창의 소켓, 아이콘)는
    패키저가 더합니다. 런타임 기본값은 25.08입니다.
  - `application.manifest.in`은 DPI 인식과 함께 `asInvoker`를 담고 앱 정보와 설명은 담지 않습니다.
    compose-rust로 만든 모든 Windows 실행 파일이 같은 매니페스트를 담으므로 자리표시자가 없습니다.
  - `AppxManifest.xml.in`은 `{{identity_name}}`(스토어가 예약한 이름), `{{arch}}`, `{{language}}`,
    `{{background_color}}`(기본 `transparent`)를 받습니다.
  - `app.metainfo.xml.in`은 `{{summary}}`, `{{developer_id}}`, `{{metadata_license}}`를 받고,
    `app.desktop.in`의 `Comment=`는 `{{summary}}`입니다.

### 배포

- **수정.** 포크의 jar 가 라이선스를 라이브러리의 androidx 그룹 아래가 아닌, 배포되는 좌표 아래
  (`META-INF/org/thisisthepy/compose/<library>/LICENSE.txt`)에 둡니다. androidx 로 돌려보내는 모듈
  (그 라이선스만 담고 `androidx.compose.runtime:runtime` 에 의존하는 `runtime-desktop`)이 Google 의 jar 와 같은
  항목을 클래스패스에 두어, ProGuard 와 uber jar 가 그것을 두 번 만났습니다. 이제
  `extended/compose/check-local.py` 는 `META-INF/androidx/` 아래에 무엇이든 있는 포크 jar 에서 실패합니다. (#315)

- **수정.** 데스크톱 애플리케이션이 skiko-awt 를 하나, 이 포크의 것만 받습니다. `desktop-jvm-<target>` 과 포크의
  skiko-awt 가 이름을 대는 JetBrains 의 네이티브(`org.jetbrains.skiko:skiko-awt-runtime-<target>`)가 저마다
  `org.jetbrains.skiko:skiko-awt` 에 의존해, 같은 클래스가 모든 데스크톱 클래스패스에 두 번 있었습니다. ProGuard 와
  uber jar 는 중복에서 멈췄고, JVM 은 먼저 온 쪽을 올렸습니다. 이제 네이티브에 대한 모든 의존이 `.module` 과
  `.pom` 에서 그것을 뺍니다(모든 모듈에는 `repoint-desktop-skiko.py`, skiko-awt 자체에는
  `republish-skiko-awt.py`). (#317)
## 1.11.1-ext.6 (2026-11-23)

### 배포

- Maven Central 릴리스에서 tvOS, watchOS, Kotlin/JS 를 뺍니다(`CENTRAL_SKIP_TARGETS`. `all_targets` 를 켜고
  수동 실행하면 냅니다). 체크섬은 Central 이 요구하는 `.md5`, `.sha1` 만 붙입니다. 1.11.1-ext.5 번들로는
  17,844 개 대신 9,356 개 파일입니다. Wasm, iOS, macOS, Linux, Windows, 데스크톱 JVM, Android 는 그대로입니다.
- 업로드하는 워크플로는 브랜치 푸시, 풀 리퀘스트, 일정으로 시작되지 않습니다. 그렇게 될 수 있으면
  `extended/publish/check_publish_triggers.py` 가 배포 계획 단계를 실패시킵니다. 2026-11-14 이후 아무것도
  시작하지 않던 GitHub Packages 개발 빌드는 워크플로에서 없앴습니다.

### 바뀐 것

- **macOS Kotlin/Native 창에서 크기는 그대로 두고 움직이는 네이티브 뷰를 더 싸게 옮깁니다.** 스크롤처럼 자리만 바뀌면
  `setFrame:` 대신 `setFrameOrigin:`, 크기만 바뀌면 `setFrameSize:`를 부릅니다. 크기를 유지한 뷰 넷을 옮기는 데
  뒤따르는 Core Animation 커밋까지 합해 `setFrame:`로는 프레임당 69~71µs, `setFrameOrigin:`로는 51~61µs가
  들었습니다(400 프레임의 중앙값). 뷰가 놓이는 자리는 같습니다. (DarkPyonix/compose-rust#855)

- **Windows 창이 DPI가 바뀐 뒤 포인트 단위 크기를 지키지 못하던 문제를 고쳤습니다.** `windows-shared` 의
  문제여서 Kotlin/Native 창과 GraalVM 창 모두 해당합니다. 창은 `WM_DPICHANGED` 가 제안하는 사각형을 그대로
  썼는데, Windows는 이 창의 틀을 모른 채 예전 바깥 사각형을 비율대로 늘이거나 줄여 그 사각형을 만듭니다. 그래서
  320x240 포인트 창(200 %에서 640x480 픽셀)이 125 %에서 400x300이 아니라 398x297 픽셀이 되었습니다. 이제 창은
  자기 크기를 기억하고(애플리케이션이 준 크기는 포인트로, 사용자가 끌어 맞춘 크기는 그때 DPI의 픽셀로,
  `win32_dpi.h`), 새 DPI에서 클라이언트 영역을 그 크기로 맞춥니다. 반 픽셀은 X11처럼 올림하고, 위치는 Windows가
  제안한 왼쪽 위이며, 최소 크기보다 작아지지 않습니다. `WM_GETDPISCALEDSIZE` 에도 같은 크기로 답하므로
  Windows가 제안하는 사각형부터 맞고, 적용한 뒤 클라이언트 영역을 재어 틀이 다르면 바깥 크기를 한 번 고칩니다.
  DPI가 여러 번 오가도 크기가 조금씩 어긋나지 않고 처음 크기로 돌아옵니다. 최대화, 최소화, 스냅된 창은 차지한
  자리를 그대로 지키고, 복원될 때 제 크기를 돌려받습니다. (DarkPyonix/compose-rust FR-82)
- **Kotlin/Native Windows와 Linux 창에서 마우스 휠이 반대로, 그리고 너무 멀리 스크롤되던 문제를 고쳤습니다.**
  창은 스크롤의 이동량을 줄 단위로 보내며, 양수 y는 아래쪽을 보여 달라는 뜻입니다(AWT의 휠 회전과 같은
  부호). 데스크톱 Compose(GraalVM 창이 거치는 쪽)는 이것을 뒤집지만, foundation의 `WindowsScrollConfig`
  (mingwX64)와 `LinuxScrollConfig`(linuxX64, linuxArm64)는 뒤집지 않았습니다. Windows는 #169가 GraalVM
  경로를 위해 창의 세로 값을 뒤집기 전까지는 맞았는데, 그 변경이 Kotlin/Native 설정에도 닿았습니다. 그
  설정은 한 칸이 움직이는 줄 수도 한 번 더 곱해서, 기본값에서 세 배 멀리 움직였습니다. Linux 설정은 처음부터
  부호가 틀렸고 한 줄에 64 dp, 한 칸에 192 dp를 움직였습니다. 이제 둘 다 같은 시스템의 데스크톱 Compose와
  같은 줄 거리로 답합니다. Windows는 스크롤되는 변의 1/20, Linux는 그 제곱근입니다. 창은 바꾸지 않았으므로
  GraalVM 경로가 두 번 뒤집히지 않습니다. `WindowEvent.SCROLL` 에 각 창이 보내는 값과 각 설정이 그것을
  어떻게 바꾸는지 표로 적었습니다. foundation이 바뀌었습니다.
- **Kotlin/Native macOS 창에서 휠과 트랙패드로 아무것도 스크롤되지 않던 문제를 고쳤습니다.** 원인은 두 가지였습니다.
  창의 스크롤 기록은 포인터 이벤트가 위치를 담는 자리에 이동량을 담기 때문에, 장면은 모든 스크롤을 창의 왼쪽 위
  모서리로 보냈습니다. Compose는 스크롤의 위치에서 대상을 찾으므로, 그 모서리 아래에 있는 것만 스크롤될 수
  있었습니다. 또 foundation의 macOS 스크롤 거리(`MacOsScrollConfig`)는 `NSEvent` 만으로 계산했는데, 이 창은
  장면에 `NSEvent` 를 넘기지 않으므로 모든 스크롤이 0이 되었습니다. 이제 장면은 마지막 이동, 누름, 뗌, 진입이
  포인터를 둔 곳을 기억해 스크롤을 그곳으로 보내고, macOS 창은 이동보다 먼저 온 스크롤 앞에 포인터의 현재 위치를
  알려 줍니다. foundation의 macOS 설정은 `NSEvent` 가 없으면 포인터 변화의 이동량을 읽습니다. 한 줄은
  NSScrollView의 한 줄인 10 dp이고, 트랙패드 10 포인트가 한 줄이므로 트랙패드는 손가락이 움직인 만큼 내용을
  움직입니다. `NSEvent` 가 있는 스크롤은 전과 같이 계산합니다. `WindowEvent.SCROLL` 에 모든 창 계층이 보내는
  단위와 부호를 적었습니다. foundation이 바뀌었으므로, 사용하는 쪽은 이 커밋 이후의 Compose 빌드가 필요합니다.
- `graalvm/graalvm-windows` 모듈이 새로 생겼습니다. 네이티브 이미지의 Win32 창(`Win32GraalWindow`,
  `Win32Frames`, 크기 조절 중 그리는 업콜)을 compose-rust 에서 옮겨 왔습니다. `frameTimeNanos()` 는
  단조 시계의 `FrameClock` 을 읽으므로, 프레임 시각은 16 ms 씩 세지 않고 실제 시계를 따릅니다.
- **Windows 마우스 휠이 반대로 스크롤되던 문제를 고쳤습니다.** GraalVM과 Kotlin/Native 두 경로 모두입니다.
  Win32는 휠을 사용자 반대쪽으로 굴리면 양수로 세고 Compose는 양수 `scrollDelta.y` 를 아래로 읽으므로,
  이제 `WM_MOUSEWHEEL` 의 값을 뒤집습니다. (#169)
- **Linux 창은 이제 기본으로 장식이 없습니다.** `native/linux` 와 `graalvm/graalvm-linux` 는 이제
  `WindowConfig.chrome` 을 읽으며, 기본값은 `WindowChrome.Modern` 입니다. 창 관리자의 프레임을 떼고,
  장면이 캡션과 버튼을 그립니다(`caption()` 이 그 띠를 알려 주며 `buttonsDrawnByScene = true` 입니다).
  `decorated = true` 여도 같습니다. 창 관리자의 프레임과 제목 표시줄을 두려면
  `chrome = WindowChrome.System` 을 넘깁니다
  ([#149](https://github.com/thisisthepy/compose-multiplatform-core-extended/pull/149)).
- Linux 창은 장면의 `AccessibleElement` 레코드로 AT-SPI 를 내보냅니다
  (`WindowPlatform.setAccessibility`). `AtspiSemanticsSource`, `NodeFacts`, `describeFacts`, 그리고
  graalvm-linux 의 `X11Accessibility` 는 없어졌고, `AtspiActions` 는 이제
  `perform(id, action, argument)` 와 `windowOrigin()` 입니다
  ([#149](https://github.com/thisisthepy/compose-multiplatform-core-extended/pull/149)).

### 더한 것

- 두 Linux 창에 `startMove`, `startResize`, `performCaptionAction` 이 생겼습니다.
  `_NET_WM_MOVERESIZE` 와 `_NET_WM_STATE` 를 쓰며, 캡션을 더블 클릭하면 최대화하거나 되돌립니다
  ([#149](https://github.com/thisisthepy/compose-multiplatform-core-extended/pull/149)).
- `native/linux-scene` (새 모듈, `org.thisisthepy.compose.window:native-linux-scene`): Kotlin/Native X11
  창에서 `ComposeWindowHost` 가 그리는 표면 `x11WindowSurface` 입니다. 창의 새 `makeCurrent()` 와
  `resizePainter` 를 씁니다 ([#149](https://github.com/thisisthepy/compose-multiplatform-core-extended/pull/149)).
