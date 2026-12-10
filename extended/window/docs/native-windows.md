# native/windows: the Compose scene on the Kotlin/Native Windows window (#343)

`org.thisisthepy.compose.window:native-windows` (target `mingwX64`, coordinate
`native-windows-mingwx64`) hosts a Compose scene in the Win32 window of `windows-shared`, the
way `native-macos` does on AppKit and `native-linux-scene` on X11. It is published at the
fork's one version, the version `native-linux` and `native-macos` carry.

## What it is

- `windowsWindowSurface(platform)`: the `WindowSurface` a `ComposeWindowHost` draws into on a
  `Win32WindowPlatform` (`Win32System.windows.newPlatform()`). Skia over Direct3D 12: a
  `DirectContext.makeDirect3D` on the window's adapter, device and queue, and each frame a
  `BackendRenderTarget.makeDirect3D` over the swapchain buffer `Win32NativeWindow.beginFrame`
  hands out (`DXGI_FORMAT_B8G8R8A8_UNORM`, the swapchain's format). Closing the frame presents it
  (`Win32NativeWindow.endFrame`); `Win32WindowPlatform.present` only reads the sizes. Null for
  any platform that is not an opened `Win32WindowPlatform`.
- The resize frame: while the reader drags an edge Windows runs its own loop, so the surface
  registers the host's painter as the window's draw callback (`Win32Loop.setDrawCallback`), and
  while the C side wants that frame on the CPU (`Win32Loop.rasterFrameWanted`) the frame is a
  raster Skia surface over the bitmap `Win32Loop.beginRasterFrame` hands out, given back with
  `endRasterFrame`. A bitmap smaller than the size asked for gives no frame rather than one at
  the wrong size.
- `runWindowsWindow(config, padContentForCaption, content)`: opens the window, hosts `content`
  and runs it until it closes, as `runMacosWindow` does.

## API parity

| | macOS | Linux | Windows |
|---|---|---|---|
| Window | `native-macos` (`MacosWindowPlatform`) | `native-linux` (`X11Window`) | `windows-shared` (`Win32WindowPlatform`) |
| Surface for the scene | `macosWindowSurface` (Metal) | `x11WindowSurface` (GLX), in `native-linux-scene` | `windowsWindowSurface` (Direct3D 12), in `native-windows` |
| Run a window | `runMacosWindow` | `runComposeWindow(X11Window(), ..., ::x11WindowSurface)` | `runWindowsWindow` |
| Frame during a live resize | drawn inside the resize | `X11Window.resizePainter` | the window's draw callback, on the CPU |

`windows-shared` stays without Compose (its CI greps for it), as `native/linux` does; the
surface and the scene live in `native-windows`.

## Linking

The application is an MSVC executable and its final link is MSVC's (`windows-shared/README.md`,
"Linking"): it links the objects of `windows-shared/c` and the libraries listed there. Nothing
in `native-windows` adds C of its own. How a consumer sets that link up is
thisisthepy/compose-multiplatform-extended#30.

## Publishing

The "Extended publish" workflow publishes it from a job of its own, `windows` (windows-2022):

1. The macOS build cell builds the `scene` with `mingwX64` beside `jvm` and `macosArm64`, so
   the scene's root names the Windows variant, and its local repository (`repo-macos`) carries
   the fork's Compose for `mingwX64` and `common`.
2. The `windows` job puts `repo-macos` in its local Maven repository and runs
   `scripts/windows_publish_project.py write`: a project of `windows-shared` and
   `native/windows` only, with `common` and `scene` named by their published coordinates, so
   neither is published again with one target. It builds and tests `native/windows`, publishes
   with `kotlin.bat test -m windows` and `kotlin.bat publish mavenLocal`, puts the files back (`restore`) and uploads
   `repo-windows`.
3. The bundle stages `repo-windows` after `repo-macos`, requires
   `org.thisisthepy.compose.window:native-windows` and `:windows-shared`, and the consumer check
   resolves `native-windows` for `mingwX64`.
