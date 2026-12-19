// Wear-OS-Begleit-App: ein eigenstaendiges APK, das auf der Uhr aufzeichnet
// (Health Services) und ueber die Data-Layer-APIs mit `:app` spricht. Aus dem
// Mess-Spike hervorgegangen, der auf echter Hardware klaeren sollte, was die
// Galaxy Watch Ultra unter Wear OS 5 tatsaechlich liefert — siehe
// docs/wear-spike.md fuer die urspruengliche Fragestellung und den
// Geraetetest-Ablauf, der unveraendert gilt.
//
// Wie `:app` ohne `org.jetbrains.kotlin.android`: AGP 9 bringt die
// Kotlin-Unterstuetzung (inkl. Compose-Compiler) selbst mit und lehnt das
// alte Plugin aktiv ab.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Signier-Logik woertlich aus `app/build.gradle.kts` uebernommen — und das ist
// keine Bequemlichkeit, sondern Voraussetzung:
//
// Uhr-App und Telefon-App duerfen nur dann ueber den Data Layer miteinander
// reden, wenn sie denselben Paketnamen UND dieselbe Signatur tragen. Sobald
// aus diesem Spike eine echte Begleit-App wird, muessen `:app` und `:wear`
// also aus demselben Keystore kommen. Wer hier einen zweiten Schluessel
// einfuehrt, merkt den Fehler erst auf dem Geraet — die Kopplung schlaegt
// dann kommentarlos fehl.
//
// Bewusst dupliziert statt in ein Convention-Plugin gehoben: Fuer einen
// Prototyp waere ein `buildSrc`/`build-logic`-Verzeichnis mehr Bauwerk als
// Nutzen. Wenn `:wear` bleibt, gehoert dieser Block als Erstes dorthin.
val releaseKeystorePath: String? = System.getenv("RELEASE_KEYSTORE_PATH")
val releaseKeystorePassword: String? = System.getenv("RELEASE_KEYSTORE_PASSWORD")
val releaseKeystore = releaseKeystorePath
    ?.takeIf { it.isNotBlank() && !releaseKeystorePassword.isNullOrBlank() }
    ?.let { rootProject.file(it) }
    ?.takeIf { it.isFile }

