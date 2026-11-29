# R8-Regeln des Release-Builds (zusaetzlich zu proguard-android-optimize.txt).
#
# Grundhaltung: so wenig wie moeglich. Jede Zeile hier haelt Code am Leben,
# den R8 sonst entfernen wuerde — Regeln ohne nachgewiesenen Grund kosten
# APK-Groesse und verstecken echte Probleme. Was hier NICHT steht und warum:
#
#  * kotlinx-serialization: JSON entsteht fast ueberall von Hand ueber
#    JsonObject/JsonPrimitive (siehe core/.../JsonSupport.kt). Die eine
#    Ausnahme sind die @Serializable-DTOs des Runden-Caches in
#    core/.../RouteMatch.kt (gestreamtes Lesen und Schreiben). Deren
#    Serializer werden direkt referenziert, nicht per Reflexion gesucht, und
#    kotlinx-serialization bringt seine R8-Regeln selbst mit — eigene
#    -keep-Regeln sind deshalb weiterhin nicht noetig.
#  * MapLibre, OkHttp, Health Connect, WorkManager, Glance, Play Services Wearable:
#    alle liefern ihre notwendigen Regeln als consumer-rules in der AAR/JAR mit,
#    AGP bindet sie automatisch ein. Insbesondere haelt MapLibre selbst alles,
#    was ueber JNI angesprochen wird, am Leben.
#  * BLE / FTMS (BleSensorConnection, GattBleLink, BleScanner, IndoorScanner):
#    ueberschreiben ausschliesslich Android-SDK-Callbacks (`BluetoothGattCallback`,
#    `ScanCallback`); R8 laesst Methoden aus Plattform-Klassen unberuehrt.
#  * Gruppenfahrten (`core/.../room/`): kein AndroidX Room, sondern eigenes
#    WebSocket-/JSON-Protokoll ueber handgebautes `JsonObject`.
#  * de.trailscape.core / de.trailscape.app: gewoehnlicher Kotlin-Code, den R8
#    ueber die Aufrufkette vom Einstiegspunkt aus erreicht. Nicht Erreichtes
#    darf und soll verschwinden.
#  * MainActivity, TrailscapeApplication, RecordingService, WearListenerService,
#    TrailscapeWidgetReceiver, FileProvider: im Manifest genannt, AGP erzeugt
#    dafuer automatisch -keep-Regeln.

# Zeilennummern erhalten und die Quelldatei auf einen festen Platzhalter
# setzen. Ohne das sind Stacktraces aus dem Feld nicht mehr rueckuebersetzbar;
# die Zuordnung steht in build/outputs/mapping/release/mapping.txt, die der
# Build-Workflow als Artefakt sichert.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# BRouters Wegemodelle werden per Reflexion geladen.
#
# Ein Routing-Profil (`*.brf`) darf mit `---model:btools.router.KinematicModel`
# vorgeben, welches Kostenmodell die Engine benutzt;
# `RoutingContext.setModel` holt die Klasse dann ueber `Class.forName`. Fuer
# R8 sieht diese Klasse damit unbenutzt aus — sie wuerde entfernt, und die
# Engine braeche zur Laufzeit mit "Cannot create path-model" ab. Das
# mitgelieferte Gravel-Profil kommt zwar mit der Voreinstellung `StdModel`
# aus, aber die Profile sind Daten und koennen sich aendern, ohne dass
# jemandem einfaellt, hier nachzuziehen.
#
# Bewusst nur die drei Modellklassen und nicht `btools.**`: alles Uebrige
# erreicht R8 ueber die gewoehnliche Aufrufkette ab
# `de.trailscape.core.routeOffline` und darf, was nicht gebraucht wird,
# entfernen.
#
# Seit der Planungs-Screen ueber `de.trailscape.core.routeOfflineFirst` einen
# echten Aufrufer hat, zieht R8 die Rechenkette der Engine von selbst ins APK;
# die drei Regeln unten sind der Teil, den es nicht sehen kann.
-keep class btools.router.StdModel { <init>(); }
-keep class btools.router.KinematicModel { <init>(); }
-keep class btools.router.KinematicNoCostModel { <init>(); }

