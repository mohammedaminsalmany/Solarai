# Solar for Windows, macOS & Linux 6.1.0

Native cross-platform desktop suite written in **C# / .NET 8** with **Avalonia UI 11.3.24** and **SkiaSharp**. One codebase builds Solar for Windows (Win32/DWM frame, WebView2), macOS and Linux.

## Layout

```
src/Solar.Core/       # shared engines and data — AI, search, news catalog, weather, markets, vision, installer payload
src/Solar.Desktop/    # the app: Avalonia views, controls, themes, assets (fonts, character poses, icon)
src/Solar.Setup/      # native installer UI (Windows setup; embeds the packaged app payload)
src/Solar.Shots/      # screenshot / demo-data helper used to capture the UI
src/Solar.Probe/      # AI route probe utility
tests/Solar.Tests/    # xUnit + Avalonia.Headless test suite
Directory.Build.props # shared build properties
```

## Build

Requirements: .NET 8 SDK. Restore pulls Avalonia, SkiaSharp, Microsoft.Web.WebView2 and System.Speech from NuGet.

```bash
dotnet build src/Solar.Desktop/Solar.Desktop.csproj -c Release
dotnet test  tests/Solar.Tests/Solar.Tests.csproj -c Release

# self-contained single-file publish (example: Windows x64)
dotnet publish src/Solar.Desktop/Solar.Desktop.csproj -c Release -r win-x64 --self-contained true \
  -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true

# macOS / Linux use the same project with -r osx-arm64 | osx-x64 | linux-x64
```

`src/Solar.Setup/Solar.Setup.csproj` embeds `payload.zip` when that file exists at build time; the packaging step creates it from the published `Solar.Desktop` output. Without it the Setup project still builds (installer payload simply omitted).

## Shipped binaries

| Platform | Artifact (GitHub Releases) |
|---|---|
| Windows 6.1.0 | `Solar-Setup-6.1.0.exe` |
| macOS 6.0.0 (arm64 / x64) | `Solar-6.0.0-macOS-arm64.dmg`, `Solar-6.0.0-macOS-x64.dmg` |
| Linux 6.0.0 (x64) | `Solar-6.0.0-linux-x64.deb`, `Solar-6.0.0-linux-x64.tar.gz`, `Solar-6.0.0-linux-x64.AppImage` |