android {
    namespace = "de.trailscape.wear"
    compileSdk = 36

    defaultConfig {
        // EXAKT dieselbe applicationId wie `:app` — siehe Kommentar zur
        // Signierung oben. Paketname und Signatur zusammen sind Googles
        // Bedingung dafuer, dass eine Wear-App als Begleiter einer
        // Telefon-App gilt; ein `.wear`-Suffix waere bequem, wuerde die
        // spaetere Data-Layer-Kommunikation aber unmoeglich machen.
        //
        // Ein Konflikt entsteht daraus nicht: Uhr und Telefon sind
        // verschiedene Geraete, dieselbe applicationId kann auf beiden
        // gleichzeitig installiert sein.
        applicationId = "de.robinrehbein.trailscape"
        // Wear OS 5 auf der Galaxy Watch Ultra ist API 34; minSdk 30 deckt
        // zusaetzlich Wear OS 3 ab, ohne dass am Code etwas anders waere.
        minSdk = 30
        targetSdk = 36

        // Ein Play-Konto kennt pro applicationId genau EINEN versionCode je
        // Artefakt-Reihe. Weil Uhr und Telefon hier denselben Paketnamen
        // teilen, muessen sich ihre versionCodes zwingend unterscheiden —
        // sonst gilt das eine APK als Neuauflage des anderen und der Store
        // (bzw. `adb install`) lehnt die Installation ab.
        //
        // Deshalb derselbe Ausdruck wie in `:app` plus 1_000_000: Der Abstand
        // ist so gross, dass die Lauf-Nummern der CI ihn auf absehbare Zeit
        // nicht einholen, und man einem versionCode auf einen Blick ansieht,
        // von welchem Modul er stammt (2xxx = Telefon, 1002xxx = Uhr).
        val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        versionCode = (runNumber ?: 1) + 2000 + 1_000_000
        versionName = if (runNumber != null) "2.0.$runNumber" else "2.0.0-dev"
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
            // Weiterhin NICHT verkleinert — das ist jetzt technische Schuld,
            // kein bewusster Spike-Vorteil mehr: Health Services, Play
            // Services Wearable und kotlinx-serialization brauchen eigene
            // Keep-Regeln, und ohne Geraetetest gegen ein R8-minimiertes APK
            // waere das reines Raten. Bleibt offen fuer die naechste
            // Iteration, sobald wieder eine Watch Ultra zum Testen da ist.
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (releaseKeystore != null) {
                signingConfigs.getByName("release")
            } else {
                logger.warn(
                    "Trailscape (:wear): RELEASE_KEYSTORE_PATH/RELEASE_KEYSTORE_PASSWORD nicht " +
                        "gesetzt — APK wird mit dem Debug-Schluessel signiert. Fuer den " +
                        "Geraetetest reicht das; fuer die Data-Layer-Kopplung mit " +
                        ":app nicht, die verlangt denselben Schluessel in beiden Modulen.",
                )
                signingConfigs.getByName("debug")
            }
        }
    }

    // Nur Deutsch und Englisch aus den Bibliotheken mitnehmen: Die Uhr loest
    // ihre Sprache ohnehin auf de/en auf (siehe docs/i18n.md), fremdsprachige
    // Ressourcen der AndroidX-/Material-Bibliotheken waeren nur Ballast und
    // fuehrten auf einem franzoesischen Geraet zu Mischtexten in Systemdialogen.
    androidResources {
        localeFilters += setOf("de", "en")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    // Frage 4 des Spikes: Laeuft `:core` unveraendert auf der Uhr? `:core` ist
    // reines Kotlin/JVM ohne Android-Bezug, es SOLLTE also gehen — aber genau
    // das ist die Behauptung, die der Spike pruefen soll. Die Oberflaeche
    // rechnet die Distanz zusaetzlich mit `computeStats()` und stellt sie
    // neben die von Health Services gemeldete.
    implementation(project(":core"))

    // Health Services ist der EINZIGE unterstuetzte Weg an Standort und
    // Herzfrequenz einer Wear-Uhr waehrend eines Trainings; der Fused
    // Location Provider ist auf der Uhr weder sparsam noch zuverlaessig.
    //
    // Bewusst 1.0.0 (stabil) und nicht 1.1.0: Letztere haengt seit Monaten im
    // RC fest. 1.0.0 bringt die Coroutine-Erweiterungen bereits mit
    // (`ExerciseClientExtension.kt`: getCapabilities(), prepareExercise(),
    // startExercise(), …), deshalb ist KEIN kotlinx-coroutines-guava noetig —
    // die ListenableFuture-Rueckgaben der `…Async`-Methoden werden nirgends
    // von Hand ueberbrueckt.
    implementation("androidx.health:health-services-client:1.0.0")

    // Compose-BOM des Projekts fuer die plattformneutralen
    // `androidx.compose.*`-Artefakte (runtime, ui, foundation). Die
    // `androidx.wear.compose.*`-Artefakte stehen NICHT in dieser BOM und
    // tragen ihre eigene Versionsreihe (unten, 1.6.2).
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")

    // Compose fuer Wear OS. Diese Bibliotheken ersetzen `material3` der
    // Telefon-Seite vollstaendig — Mischen von `androidx.wear.compose.material3`
    // und `androidx.compose.material3` fuehrt laut Google zu unvorhersehbarem
    // Verhalten (doppelte Themes, falsch dimensionierte Komponenten). Im
    // gesamten `:wear`-Quelltext gibt es deshalb keinen einzigen Import aus
    // `androidx.compose.material3`.
    implementation("androidx.wear.compose:compose-material3:1.6.2")
    implementation("androidx.wear.compose:compose-foundation:1.6.2")

    // Symbole (Start/Pause/Beenden) sind reine `ImageVector`-Daten und damit
    // plattformneutral — Wear Compose Material3 bringt kein eigenes Icon-Set
    // mit. `-core` deckt nur die haeufigsten paar Dutzend Icons ab und
    // enthaelt weder `Pause` noch `Stop`; `:app` steht vor demselben Grund
    // schon auf `-extended`.
    implementation("androidx.compose.material:material-icons-extended")

    // Data-Layer-APIs (MessageClient/CapabilityClient) fuer den Austausch mit
    // dem Telefon — der eigentliche Grund, warum aus dem Spike eine
    // Begleit-App wird. `kotlinx-coroutines-play-services` liefert die
    // `Task<T>.await()`-Bruecke fuer `PhoneLink`, dieselbe Coroutines-Version
    // wie `kotlinx-coroutines-android` oben.
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")

    // Ongoing Activity: der Wear-Aufsatz auf die Vordergrund-Notification, der
    // die laufende Aufzeichnung auf dem Zifferblatt und im App-Starter sichtbar
    // haelt. Reine Jetpack-API — es gibt KEINE Berechtigung "ONGOING_ACTIVITY";
    // was es braucht, haengt an der Notification (POST_NOTIFICATIONS).
    implementation("androidx.wear:wear-ongoing:1.1.0")
    implementation("androidx.wear:wear:1.4.0")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // `:core` deklariert kotlinx-serialization-json nur als `implementation`,
    // es ist hier also nicht transitiv sichtbar. Das Spike-Journal baut seine
    // Zeilen mit `buildJsonObject` — gleiche Version wie in `:core` und `:app`,
    // damit kein zweiter Serialisierungs-Stack entsteht.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Kachel (Tile) und Komplikation: Serie und Wochenziel auf einen Blick
    // (siehe docs/wear-motivation.md, Option b). Die Kachel nutzt den
    // Kotlin-Dienst `Material3TileService` samt Material3-Bausteinen von
    // ProtoLayout; `protolayout` und `-expression` sind dessen Grundlage
    // und stehen der Klarheit halber mit derselben Version daneben.
    implementation("androidx.wear.tiles:tiles:1.6.2")
    implementation("androidx.wear.protolayout:protolayout:1.4.2")
    implementation("androidx.wear.protolayout:protolayout-expression:1.4.2")
    implementation("androidx.wear.protolayout:protolayout-material3:1.4.2")
    // Komplikationen: `SuspendingComplicationDataSourceService` und die
    // Datentypen (ShortText, RangedValue, LongText).
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.3.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
