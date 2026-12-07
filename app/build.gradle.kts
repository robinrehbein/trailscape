// AGP 9 bringt Kotlin-Unterstuetzung (inkl. Compose-Compiler) selbst mit; das
// frueher noetige Plugin `org.jetbrains.kotlin.android` wird von AGP 9 aktiv
// abgelehnt.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release-Signierung ausschliesslich aus der Umgebung: Der Schluessel gehoert
// nicht ins Repository. Fehlen die Variablen (lokale Builds, Forks, PR-Builds
// ohne Secret-Zugriff), faellt der Build bewusst auf den Debug-Schluessel
// zurueck — so bleibt die Pipeline gruen, das APK ist dann aber nicht fuer
// Updates der offiziellen Installation geeignet.
val releaseKeystorePath: String? = System.getenv("RELEASE_KEYSTORE_PATH")
val releaseKeystorePassword: String? = System.getenv("RELEASE_KEYSTORE_PASSWORD")
val releaseKeystore = releaseKeystorePath
    ?.takeIf { it.isNotBlank() && !releaseKeystorePassword.isNullOrBlank() }
    ?.let { rootProject.file(it) }
    ?.takeIf { it.isFile }

// ---------------------------------------------------------------------------
// BRouter-Beipack: Merkmalstabelle und Routing-Profile fuer die Berechnung auf
// dem Geraet
// ---------------------------------------------------------------------------
//
// Beides kommt aus dem auf v1.7.10 gepinnten Submodul `third_party/brouter`
// und wird beim Bauen in die Assets kopiert — dieselbe Haltung wie im Modul
// `:brouter`, dessen `sourceSets` direkt in das Submodul zeigen: **eine**
// Wahrheit, der Upstream-Commit.
//
// Vorher lag `lookups.dat` als eingecheckte Kopie unter `src/main/assets/`.
// Sie war zwar byte-identisch, aber niemand haette es gemerkt, wenn ein
// Submodul-Update sie veraendert haette — und eine Merkmalstabelle, die nicht
// zur Engine passt, ist genau die Sorte Fehler, die erst auf dem Geraet
// auffliegt. Jetzt kann sie per Konstruktion nicht auseinanderlaufen.
//
// Welche Profile gebraucht werden, entscheidet `:core`
// (`offlineBrouterProfile`); ein `:core`-Test prueft, dass jeder dort genannte
// Name im Submodul wirklich existiert. **Wer dort einen Fahrmodus ergaenzt,
// traegt den Dateinamen auch hier ein** — vergisst er es, faellt dieser Modus
// still auf den Server zurueck, statt den Bau zu brechen (siehe das
// `runCatching` in `routing/OfflineFirstPlanner.kt`).
//
// `gravel.brf` steht bewusst NICHT in dieser Liste: Es liegt seit der
// Server-Zeit als `GRAVEL_BRF` in `:core` (von dort wird es auch auf
// brouter.de hochgeladen) und wird von `data/OfflineRoutingFiles.kt` aus
// dieser einen Konstante herausgeschrieben.
val brouterProfilesDir = rootProject.file("third_party/brouter/misc/profiles2")
val brouterAssetNames = listOf("lookups.dat", "trekking.brf", "fastbike.brf", "shortest.brf")

// Ein Klon ohne `--recurse-submodules` haette hier nichts. Die App liesse sich
// dann bauen und braeche erst beim ersten Offline-Routing ab — genau wie in
// `:brouter` deshalb frueh und mit dem noetigen Befehl abbrechen.
require(brouterAssetNames.all { File(brouterProfilesDir, it).isFile }) {
    "Das BRouter-Submodul fehlt oder ist unvollstaendig. Einmalig nachholen mit:\n" +
        "    git submodule update --init third_party/brouter"
}

