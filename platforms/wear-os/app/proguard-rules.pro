# Solar for Wear OS 1.0.0 — release builds stay unminified; keep rules are here for future R8 use.
-keep class app.solar.wear.SolarTileService { *; }
-keep class app.solar.wear.SolarComplicationService { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