# Indoor-Darstellung: gltfio ruft die Methoden eines Java-MaterialProviders per JNI beim Namen
# auf (JavaMaterialProvider in AssetLoader.cpp: createMaterialInstance, getMaterial,
# getMaterials, needsDummyData, destroyMaterials). Nichts davon ruft Kotlin selbst — ohne
# diese Regel entfernt oder benennt R8 sie, und das Laden jeder Kachel scheitert.
-keep class de.trailscape.app.indoor.render.WorldMaterialProvider {
    public <methods>;
}

# Derselbe langsame Weg (JavaMaterialProvider) holt den nativen Zeiger der zurueckgegebenen
# Objekte per JNI beim Namen: `getNativeObject()` auf MaterialInstance (createMaterialInstance)
# und auf Material (getMaterial, getMaterials). Solange nur der UbershaderProvider im Spiel war,
# lief alles nativ und niemand brauchte diese Namen — R8 hat sie umbenannt (Release 2.0.516:
# Absturz beim Laden der ersten Kachel, sobald man „Fahren" tippt). Die Felder von
# MaterialKey haelt gltfio ueber seine eigenen Regeln.
-keepclassmembers class com.google.android.filament.MaterialInstance {
    long getNativeObject();
}
-keepclassmembers class com.google.android.filament.Material {
    long getNativeObject();
}

# `Renderer.getFrameInfoHistory()` fuellt die Felder von `Renderer$FrameInfo`
# nativ per JNI `GetFieldID` (`frameId`, `gpuFrameDuration` u. a.). In Filament
# 1.75.1 traegt die Klasse kein `@UsedByNative` — ohne diese Regel benennt
# oder entfernt R8 die Felder (Diagnose-GPU-Zeitmessung in `RenderBench`).
-keep class com.google.android.filament.Renderer$FrameInfo {
    <init>();
    <fields>;
}

# Godot 4 Android Library (`org.godotengine:godot:4.4.1.stable`):
# Die AAR liefert keine consumer-rules mit. `libgodot_android.so` greift per
# JNI auf Engine-, IO-, TTS-, Plugin- und RenderView-Klassen unter
# `org.godotengine.godot.**` zu; `FragmentManager` restauriert `GodotFragment`
# per Reflection ueber den parameterlosen Konstruktor; `MainActivity`
# implementiert `GodotHost`.
-keep class org.godotengine.godot.plugin.UsedByGodot { *; }
-keep class org.godotengine.godot.GodotFragment {
    public <init>();
}
-keep interface org.godotengine.godot.GodotHost { *; }
-keep class org.godotengine.godot.** { *; }
-dontwarn org.godotengine.godot.**

# `GodotPlugin.onRegisterPluginWithGodotNative()` sucht `@UsedByGodot`-Methoden
# zur Laufzeit per Java-Reflection (`getDeclaredMethods()` / `getAnnotation()`)
# und meldet ihre Namen und Typen an C++ fuer JNI-Aufrufe.
-keep class de.trailscape.app.indoor.godot.TrailscapeGodotPlugin {
    public <init>(org.godotengine.godot.Godot);
    public java.lang.String getPluginName();
    @org.godotengine.godot.plugin.UsedByGodot <methods>;
}
-keepclassmembers class * extends org.godotengine.godot.plugin.GodotPlugin {
    <init>(org.godotengine.godot.Godot);
    public java.lang.String getPluginName();
    @org.godotengine.godot.plugin.UsedByGodot <methods>;
}

# Bridge- und Persistenz-Enums: Ihre Namen gehen als Strings an GDScript
# (`world_controller.gd`), ins JSON oder in `rememberSaveable` und werden per
# `valueOf` / `.name` aufgeloest — vor Enum-Unboxing/Umbenennen durch R8 schuetzen.
-keep enum de.trailscape.core.indoor.world.RenderFailure { *; }
-keep enum de.trailscape.core.indoor.world.CameraMode { *; }
-keep enum de.trailscape.core.indoor.SurfaceKind { *; }
-keep enum de.trailscape.core.BikeType { *; }
-keep enum de.trailscape.core.ComponentKind { *; }
-keep enum de.trailscape.core.indoor.WorkoutCategory { *; }
-keep enum de.trailscape.core.indoor.ErgStepKind { *; }
-keep enum de.trailscape.app.ui.rides.RideKindFilter { *; }