/**
 * Kopiert das Beipack in ein Unterverzeichnis `brouter/` der Assets.
 *
 * Eine eigene Task-Klasse statt eines schlichten `Copy`, weil AGP 9 generierte
 * Quellverzeichnisse nur noch ueber die Variant-API annimmt
 * (`addGeneratedSourceDirectory`) — und die verlangt eine Task mit einer
 * `DirectoryProperty` als Ausgabe. Der Gewinn: Die Abhaengigkeit zum
 * Zusammenfuehren der Assets traegt Gradle selbst ein, statt dass sie per
 * `dependsOn` auf einen geratenen Task-Namen haengt.
 */
abstract class StageBrouterAssets : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val sourceFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun stage() {
        val target = outputDir.get().dir("brouter").asFile
        target.deleteRecursively()
        target.mkdirs()
        sourceFiles.forEach { file -> file.copyTo(File(target, file.name), overwrite = true) }
    }
}

androidComponents {
    onVariants { variant ->
        // Je Variante eine eigene Task: `addGeneratedSourceDirectory` nimmt
        // eine Task-Ausgabe genau einmal entgegen.
        val stage = tasks.register<StageBrouterAssets>(
            "stage${variant.name.replaceFirstChar { it.uppercase() }}BrouterAssets",
        ) {
            description =
                "Kopiert lookups.dat und die Offline-Routing-Profile aus dem BRouter-Submodul."
            sourceFiles.from(brouterAssetNames.map { File(brouterProfilesDir, it) })
        }
        variant.sources.assets?.addGeneratedSourceDirectory(stage, StageBrouterAssets::outputDir)
    }
}

