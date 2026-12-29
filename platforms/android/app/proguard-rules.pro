# Solar — ProGuard / R8 rules.

# NOTE: release builds currently set isMinifyEnabled = false and isShrinkResources = false
# (app/build.gradle.kts), so R8 does NOT run and none of these rules are applied today.
# They are kept here so a future minified build cannot break CameraX the classic way:
#  - CameraX's CameraXConfig fallback reads the
#    `androidx.camera.core.impl.MetadataHolderService.DEFAULT_CONFIG_PROVIDER` meta-data string
#    and instantiates `androidx.camera.camera2.Camera2Config$DefaultProvider` via Class.forName
#    (reflection) — R8 would rename/strip it without a keep rule;
#  - CameraX also loads its Camera2 implementation and PreviewView through indirection.
# v2.7.3 additionally configures CameraX explicitly (DarlexApp implements CameraXConfig.Provider
# and CameraEngineConfig calls ProcessCameraProvider.configureInstance(Camera2Config.defaultConfig())),
# so the reflection path is no longer required — these rules remain as belt and braces.

-keep class androidx.camera.core.impl.MetadataHolderService { *; }
-keep class androidx.camera.camera2.Camera2Config { *; }
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keepclasseswithmembers class * implements androidx.camera.core.CameraXConfig$Provider {
    <init>();
}
-keep class * implements androidx.camera.core.CameraXConfig$Provider { *; }

-keep class androidx.camera.core.CameraX { *; }
-keep class androidx.camera.core.CameraXConfig { *; }
-keep class androidx.camera.core.CameraSelector { *; }
-keep class androidx.camera.core.Preview { *; }
-keep class androidx.camera.core.ImageCapture { *; }
-keep class androidx.camera.core.CameraInfo { *; }
-keep class androidx.camera.lifecycle.ProcessCameraProvider { *; }
-keep class androidx.camera.view.PreviewView { *; }
-keep class androidx.camera.camera2.** { *; }
-keep class androidx.camera.core.** { *; }
-keep class androidx.camera.lifecycle.** { *; }
-keep class androidx.camera.view.** { *; }
-dontwarn androidx.camera.**