android {
    namespace = "de.trailscape.app"
    compileSdk = 36

    defaultConfig {
        // Neue Play-App. Die alte GitHub-Installation mit
        // io.github.robinrehbein.trailscape bleibt als separates Paket
        // installierbar; Daten werden per Backup exportiert und importiert.
        applicationId = "de.robinrehbein.trailscape"
        minSdk = 26
        targetSdk = 36
        // Offset 2000, damit der Zaehler sicher ueber allen bisher von der
        // Flutter-Pipeline vergebenen versionCodes liegt.
        //
        // Dieselbe Lauf-Nummer steckt im Namen: Die CI legt zu jedem
        // main-Push ein Release `v2.0.<GITHUB_RUN_NUMBER>` an (siehe
        // .github/workflows/build.yml), und der In-App-Update-Check rechnet
        // aus dem versionCode die Lauf-Nummer zurueck
        // (`update/UpdateLogic.kt`, Offset unten gespiegelt als
        // VERSION_CODE_OFFSET). Anzeige, Tag und Code muessen deshalb
        // zusammenpassen — ein fest verdrahtetes "2.0.0" wuerde in der App
        // eine andere Version zeigen als das Release, aus dem sie stammt.
        //
        // Lokale Builds haben keine Lauf-Nummer und heissen darum
        // "2.0.0-dev": unverwechselbar und, weil die Nummer daraus nicht als
        // Tag existiert, ohne Anspruch auf einen Platz im Update-Kanal.
        val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        versionCode = (runNumber ?: 1) + 2000
        versionName = if (runNumber != null) "2.0.$runNumber" else "2.0.0-dev"

        // Strava-Upload (optional, siehe app/.../strava/): Zugangsdaten der
        // Strava-API-App kommen ausschliesslich aus der Umgebung
        // (STRAVA_CLIENT_ID/STRAVA_CLIENT_SECRET, in der CI nur bei push auf
        // main) oder aus `strava.clientId`/`strava.clientSecret` in
        // ~/.gradle/gradle.properties — **nie** aus dem Repository. Fehlt
        // eines davon, sind beide Felder leer: Die Funktion ist dann
        // unsichtbar, das Rueckruf-Schema nicht registriert, und Build und CI
        // bleiben gruen.
        //
        // Bewusst in Kauf genommen: Ein in die APK gebautes client_secret ist
        // mit apktool/strings auslesbar. Wer es hat, kann sich gegenueber
        // Strava als Trailscape ausgeben (App-Ratenlimit), aber kein fremdes
        // Konto uebernehmen — dafuer braucht es weiter die Zustimmung im
        // Browser. Die haertere Alternative (Token-Tausch ueber einen eigenen
        // Endpunkt, der das Secret haelt) steht in docs/TODO.md.
        //
        // `providers.*` statt System.getenv: Die configuration-cache ist an,
        // und nur so bemerkt sie eine geaenderte Variable.
        fun stravaValue(property: String, env: String): String =
            providers.gradleProperty(property)
                .orElse(providers.environmentVariable(env))
                .getOrElse("")
                .trim()
        val stravaId = stravaValue("strava.clientId", "STRAVA_CLIENT_ID")
        val stravaSecret = stravaValue("strava.clientSecret", "STRAVA_CLIENT_SECRET")
        val stravaEnabled = stravaId.isNotEmpty() && stravaSecret.isNotEmpty()
        fun asJavaString(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        buildConfigField("String", "STRAVA_CLIENT_ID", asJavaString(if (stravaEnabled) stravaId else ""))
        buildConfigField("String", "STRAVA_CLIENT_SECRET", asJavaString(if (stravaEnabled) stravaSecret else ""))
        manifestPlaceholders["stravaEnabled"] = stravaEnabled.toString()
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseKeystorePassword
                keyAlias = "trailscape"
                keyPassword = releaseKeystorePassword
            }
        }
    }

    buildTypes {
        release {
            // R8 in der Voll-Optimierung: entfernt ungenutzten Code (vor allem
            // die grossen Bibliotheken MapLibre und Health Connect, von denen
            // die App jeweils nur einen Ausschnitt
            // benutzt) und danach die Ressourcen, auf die kein Code mehr
            // zeigt. Die noetigen Ausnahmen stehen in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (releaseKeystore != null) {
                signingConfigs.getByName("release")
            } else {
                logger.warn(
                    "Trailscape: RELEASE_KEYSTORE_PATH/RELEASE_KEYSTORE_PASSWORD nicht gesetzt " +
                        "— Release-APK wird mit dem Debug-Schluessel signiert und ist NICHT " +
                        "als Update fuer die verteilte App installierbar.",
                )
                signingConfigs.getByName("debug")
            }
        }
    }

    // Nur Deutsch und Englisch aus den Bibliotheken mitnehmen: Die App loest
    // ihre Sprache ohnehin auf de/en auf (siehe docs/i18n.md), fremdsprachige
    // Ressourcen der AndroidX-/Material-Bibliotheken waeren nur Ballast und
    // fuehrten auf einem franzoesischen Geraet zu Mischtexten in Systemdialogen.
    androidResources {
        localeFilters += setOf("de", "en")
        ignoreAssetsPattern = "!.svn:!.git:!.gitignore:!.ds_store:!*.scc:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // Fuer die Strava-Zugangsdaten aus der Umgebung (siehe defaultConfig).
        buildConfig = true
    }

    // Robolectric (nur Screenshot-Tests) braucht die gemergten Ressourcen.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core"))

    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Voller Icon-Satz statt nur material-icons-core: Die Kern-Auswahl deckte
    // Symbole wie "Route", "MyLocation" oder "DownloadForOffline" nicht ab,
    // was zu zweckentfremdeten bzw. selbst auf Canvas gezeichneten Icons
    // fuehrte. Seit Phase 6 ist R8 in der Voll-Optimierung aktiv (siehe
    // `isMinifyEnabled` oben) und entfernt aus dem Vektor-Berg alles, was
    // keine `Icons.Filled.X`-Referenz im Code erreicht — der Zuwachs im
    // fertigen APK bleibt dadurch im niedrigen dreistelligen KB-Bereich,
    // waehrend die Screens durchgehend passende Symbole bekommen.
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    // collectAsStateWithLifecycle() — die Screens lesen die StateFlows des
    // AppViewModel lebenszyklusbewusst, damit im Hintergrund nichts sammelt.
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.navigation:navigation-compose:2.9.8")

    // Geplante Hintergrundarbeit fuer die lokalen Erinnerungen
    // (`reminder/ReminderScheduler.kt`) — bis dahin hatte die App gar keine.
    // WorkManager statt `AlarmManager`: Es ueberlebt Neustart und
    // Prozess-Tod von sich aus (eigene Datenbank plus BOOT_COMPLETED-Empfaenger
    // in der Bibliothek) und braucht keine Berechtigung fuer exakte Alarme —
    // die Erinnerungen duerfen ein paar Minuten spaeter kommen. Die
    // `-ktx`-Variante wegen `PeriodicWorkRequestBuilder<T>()` und
    // `CoroutineWorker`. 2.11.2 ist die neueste stabile Version (2.12.x steht
    // erst im RC) und loest gegen AGP 9.0.1 / compileSdk 36 konfliktfrei auf.
    implementation("androidx.work:work-runtime-ktx:2.11.2")

    // Startbildschirm-Widget (`widget/`): Serie und Wochenziel auf einen
    // Blick. Glance statt handgeschriebener RemoteViews, weil es dieselbe
    // Kotlin-Schreibweise (Composables, Farb-Provider fuer hell/dunkel,
    // `SizeMode.Responsive` fuer die Groessenstufen) bietet und die
    // RemoteViews-Details versteckt. Bewusst NUR `glance-appwidget`, nicht
    // `glance-material3`: Die Farben kommen direkt aus `ui/theme/Color.kt`
    // (siehe `widget/TrailscapeWidget.kt`), ein Material-3-Schema kaeme als
    // zweite Wahrheit daneben. 1.2.0 ist die neueste stabile Version (1.3.x
    // steht erst in der Alpha) und loest gegen die Compose-BOM 2026.06.01 /
    // AGP 9.0.1 / compileSdk 36 konfliktfrei auf. Das Widget braucht kein
    // Netz und keine Berechtigung — alles liest aus den lokalen Touren.
    implementation("androidx.glance:glance-appwidget:1.2.0")

    // Kartendarstellung (Vektor-/Rasterkacheln, OpenGL). Bewusst die 11.x-Reihe:
    // Sie ist die letzte Serie mit der etablierten `org.maplibre.android.*`-API,
    // auf der die gesamte oeffentliche Dokumentation beruht — 12.x/13.x bringen
    // Umbauten an Style-/Annotation-APIs, die nur Risiko ohne Nutzen brachten.
    // 11.13.5 ist die neueste stabile 11er-Version und loest
    // gegen AGP 9.0.1 / compileSdk 36 konfliktfrei auf.
    implementation("org.maplibre.gl:android-sdk:11.13.5")

    // :core deklariert kotlinx-serialization-json nur als `implementation`
    // (bewusst, siehe core/build.gradle.kts-Kommentar), es ist also nicht
    // transitiv fuer :app sichtbar. RideStorage.kt braucht aber Json/JsonObject
    // direkt (zum Parsen bzw. Serialisieren von Ride.toJson()/fromJson()) —
    // deshalb hier explizit in derselben Version wie in :core, ohne das
    // `:core`-Build-Skript anzufassen.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Dispatchers.IO/Main fuer die kommenden ViewModels und den
    // Recording-Service; `:core` selbst bleibt bewusst frei von Coroutines.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // Implementierung von de.trailscape.core.HttpClient (siehe
    // data/OkHttpClientAdapter.kt). Bewusst die letzte 4.x-Version, nicht die
    // aktuellere 5.x-Reihe: 5.x aendert u. a. die Default-Dispatcher-/
    // Coroutine-Integration und ist fuer die schmale synchrone Nutzung hier
    // (ein Call pro HttpClient.execute) nicht noetig.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Health Connect: bewusst die stabile 1.1.0-Reihe, nicht die 1.2.0-alpha.
    // Version 1.x der App war nur deshalb an die Alpha gebunden, weil das
    // damals benutzte Plugin es so verlangte — diese Fesselung gibt es nicht
    // mehr, und Produktivcode soll nicht auf Vorab-APIs sitzen. 1.1.0 loest
    // gegen compileSdk 36 / AGP 9.0.1 konfliktfrei auf.
    implementation("androidx.health.connect:connect-client:1.1.0")

    // Kein Standortdienst als Abhaengigkeit: Aufzeichnung (record/) und
    // Karten-Screen (ui/map/) sitzen direkt auf Androids
    // `android.location.LocationManager`. Bis dahin hing hier
    // `com.google.android.gms:play-services-location`, das proprietaer ist und
    // unter Googles SDK-Lizenz steht — in einer Anwendung unter GPL-3.0 ein
    // echter Lizenzkonflikt. Der Ausbau kostet keine Bibliothek als Ersatz;
    // was er kostet, steht als Begruendung an
    // `RecordingService.requestUpdates`. MapLibre bringt seinen eigenen
    // Standortpunkt schon immer ohne Google-Dienste durch (siehe
    // `MapController.setLocationEnabled`).
    //
    // Die frueher noetige Anhebung auf androidx.fragment 1.8.6 ist damit
    // ebenfalls weg: Sie stand nur da, weil play-services-base transitiv
    // fragment 1.1.0 hereinzog und lintVitalRelease daran mit
    // InvalidFragmentVersionForActivityResult anschlug. Die kleinste jetzt
    // noch im Klassenpfad landende Version kommt von MapLibre (1.8.2) und
    // liegt weit ueber der Schwelle dieser Regel.

    // Handy-Bruecke zur Uhr (Wear-OS-Datenschicht: MessageClient/CapabilityClient,
    // siehe `wear/WearBridge.kt`). BEWUSSTE AUSNAHME vom Grundsatz oben "keine
    // proprietaeren Abhaengigkeiten" (siehe README, Abschnitt "Lizenz"): Anders
    // als beim Standort (LocationManager als freie Alternative) gibt es fuer den
    // Nachrichtenaustausch zwischen einer Telefon- und einer Wear-OS-3+-App
    // KEINEN Weg ohne Google Play Services — die Data-Layer-API ist der einzige
    // Transport. Diese eine Abhaengigkeit gehoert vor dem naechsten Release in
    // OpenSourceNotices.kt und die README-Lizenzuebersicht nachgetragen.
    implementation("com.google.android.gms:play-services-wearable:19.0.0")

    // Indoor-Training (docs/indoor.md): die 3D-Welt wird nativ mit Googles
    // Filament gezeichnet (Apache-2.0) — keine WebView. Zwei Artefakte in
    // derselben Version: die Engine (samt `UiHelper`) und `gltfio` (laedt die
    // zur Laufzeit erzeugten GLB-Kacheln mit dem mitgelieferten
    // UbershaderProvider; eigene .filamat-Materialien gibt es bewusst nicht,
    // weil `matc` hier nicht baubar ist; `Gltfio.init()` laedt auch die
    // Engine). `filament-utils` braucht die Darstellung nicht und ist bei der
    // Integration entfallen (je ABI rund 1,4 MB weniger, docs/indoor/render.md).
    // 1.75.1 ist die neueste Version, die gegen
    // compileSdk 36 / AGP 9.0.1 baut: Ab 1.76.0 verlangen die AARs
    // compileSdk 37 (aar-metadata `minCompileSdk=37`; neueste Version auf
    // Maven Central ist 1.81.0, Stand 23.11.2026) — ein Anheben waere ein
    // eigener Schritt samt AGP-Update. Verwendet wird das ausschliesslich unter
    // `app/.../indoor/render/`; R8-Regeln dazu stehen in proguard-rules.pro
    // (Besitzer: Slice indoor-render).
    //
    // Kosten: Filament bringt je ABI native Bibliotheken von rund 10 MB mit
    // (arm64-v8a, armeabi-v7a, x86, x86_64). Ob das APK auf arm64 beschraenkt
    // wird, ist eine offene Entscheidung des Gruenders (docs/indoor.md §11).
    implementation("com.google.android.filament:filament-android:1.75.1")
    implementation("com.google.android.filament:gltfio-android:1.75.1")

    // Eingebettete Godot-4-Game-Engine (MIT-Lizenz) fuer die 3D-Indoor-Welt:
    // laedt bestehende glTF-2.0/GLB-Kacheln zur Laufzeit (GLTFDocument) und
    // liefert Label3D-Namensschilder, GPUParticles3D (Windschatten/Konfetti/Regen),
    // volumetrischen Dunst und sanfte Animationen im Zwift-Stil.
    implementation("org.godotengine:godot:4.4.1.stable")

    debugImplementation("androidx.compose.ui:ui-tooling")

    // Nur Test-Klassenpfad, kein Bestandteil des APK. Die normalen Unit-Tests
    // von `:app` pruefen ausschliesslich Klassen ohne Android-Imports. Version
    // identisch zum Kotlin-Plugin im Root-Build, damit kein zweiter
    // Kotlin-Stack entsteht.
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5:2.3.20")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
    // Lokaler HTTP-Server fuer die Tests des Geo-Abrufs (Indoor-Weltbau);
    // Version identisch zu okhttp oben.
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")

    // Screenshot-Tests der Oberflaeche (Robolectric + Roborazzi): rendern die
    // Compose-Screens auf der JVM zu PNGs, ohne Emulator — die einzige
    // Moeglichkeit, Layout und Typografie ohne Geraet pixelgenau zu pruefen.
    // Robolectric braucht JUnit 4; die Vintage-Engine laesst es neben JUnit 5
    // laufen. Im normalen Testlauf sind diese Tests uebersprungen, sie laufen
    // nur mit `-Pscreenshots` (siehe unten und `ui/ScreenshotTest.kt`).
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine:5.11.4")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.75.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.75.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Robolectric laedt die Android-Laufzeit (`android-all-instrumented`) sonst bei
// jedem frischen Lauf zur Laufzeit von Maven Central; ein einziger
// Verbindungsabbruch dort endet im Testlauf als `AssertionError` in
// `MavenArtifactFetcher`. Darum loest Gradle die Jars selbst auf (dann liegen
// sie im Gradle-Cache, den `setup-java` mit `cache: gradle` in der CI
// mitnimmt) und Robolectric bekommt sie offline aus einem Verzeichnis.
//
// Die Koordinaten haengen an der Robolectric-Version (4.17) und an den SDK-
// Stufen der Tests (`@Config(sdk = ...)`: 35, ein Test nutzt 32). Wer
// Robolectric hebt oder eine andere Stufe verwendet, muss sie hier nachziehen;
// fehlt ein Jar, bricht der Test im Offline-Modus sofort und mit klarer
// Meldung ab, statt zu laden.
// Je SDK-Stufe eine eigene Configuration: Gradle wuerde zwei Versionen
// desselben Moduls in einer Configuration zu der neueren zusammenfuehren.
val robolectricAndroidAll = listOf(
    "robolectricAndroidAll32" to "org.robolectric:android-all-instrumented:12.1-robolectric-8229987-i7",
    "robolectricAndroidAll35" to "org.robolectric:android-all-instrumented:15-robolectric-13954326-i7",
).map { (name, coordinates) ->
    configurations.create(name) {
        isCanBeConsumed = false
        isCanBeResolved = true
        isTransitive = false
    }.also { dependencies.add(name, coordinates) }
}
val robolectricJarsDir = layout.buildDirectory.dir("robolectric-android-all")
val syncRobolectricJars by tasks.registering(Sync::class) {
    robolectricAndroidAll.forEach { from(it) }
    into(robolectricJarsDir)
}

// Gleiche Test-Engine wie in `:core` (siehe core/build.gradle.kts).
tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    maxHeapSize = "1536m"
    dependsOn(syncRobolectricJars)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricJarsDir.get().asFile.absolutePath)
    // Screenshots nur auf Wunsch:
    // `./gradlew :app:testDebugUnitTest -Pscreenshots --tests '*ScreenshotTest*'`
    // schreibt die PNGs nach app/build/outputs/roborazzi/.
    if (project.hasProperty("screenshots")) {
        systemProperty("trailscape.screenshots", "true")
        systemProperty("roborazzi.test.record", "true")
    }
}
