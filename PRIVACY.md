# Datenschutzerklärung — Trailscape

**Stand: 24. November 2026** · gilt für die Android-App Trailscape
(`de.robinrehbein.trailscape` über Google Play, `io.github.robinrehbein.trailscape`
als APK über die
[GitHub-Releases](https://github.com/robinrehbein/trailscape/releases) dieses
Projekts).

Diese Erklärung beschreibt die App so, wie sie tatsächlich gebaut ist. Jede
Aussage darin lässt sich am Quellcode nachprüfen — die Datei-, Klassen- und
Servernamen sind bewusst mit angegeben.

---

## Kurzfassung

- **Kein Konto, keine Registrierung, keine Anmeldung.** Trailscape kennt keine
  Nutzerkennung. Trailscape selbst kennt kein Konto; wer Strava verbindet,
  nutzt dafür sein eigenes Strava-Konto.
- **Kein Analytics, kein Tracking, keine Werbung, keine Werbe-ID, keine
  Crash-Telemetrie.** Es gibt kein SDK von Google Analytics, Firebase,
  Crashlytics, Sentry, Meta oder ähnlichem im Projekt.
- **Alle deine Daten liegen auf dem Gerät** — Touren als JSON-Dateien im
  privaten App-Verzeichnis, Einstellungen in den SharedPreferences. Es gibt
  keinen Trailscape-Server, auf dem etwas von dir liegt. Der Entwickler hat
  keinen Zugriff auf deine Daten.
- **Gesundheitsdaten werden nur gelesen**, aus Health Connect, und auf dem
  Gerät verarbeitet. Gesundheitswerte, die zu einer Tour gehören, können nur
  beim optionalen Sync an deinen eigenen Server gehen. Trailscape schreibt
  nichts nach Health Connect zurück.
- **Bluetooth-Sensoren** (Pulsgurt, Leistungsmesser, Trittfrequenzsensor)
  verbinden sich direkt und nur lokal; ihre Messwerte gehen nirgendwohin
  außer in deine Touren und – bei gekoppelter Uhr – als Live-Puls an deine
  Uhr (Wear-Datenverbindung, nur lokal); mit der Tour gehen sie beim
  optionalen Sync an deinen eigenen Server.
- **Anfragen ins Netz gehen an die Dienste, die eine konkrete Aktion braucht**
  (Kartenkacheln, Routing, Ortssuche, Kachel-Downloads, optional dein eigener
  Sync-Server, optional Strava — nur, nachdem du dein Strava-Konto verbunden
  hast — und, nur mit Schalter, der aktuelle Wind am Startpunkt einer
  Runde bzw. die Tagesvorhersage für den Wochen-Fahrplan bei Open-Meteo) — plus **zwei** Ausnahmen, beide bei
  GitHub: eine stille Update-Prüfung, höchstens einmal am Tag, abschaltbar unter *Mehr → Über* — nur bei
  der APK von GitHub, nicht bei Installation über Google Play —, und im
  Indoor-Bereich „Bekannte Strecken“ der Abruf der öffentlichen
  Streckenliste (höchstens einmal am Tag, nur mit Netz) samt kleiner
  Vorschaubilder (Zeile „github.com“ unten). Diese
  Dienste sehen dabei deine IP-Adresse — siehe unten, Abschnitt „Was das
  Gerät nach außen sendet".

---

## 1. Wer ist verantwortlich?

Trailscape ist ein privates Open-Source-Projekt von Robin Rehbein. Es gibt
keinen kommerziellen Betrieb, keine Auftragsverarbeiter und keinen
Server-Dienst hinter der App.

Kontakt für Datenschutzfragen und Fehlermeldungen:
<https://github.com/robinrehbein/trailscape/issues>

---

## 2. Was auf dem Gerät gespeichert wird

Alles hier Genannte liegt im **privaten Speicherbereich der App**. Andere Apps
können es nicht lesen; beim Deinstallieren verschwindet es vollständig.

| Was | Wo | Inhalt |
|---|---|---|
| Touren | `<filesDir>/rides/<id>.json` | Zeitpunkt, Name, GPS-Punkte (Position, Höhe, Zeit, ggf. Puls, Leistung, Trittfrequenz), berechnete Statistik |
| Laufende Aufzeichnung | `<filesDir>/recording/active.jsonl` | GPS-Punkte der gerade laufenden Tour, damit ein Absturz sie nicht verliert. Wird nach dem Speichern der Tour gelöscht |
| Trainingsprofil und -plan | SharedPreferences (`trailscape.*`) | Alter, Geschlecht, Gewicht, FTP/Schwellenwerte, Zielsetzung, Wochenplan |
| Vitalhistorie | SharedPreferences (`trailscape.vitals.v1`) | Tageswerte der letzten 400 Tage: Ruhepuls, HRV, Schlafstunden, VO₂max — lokal gehalten, weil Health Connect Daten nach 30 Tagen löscht und die Baselines längere Fenster brauchen (`core/…/VitalsHistory.kt`) |
| Gekoppelte Sensoren | SharedPreferences (`trailscape.ble.sensors`) | je Messwert Typ, Bluetooth-Adresse und Name des Sensors |
| Notizen, Anstrengung und Räder | SharedPreferences, eigene Datei `trailscape.gear_and_notes` | je Tour deine Notiz, die gefühlte Anstrengung (1–10) und das zugeordnete Rad; deine Räder mit Kilometerstand und Verschleißteilen. Vom Android-Backup ausgenommen, im manuellen Backup-Export enthalten |
| Spielstand | SharedPreferences, eigene Datei `trailscape.indoor.progression` | XP, verdiente und ausgegebene Drops, eingelöste Tages-Quests, absolvierte Strecken, gekaufte und ausgerüstete Shop-Teile; dazu eine zufällige Kennung dieses Geräts, nur um den Stand beim Backup-Import nicht doppelt zu zählen. Vom Android-Backup ausgenommen, im manuellen Backup-Export enthalten |
| Eigene Workouts | `<filesDir>/workouts/custom_workouts.json`, ältere in den SharedPreferences (`trailscape.indoor.workouts`) | Name, Beschreibung und Intervalle selbst erstellter oder importierter Workouts |
| Kartenstil-Auswahl | SharedPreferences (`trailscape.mapstyle`) | ID des gewählten Kachelstils |
| Sprachwahl | unter Android 13: SharedPreferences (`trailscape_locale`); ab Android 13 speichert das System die Wahl selbst | System, Deutsch oder Englisch — nur, wenn du unter *Mehr → Sprache* etwas gewählt hast |
| Teilen-Einstellung | SharedPreferences (`trailscape.share.hideEnds`) | Ja/Nein: Start und Ziel im Tour-Bild ausblenden |
| Wetter des Wochen-Fahrplans (optional) | SharedPreferences (`trailscape.weekplan.weather.v1`, `trailscape.weekplan.forecast.v1`) | der Schalter „Wetter für den Wochenplan“ und die zuletzt geholte Tagesvorhersage samt gerundetem Ort und Abrufzeit (höchstens 3 Stunden genutzt, danach beim nächsten Öffnen von *Heute* gelöscht — auch wenn die Karte dann nicht erscheint). Beim Ausschalten wird die gespeicherte Vorhersage sofort gelöscht |
| Strava-Zugang (optional) | SharedPreferences (`trailscape.strava.tokens`) | nur wenn du Strava verbunden hast: Access- und Refresh-Token, Ablaufzeit und dein Vorname aus dem Strava-Profil — **verschlüsselt** mit einem Schlüssel im Android Keystore, der das Gerät nicht verlässt (`app/…/strava/KeystoreStravaTokenStore.kt`) |
| Strava-Upload-Vermerke (optional) | SharedPreferences (`trailscape.strava.uploads`, `trailscape.strava.autoUpload`) | je hochgeladener Tour: Stand, Upload-ID, Aktivitäts-ID auf Strava und Zeitpunkt; dazu der Schalter für den Auto-Upload |
| Sync-Einstellungen (optional) | SharedPreferences (`trailscape.sync`) | Adresse **deines** Sync-Servers und dein Zugangstoken — im Klartext im privaten App-Speicher |
| Health-Sync-Stand | SharedPreferences, Schlüssel `trailscape.healthsync`, `trailscape.healthsync.historyImportDone` und `trailscape.healthsync.historyImportedUntil` | Zeitstempel des letzten Imports, damit nichts doppelt importiert wird; ein Ja/Nein-Merker, ob der einmalige Import der letzten 12 Monate schon gelaufen ist; solange dieser Import noch nicht fertig ist, der Zeitpunkt, bis zu dem er schon gespeichert hat |
| Offline-Karten | `<filesDir>/mbgl-offline.db`, `<filesDir>/offline-styles/` | heruntergeladene Kartenkacheln der von dir gewählten Regionen; dazu eine Kopie des öffentlichen Kartenstils der Vektorkarte, damit die gespeicherten Kacheln auch nach einem Datenupdate bei OpenFreeMap passen (enthält nichts über dich) |
| Indoor-Welten (optional) | `<filesDir>/indoor/worlds/<worldId>/` | nur wenn du „Welt laden“ getippt hast: Manifest mit der Strecke (Punkte, Höhen, Belag), Kacheln des 3D-Geländes, Quellenangaben. Vom Android-Backup ausgenommen; unter *Mehr → Indoor-Welten* einsehbar und löschbar |
| Indoor: bekannte Strecken (optional) | `<filesDir>/indoor/catalog/` und `<filesDir>/indoor/worlds/<worldId>/` | der zuletzt geholte Katalog (`catalog-remote.json`, beim Öffnen der Liste höchstens einmal am Tag von selbst oder nach „Katalog aktualisieren“) und der Zeitpunkt des letzten Abrufs (`auto-refresh.txt`); nur wenn du bei einer bekannten Strecke „Laden“ getippt hast: angefangene Downloads (`downloads/*.part`, für „Fortsetzen“) und die entpackte Welt wie eine selbst gebaute, mit der Herkunftsdatei `app-catalog.json` (Kennung und Version). Enthält nichts über dich. Vom Android-Backup ausgenommen; unter *Mehr → Indoor-Welten* löschbar. Die Vorschaubilder der Strecken (JPEG, je rund 50–150 kB) liegen im Cache `<cacheDir>/indoor/catalog-previews/`; Bilder alter Versionen räumt die App selbst weg, Android darf den Cache jederzeit leeren |
| Indoor: Server-Bau (optional) | SharedPreferences (`trailscape.indoor.server_job.<Tour-ID>`), `<filesDir>/indoor/server/` und `<filesDir>/indoor/worlds/<worldId>/` | nur wenn du „Auf dem Server in Laserqualität bauen“ getippt hast: Kennung des laufenden Auftrags auf **deinem** Server, Tour-ID, Welt-ID, Streckenname und Server-Adresse (ohne Token), bis die Welt installiert oder der Auftrag abgebrochen ist; der angefangene Paket-Download (`*.part`); danach die Welt wie eine selbst gebaute, mit der Herkunftsdatei `app-server.json` (Laser-Quelle, Bauzeit). Vom Android-Backup ausgenommen; unter *Mehr → Indoor-Welten* löschbar |
| Indoor-Geodaten-Zwischenspeicher | `<cacheDir>/indoor/geo/` | heruntergeladene Höhen-, Vektor- und Luftbildkacheln für den Weltbau; vom System räumbar, vom Android-Backup ausgenommen, unter *Mehr → Indoor-Welten* leerbar. Eine fertige Welt braucht ihn nicht mehr |
| Indoor-Einstellungen | SharedPreferences | der Schalter „Demo-Trainer“ und die Zähnezahl des Kettenblatts am Trainer (`trailscape.indoor.chainring_teeth`). Gekoppelte Trainer und Schalttaster stehen wie die Sensoren in `trailscape.ble.sensors` (Typ, Bluetooth-Adresse, Name) |
| Absturzberichte | `<filesDir>/crash/last-crash.txt` | siehe Abschnitt 6 |
| Diagnose-Log | `<filesDir>/diag/diag.log`, `diag.1.log` (zusammen höchstens 128 KB) | technische Ereignisse ohne Nutzerdaten, siehe Abschnitt 6 |
| Zum Teilen erzeugte GPX-Dateien und Tour-Bilder | `<cacheDir>/geteilte-touren/` | nur der gerade geteilte Export; älter als eine Stunde wird automatisch gelöscht |

Wochenziel, Monats-Challenges, Bestwerte, der Vergleich wiederholter Strecken
(„Diese Runde“) und das Startbildschirm-Widget werden ausschließlich aus den
lokal gespeicherten Touren berechnet; dafür verlassen keine Daten das Gerät.
Ist eine Uhr gekoppelt, gehen der Wochenstand (Serie, gefahrene Kilometer,
Wochenziel) und nach einer Aufzeichnung bis zu zwei Sätze zu ihren Erfolgen
vom Handy an deine Uhr (Wear-Datenverbindung, nur lokal), damit Kachel,
Komplikation und Abschlussbild sie zeigen können.

Gesundheitsdaten aus Health Connect (Puls, Ruhepuls, HRV, Schlaf, VO₂max)
werden für die Auswertung verwendet und, soweit sie zu einer Tour gehören,
mit dieser Tour gespeichert. Auch sie verlassen das Gerät nicht — es sei denn,
du hast den optionalen Sync mit deinem eigenen Server eingerichtet.

**Importierte Dateien.** GPX- und FIT-Dateien, die du an Trailscape teilst,
mit Trailscape öffnest oder im Verlauf bzw. unter *Import & Backup* auswählst,
liest die App einmalig vom Gerät ein (`ImportActivity`,
`core/…/ActivityFiles.kt`) und speichert daraus eine Tour wie oben
beschrieben. Das geschieht vollständig lokal: Die Datei wird nirgendwohin
hochgeladen, Trailscape behält keine Kopie der Originaldatei und liest nur
die Dateien, die du ausdrücklich übergibst. Geteilte Weblinks (etwa ein
Komoot-Link) ruft die App nicht ab.

---

## 3. Berechtigungen und wofür sie gebraucht werden

| Berechtigung | Wofür |
|---|---|
| Standort (genau/ungefähr) | Aufzeichnung der Tour, Anzeige der eigenen Position auf der Karte und Startpunkt der Rundkurs-Suche („Runde bauen“ am Ende der Einführung, auf „Heute“, „Routen suchen“). Außerhalb einer Aufzeichnung liest die App die Position nur, wenn du sie ausdrücklich anforderst: Standort-Knopf auf der Karte, Rundkurs-Suche ab deinem Standort. Mit eingeschaltetem „Wetter für den Wochenplan“ liest sie auf *Heute* zusätzlich die zuletzt bekannte Position (ohne neuen GPS-Fix, nur wenn sie höchstens 2 Tage alt ist) als ungefähren Ort für die Vorhersage. „Während der Nutzung erlauben" genügt: Die Aufzeichnung läuft als Vordergrunddienst weiter, auch bei gesperrtem Display (der Indoor-Ablauf hat keinen Dienst: verlässt du die App, pausiert die Fahrt) — eine Hintergrund-Standortberechtigung (`ACCESS_BACKGROUND_LOCATION`) fragt die App nicht an und deklariert sie auch nicht |
| Vordergrunddienst (Standort) | damit die Aufzeichnung bei gesperrtem Display und nach dem Wegwischen der App weiterläuft |
| Benachrichtigungen | die Anzeige der laufenden Aufzeichnung |
| Geräte in der Nähe (Bluetooth; unter Android 12 der Standort) | Suchen und Verbinden von Pulsgurt, Leistungsmesser und Trittfrequenzsensor sowie, für Indoor, Rollentrainer und Schalttaster. Gesucht wird nur, wenn du unter *Mehr → Sensoren* oder im Indoor-Ablauf „Nach Sensoren suchen“ tippst; verbunden wird nur während einer Aufzeichnung, solange der Indoor-Ablauf offen ist und solange die Seite *Sensoren* offen ist. Die App ermittelt darüber keinen Standort (`neverForLocation`) |
| Internet | Kartenkacheln, Routing, Ortssuche, optionaler Sync, optionaler Strava-Upload, Wind am Startpunkt (nur mit Schalter „Wind berücksichtigen“), Update-Prüfung – Details in Abschnitt 4 |
| Health Connect: Training, Trainingsrouten, Herzfrequenz, Ruhepuls, HRV, Schlaf, Distanz, Kalorien, VO₂max | **nur lesend**, für den Import von Trainings und die Erholungs-/Formberechnung. Liefert die Uhr keinen Ruhepuls, leitet die App ihn auf dem Gerät aus dem nächtlichen Puls ab |
| Health Connect: Verlauf älter als 30 Tage (optional) | **nur lesend**, damit die Ruhepuls- und HRV-Baselines nicht erst nach Wochen stehen und der erste Import einmalig deine Radfahrten der letzten 12 Monate übernehmen kann |

Trailscape fragt **keine** Berechtigung für Kontakte, Kamera, Mikrofon,
Telefonstatus, Aktivitätserkennung oder Werbe-ID an.

---

## 4. Was das Gerät nach außen sendet

Anfragen entstehen als Folge einer Aktion — Karte anzeigen, Route berechnen,
Ort suchen, Kacheln herunterladen, synchronisieren, mit Schalter *Heute* öffnen (Wetter für den Wochen-Fahrplan); bei Strava auch nach dem
Beenden einer Aufzeichnung, wenn du den Auto-Upload eingeschaltet hast — mit **einer** Ausnahme:
der täglichen Update-Prüfung beim App-Start (letzte Tabellenzeile), die sich
abschalten lässt und bei Installation über Google Play ganz entfällt.
Bei jeder dieser Anfragen sieht der jeweilige Betreiber
technisch bedingt deine **IP-Adresse** und den Zeitpunkt; welche Daten darüber
hinaus mitgehen, steht in der Tabelle. Für die Verarbeitung dort gelten die
Datenschutzbestimmungen des jeweiligen Betreibers, nicht diese Erklärung.

| Empfänger | Wann | Was mitgeht |
|---|---|---|
| Der gewählte **Kachel-Server** — je nach Kartenstil `tile.openstreetmap.de` (FOSSGIS e. V.), `tile-cyclosm.openstreetmap.fr`, `tile.openstreetmap.org`, `tile.opentopomap.org`, `server.arcgisonline.com` (Esri) oder `tiles.openfreemap.org` (OpenFreeMap, Stil „Vektorkarte“) | sobald die Karte einen Ausschnitt zeichnet; beim Offline-Speichern (nur mit der „Vektorkarte“ möglich) ausschließlich `tiles.openfreemap.org` | Kachelkoordinaten (`z/x/y`), bei OpenFreeMap zusätzlich der Abruf von Kartenstil, Symbolen und Schriften (ohne Bezug zu dir). Daraus ergibt sich, **welchen Kartenausschnitt du dir ansiehst** — zusammen mit der IP-Adresse also ein Hinweis darauf, wo du dich aufhältst oder hin willst. **OpenFreeMap** (Hyperknot Software Kft., Ungarn) arbeitet ohne Registrierung, API-Schlüssel und Cookies; laut seiner [Datenschutzerklärung](https://openfreemap.org/privacy/) protokolliert es im Regelbetrieb Browser/User-Agent und Zeitpunkt, aber keine IP-Adresse, und schaltet ein IP-Protokoll nur bei Missbrauch oder Angriffen für höchstens 30 Tage zu. Ausgeliefert werden die Kacheln über das CDN **Cloudflare, Inc. (USA)**: Cloudflare sieht deine IP-Adresse und die abgerufenen Kachel-URLs, also ebenfalls den Kartenausschnitt — das ist eine Übermittlung in ein Drittland ([Datenschutzerklärung von Cloudflare](https://www.cloudflare.com/privacypolicy/)) |
| **brouter.de** | wenn du eine Route berechnen lässt — auch mit „Runde bauen“ am Ende der Einführung oder auf „Heute“ | die Koordinaten deiner Wegpunkte und das gewählte Routing-Profil; beim ersten Mal zusätzlich das Profil selbst |
| **brouter.de** | wenn du unter *Mehr → Offline-Routing* Routing-Kacheln herunterlädst oder aktualisierst (`https://brouter.de/brouter/segments4/…`, siehe `app/…/routing/SegmentDownloader.kt` und `core/…/RoutingSegments.kt`) | der Name der gewählten **5°×5°-Kachel** (z. B. `E10_N45.rd5`) — daraus ergibt sich die grobe Region, für die du Routing willst, typischerweise also deine Wohn- oder Urlaubsgegend. Bei einer Delta-Aktualisierung steht zusätzlich die **MD5-Prüfsumme deines lokalen Kachelstands** in der URL; sie verrät dem Server, welchen Tagesstand du zuletzt geladen hattest, aber nichts über deine Touren |
| **api.open-meteo.com** (Open-Meteo) | nur wenn im Blatt *Runde ab hier* „Wind berücksichtigen“ eingeschaltet ist (ab Werk aus) — gilt dann für jede Rundkurs-Suche, auch aus *Heute* und *Training*; ausschalten nur im Blatt *Runde ab hier* —, beim Start einer Rundkurs-Suche — höchstens eine Anfrage je Suche; „Andere Vorschläge“ und „Neu suchen“ am selben Ort fragen innerhalb von 30 Minuten nicht erneut | der Startpunkt der Runde, **auf zwei Nachkommastellen gerundet** (in Mitteleuropa etwa 1 km Genauigkeit), und die Namen der abgefragten Werte (Windgeschwindigkeit, Windrichtung, Böen). Kein API-Schlüssel, keine Kennung, keine eigenen Header; der User-Agent ist der Standard der HTTP-Bibliothek (`okhttp/…`). Scheitert die Anfrage, rechnet die App ohne Wind weiter ([Nutzungsbedingungen und Datenschutz von Open-Meteo](https://open-meteo.com/en/terms); `core/…/WeatherClient.kt`) |
| **api.open-meteo.com** (Open-Meteo, Wochen-Fahrplan) | nur wenn auf *Heute* an der Karte „Wochen-Fahrplan“ der Schalter „Wetter für den Wochenplan“ eingeschaltet ist (ab Werk aus, eigener Schalter, unabhängig von „Wind berücksichtigen“) und die Karte Fahrtage vorschlägt (Wochenziel offen mit mindestens 5 km Rest, noch ein Fahrtag in der Woche, kein Trainingsplan) — beim Öffnen von *Heute*, höchstens eine Anfrage je 3 Stunden für ungefähr denselben Ort (bis etwa 5 km daneben zählt als derselbe); dazwischen kommt die Vorhersage aus dem Zwischenspeicher auf dem Gerät | der Ort, **auf zwei Nachkommastellen gerundet** (in Mitteleuropa etwa 1 km Genauigkeit) — die zuletzt bekannte Position des Geräts, falls die Standortfreigabe ohnehin erteilt ist und die Position höchstens 2 Tage alt ist (kein neuer GPS-Fix, keine neue Berechtigung), sonst der Startpunkt deiner jüngsten Tour, wenn diese höchstens 14 Tage alt ist; ohne solchen Ort wird nichts gefragt —, dazu die Namen der abgefragten Tageswerte (Regenwahrscheinlichkeit, Regenmenge, stärkster Wind, Tiefst- und Höchsttemperatur), höchstens 7 Tage und `timezone=auto`. Kein API-Schlüssel, keine Kennung, keine eigenen Header; der User-Agent ist der Standard der HTTP-Bibliothek (`okhttp/…`). Scheitert die Anfrage, plant die App ohne Wetter und sagt das dazu (`core/…/WeatherClient.kt`, `core/…/WeekPlanWeather.kt`) |
| **nominatim.openstreetmap.org** | wenn du eine Ortssuche **absendest** (Suchtaste der Tastatur oder „„…“ suchen“) — nicht schon beim Tippen | dein **Suchtext**, die **App-Sprache** (`de` oder `en`, als `accept-language`, damit Ortsnamen in deiner Sprache zurückkommen) und ein App-Kennzeichen im User-Agent (`Trailscape/1.0 (github.com/robinrehbein/trailscape)`, von den Nominatim-Nutzungsrichtlinien verlangt) |
| **Dein eigener Sync-Server** (nur wenn du in *Mehr → Sync* eine Adresse hinterlegt hast) | beim Synchronisieren | deine Touren inklusive GPS-Punkten und dein Zugangstoken (`Authorization: Bearer …`), an genau die Adresse, die du eingetragen hast — an niemanden sonst |
| **Dein eigener Sync-Server, Bau-Dienst** (`<Adresse>/api/worlds/…`, nur wenn du in *Mehr → Sync* eine Adresse hinterlegt hast) | (a) beim Öffnen des Schritts „Welt laden“ für eine eigene Tour: eine Abfrage `GET /api/worlds/info`, **ohne Streckendaten**, ob dein Server den Bau anbietet; (b) erst nach „Auf dem Server in Laserqualität bauen“: der Auftrag, danach alle paar Sekunden der Stand, das fertige Paket (mit `Range` beim Fortsetzen), zum Schluss das Löschen des Auftrags | dein Zugangstoken und – nur bei (b) – die **aufbereitete Strecke**: Koordinaten, Laufmeter, Höhen, Belagsabschnitte und der Streckenname (keine Zeiten, kein Puls, keine Tour-ID). Ziel ist genau die Adresse, die du eingetragen hast; der Download folgt Weiterleitungen nur innerhalb dieser Adresse. Nach dem Installieren löscht die App den Auftrag samt Strecke und Paket auf deinem Server; brichst du ab, ebenso. Was dein Server dann selbst abruft, steht unten |
| **Strava** (`www.strava.com`, Strava, Inc., USA) — nur wenn du unter *Einstellungen → Strava* dein Konto verbunden hast | beim Verbinden (Anmeldung im Browser direkt bei Strava, danach Tausch des Codes gegen einen Zugang), wenn du in einer Tour „Zu Strava hochladen“ tippst oder — nur mit dem Schalter „Neue Touren automatisch hochladen“, ab Werk aus — nach dem Beenden einer Aufzeichnung, sobald Netz da ist; danach einige Statusabfragen zu genau diesem Upload; beim Erneuern des Zugangs; beim Trennen eine Abmeldung | die Tour als GPX-Datei: Name, alle GPS-Punkte mit Zeit und Höhe, dazu je Punkt Puls, Trittfrequenz und Leistung, soweit gemessen — also **wo und wann du gefahren bist**; dazu dein Zugangs-Token (`Authorization: Bearer …`) und die App-Kennung von Trailscape. Übermittlung in ein Drittland (USA); wer die Tour auf Strava sieht, richtet sich nach deinen Strava-Einstellungen ([Datenschutzerklärung von Strava](https://www.strava.com/legal/privacy); `core/…/StravaClient.kt`) |
| **s3.amazonaws.com**, nur Pfad `/elevation-tiles-prod/terrarium/` (Terrarium-Höhenkacheln, Tilezen/AWS Open Data) | nur nach deiner Aktion „Welt laden“ im Indoor-Ablauf | Kachelkoordinaten (`z/x/y`) der Höhenkacheln **entlang der gewählten Strecke** — zusammen mit der IP-Adresse also ein Hinweis darauf, wo diese Strecke liegt. User-Agent `Trailscape/<Version>`, ohne Gerätekennung. Kacheln liegen danach im Zwischenspeicher (Abschnitt 2); Ausliefern über Amazon Web Services (USA) |
| **tiles.openfreemap.org** (Vektorkacheln, OpenFreeMap; Auslieferung über Cloudflare wie oben) | nur nach „Welt laden“; einmal je Bau die Kachelliste (TileJSON), dann die Vektorkacheln | Kachelkoordinaten (`z/x/y`) entlang der gewählten Strecke, also ein Hinweis auf die Strecke; IP-Adresse; User-Agent `Trailscape/<Version>` ohne Gerätekennung. Datenschutz von OpenFreeMap und Cloudflare wie in der Kartenzeile oben |
| **www.wms.nrw.de** (Luftbild, Geobasis NRW, Dienst `wms_nw_dop`) | nur nach „Welt laden“ und nur, wenn die Strecke ganz oder teilweise in einem Land aus dem Register liegt (derzeit Nordrhein-Westfalen, Sachsen, Thüringen, Brandenburg und Berlin, Baden-Württemberg — je Land der Dienst dieser und der folgenden vier Zeilen); weitere Länder erst nach Eintrag im Register und in dieser Tabelle | Kartenausschnitte (Rechteck in Koordinaten und Bildgröße) entlang der gewählten Strecke, also ein Hinweis auf die Strecke; IP-Adresse; User-Agent `Trailscape/<Version>` ohne Gerätekennung |
| **geodienste.sachsen.de**, nur Pfad `/wms_geosn_dop-rgb/guest` (Luftbild Sachsen, GeoSN) | nur nach „Welt laden“ und nur für Kacheln der Strecke in Sachsen | Kartenausschnitte (Rechteck in Koordinaten und Bildgröße) entlang der gewählten Strecke, also ein Hinweis auf die Strecke; IP-Adresse; User-Agent `Trailscape/<Version>` ohne Gerätekennung |
| **www.geoproxy.geoportal-th.de**, nur Pfad `/geoproxy/services/DOP` (Luftbild Thüringen, GDI-Th) | nur nach „Welt laden“ und nur für Kacheln der Strecke in Thüringen | Kartenausschnitte (Rechteck in Koordinaten und Bildgröße) entlang der gewählten Strecke, also ein Hinweis auf die Strecke; IP-Adresse; User-Agent `Trailscape/<Version>` ohne Gerätekennung |
| **isk.geobasis-bb.de**, nur Pfad `/mapproxy/dop20c/service/wms` (Luftbild Brandenburg und Berlin, LGB) | nur nach „Welt laden“ und nur für Kacheln der Strecke in Brandenburg oder Berlin | Kartenausschnitte (Rechteck in Koordinaten und Bildgröße) entlang der gewählten Strecke, also ein Hinweis auf die Strecke; IP-Adresse; User-Agent `Trailscape/<Version>` ohne Gerätekennung |
| **owsproxy.lgl-bw.de**, nur Pfad `/owsproxy/ows/WMS_LGL-BW_ATKIS_DOP_20_C` (Luftbild Baden-Württemberg, LGL) | nur nach „Welt laden“ und nur für Kacheln der Strecke in Baden-Württemberg | Kartenausschnitte (Rechteck in Koordinaten und Bildgröße) entlang der gewählten Strecke, also ein Hinweis auf die Strecke; IP-Adresse; User-Agent `Trailscape/<Version>` ohne Gerätekennung |
| **github.com**, nur Pfad `/robinrehbein/trailscape/releases/download/` (Release `indoor-worlds-v1`), danach per Weiterleitung **release-assets.githubusercontent.com** (früher `objects.githubusercontent.com`; Speicher der Release-Dateien, GitHub, Inc., USA) | nur im Indoor-Ablauf, Bereich „Bekannte Strecken“: **(a) von selbst** beim Öffnen der Liste, **höchstens einmal am Tag** und nur, wenn das Gerät ein Netz hat (nicht im Flugmodus; geprüft über `ACCESS_NETWORK_STATE`) — scheitert der Abruf, bleibt die vorhandene Liste ohne Meldung stehen; **(b) die Vorschaubilder** der Strecken, je Bild und Version einmal (danach aus dem Cache), ebenfalls nur mit Netz; **(c)** wenn du „Laden“, „Fortsetzen“, „Aktualisieren“ oder „Katalog aktualisieren“ tippst | bei (a) der Abruf von `catalog.json` (rund 25 kB), bei (b) je Strecke ein JPEG wie `alpe-dhuez-v9.jpg` (Ziel ≤ 150 kB, alle zusammen rund 1–2 MB), bei (c) zusätzlich gegebenenfalls das gewählte Paket (z. B. `alpe-dhuez-v1.zip`), beim Fortsetzen mit `Range`-Kopf; aus (c) ergibt sich, **welche bekannte Strecke du lädst** — aus (a) und (b) nur, dass irgendein Gerät die Liste ansieht (alle Geräte holen dieselben Dateien). User-Agent `Trailscape/<Version>` ohne Gerätekennung, keine Cookies, kein Konto. Weiterleitungen werden nur auf diese Hosts verfolgt (`isAllowedCatalogUrl`). Pakete lädt die App nie von selbst. Die beigelegte Liste der bekannten Strecken ist auch ohne Netz sichtbar; den automatischen Abruf hat der Herausgeber am 24.11.2026 eingeführt, damit neue Strecken ohne Tippen erscheinen ([Datenschutzerklärung von GitHub](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement)) |
| **brouter.de** (Belagsabgleich, kein neuer Host) | nur im Indoor-Ablauf nach „Welt laden“, wenn der Belag einer Strecke abgeglichen wird | wie bei der Routenberechnung die Koordinaten der Wegpunkte; läuft über denselben Router wie oben, mit Offline-Routing auf dem Gerät ohne Anfrage |
| **github.com** | nur wenn du auf „Auf GitHub melden" tippst | der Bericht, den du vorher im Dialog gesehen hast. Abgeschickt wird das Formular erst von dir, im Browser |
| **api.github.com** (Update-Prüfung) | nur bei Installation als APK von GitHub: beim App-Start, höchstens einmal in 24 Stunden — **abschaltbar** unter *Mehr → Über → „Täglich still nach Updates suchen"* —, und beim Tippen auf *„Nach Updates suchen"*; bei Installation über Google Play nie | eine GET-Anfrage auf die Release-Liste dieses Projekts (`/repos/robinrehbein/trailscape/releases`). Mitgesendet werden nur die technisch nötigen Header, darunter der User-Agent `Trailscape-Android` — GitHub erfährt also IP-Adresse, Zeitpunkt und dass irgendein Gerät Trailscape benutzt, aber keine Version, keine Geräte- oder Nutzerkennung und keine sonstigen Daten (`app/…/update/UpdateChecker.kt`, `UpdateLogic.kt`) |

Zu Indoor: Das Feature erzeugt Netzverkehr **ausschließlich** nach deiner
Aktion „Welt laden“ und nur an die drei Quellenarten oben (Höhen, Karteninhalt,
Luftbild) — sowie für bekannte Strecken an GitHub (Zeile oben: Liste und
Vorschaubilder höchstens täglich von selbst, Pakete nur nach „Laden“); die Geodaten dieser Welten hat das
Entwicklerwerkzeug vorab geladen, die App fragt dafür keine Geodienste an; jede URL wird unmittelbar vor dem Senden gegen eine feste
Positivliste geprüft (`isAllowedGeoUrl`), Weiterleitungen werden nicht
verfolgt. Der Voranschlag vor dem Laden nennt die Hosts. Rollentrainer,
Schalttaster und Pulsgurt sind Bluetooth-Verbindungen (nächster Absatz); eine
Fahrt auf dem Trainer sendet nichts ins Netz. Gespeicherte Indoor-Touren sind
Touren wie alle anderen (auch beim optionalen Sync und Strava-Upload).

Zum Server-Bau (docs/indoor/serverbau.md): **Dein Server**, nicht dein Handy,
lädt dann die Geodaten für die Welt — bei den Diensten erscheint die
IP-Adresse deines Servers. Er fragt, jeweils über feste Positivlisten und ohne
Weiterleitungen, dieselben Quellen wie die App (Höhen bei
`elevation-tiles-prod.s3.amazonaws.com`, Karteninhalt bei
`tiles.openfreemap.org`, Luftbild beim Dienst des Landes) und zusätzlich: die
Luftbild-Dienste des Katalogbaus (z. B. `owsproxy.lgl-bw.de` in
Baden-Württemberg), in Nordrhein-Westfalen **Geobasis NRW** (`www.wcs.nrw.de`
für Gelände und Oberfläche, `www.opengeodata.nrw.de` für 3D-Gebäude) und in
Baden-Württemberg das **LGL** (`opengeodata.lgl-bw.de`, Kachel-Downloads).
Diese Stellen sehen, welche Ausschnitte angefragt werden, also ungefähr, wo
die Strecke verläuft. Der Server hält die Strecke nur, solange der Auftrag
besteht (höchstens bis zum Aufräumen, Vorgabe 30 Tage ohne Abruf), und die
Geodaten in einem eigenen Zwischenspeicher. Den Server betreibst du selbst;
der Entwickler von Trailscape hat darauf keinen Zugriff.

Bluetooth-Sensoren, Rollentrainer und Schalttaster sind keine Netzwerkverbindung: Die Werte kommen per
Bluetooth LE direkt vom Gerät aufs Handy und gehen von dort nirgendwohin —
außer, bei gekoppelter Uhr, der Live-Puls während der Aufzeichnung an deine
Uhr (Wear-Datenverbindung, nur lokal) und, wie alle Tourdaten, beim
optionalen Sync an deinen eigenen Server.

Zu den Kartenkacheln: Wer nur ungern seinen Kartenausschnitt an einen Anbieter
gibt, wählt die **Vektorkarte** und speichert die Region einmal (*Karte →
Ebenen-Knopf → „Diesen Ausschnitt offline speichern“*) — danach kommen die
Kacheln aus dem Gerät. Die übrigen Kartenstile lassen sich nicht offline
speichern, weil ihre Server Vorab-Downloads nicht erlauben; früher damit
gespeicherte Regionen bleiben erhalten (verwalten unter *Mehr →
Offline-Karten*).

Zur Update-Prüfung: Die App ist über Google Play und als APK über GitHub
erhältlich. Stammt die Installation aus Google Play (die App liest dazu beim
Start aus, welcher Installer sie installiert hat — das bleibt auf dem Gerät),
fragt sie GitHub nie nach Updates und zeigt keine Update-Hinweise; Updates
kommen dann über Google Play. Bei der APK von GitHub ist die Prüfung die
einzige Anfrage, die nicht unmittelbar aus einer Nutzeraktion folgt. Wer sie
abschaltet, kann jederzeit von Hand prüfen (*Mehr → Über → „Nach Updates
suchen"*); die App lädt und installiert dabei in keinem Fall selbst etwas, der
Download läuft über die Release-Seite im Browser.

Es gibt keine weiteren Netzwerkverbindungen. Insbesondere kein
„Nach-Hause-Telefonieren", keine Absturz- oder Nutzungsstatistik.

---

## 5. Health Connect

- Trailscape fragt **ausschließlich Leserechte** an. In Health Connect gibt es
  keine Schreibrechte für diese App, und der Code enthält keinen Schreibpfad.
- Gelesen werden Trainingseinheiten samt Route, Herzfrequenz, Ruhepuls,
  Herzfrequenzvariabilität (rMSSD), Schlaf, Distanz, verbrannte Kalorien und
  VO₂max — nur für Zeiträume, die für einen Import in Frage kommen.
- **Verlauf älter als 30 Tage** liest Trailscape nur, wenn du die optionale
  Freigabe dafür erteilst (beim Verbinden oder später unter **Einstellungen →
  Uhr & Gesundheitsdaten → Ältere Fahrten freigeben**). Dann holt der Import
  **einmalig** die Trainingseinheiten der letzten 12 Monate; übernommen werden
  davon nur Radfahrten, andere Sportarten werden übersprungen und nicht
  gespeichert. Von anderen Sportarten wertet Trailscape nur Art, Beginn und
  Ende der Einheit aus; Routen, Distanz und Kalorien fragt es gezielt nur für
  Radfahrten ab. (Health Connect liefert beim Auflisten der Einheiten deren
  Daten im Paket aus — was davon nicht zu einer Radfahrt gehört, verwirft
  Trailscape sofort im Arbeitsspeicher.) Danach liest jeder Sync wieder nur
  die letzten Tage – außer du wählst „Alles neu importieren“ (dann erneut die
  letzten 12 Monate) oder erteilst die Freigabe nach einem Widerruf neu (dann
  einmal mehr der Jahres-Import; Fahrten, die du gelöscht hast, holt er nicht
  zurück). Ohne die Freigabe gibt Health Connect ohnehin nichts heraus, was
  mehr als 30 Tage vor dem ersten Verbinden liegt.
- Einzige Ausnahme von „nur Art, Beginn und Ende“ sind die
  **Diagnose-Details** der Health-Karte: Nach einem Sync über einen kurzen
  Zeitraum listen sie zur Fehlersuche die gefundenen Einheiten mit Art,
  Zeitraum und Quell-App auf – beim Rückgriff auf den direkten Lesezugriff
  auch deren Titel –, und zwar auch für andere Sportarten. Das steht nur im
  Arbeitsspeicher, wird nicht gespeichert und verlässt das Gerät nur, wenn
  du es selbst kopierst oder im Problembericht ausdrücklich ankreuzt.
- Routen, die Health Connect nur nach einer Freigabe **je Route** herausgibt,
  liest Trailscape erst, wenn du sie über „Routen freigeben“ einzeln erlaubst.
  Bis dahin kommt die Tour ohne GPS-Spur.
- Die Daten werden auf dem Gerät ausgewertet (Trainingslast, Fitness,
  Erholung) und dort gespeichert. Gesundheitswerte in Touren können beim
  optionalen Sync an deinen eigenen Server übertragen werden. Sie werden
  nicht ausgewertet, um dir etwas zu verkaufen.
- Du kannst die Freigabe in Health Connect jederzeit widerrufen. Die App
  funktioniert dann weiter, nur ohne die importierten Werte.
- Die Verbindung ist optional. Ohne sie zeichnet Trailscape ganz normal per
  GPS auf.

---

## 6. Absturzberichte

Stürzt die App ab, schreibt sie einen Bericht in das private App-Verzeichnis
(`<filesDir>/crash/last-crash.txt`) und **sonst nichts**. Der Bericht enthält
ausschließlich Technik: Zeitpunkt, App-Version, Android-Version, Gerätemodell,
Speicherstand und den Stacktrace. Keine Standortpunkte, keine Touren, keine
Gesundheitsdaten, keine Zugangsdaten.

Beim nächsten Start fragt die App einmal nach. Du kannst den Bericht
**ansehen** (vollständig, markierbar), auf GitHub melden (öffnet ein
vorbefülltes Formular im Browser — abgeschickt wird es von dir), per
Teilen-Menü weitergeben oder verwerfen (löscht die Datei). **Automatisch
gesendet wird nichts.** Wer nichts tut, behält den Bericht auf dem Gerät.

Dasselbe gilt für *Mehr → Über → Problem melden*: Der Text (App-Version,
Gerät, Android-Version, die technische Diagnose — siehe unten — und, nur wenn
du es ankreuzt, die Diagnose des letzten Health-Syncs) wird dir vorher
gezeigt, und du entscheidest, ob und wohin er geht.

### Diagnose-Log

Damit sich Fehler wie „die Aufzeichnung hat unterwegs aufgehört" überhaupt
nachvollziehen lassen, führt die App ein kleines technisches Protokoll im
privaten App-Verzeichnis (`<filesDir>/diag/`, zwei Dateien zu je höchstens
64 KB — ist die Grenze erreicht, fallen die ältesten Einträge weg;
`core/…/DiagLog.kt`, `app/…/feedback/AppDiagnostics.kt`).

- **Was drinsteht:** Zeitpunkt, ein fester Ereignisname (z. B.
  `GPS_START_FAILED`, `SYNC_PUSH_FAILED`, `JOURNAL_RECOVERED`), Zahlen
  (HTTP-Statuscode, Anzahl Punkte oder Touren, Android-Version) und bei
  Fehlern der Name der Fehlerklasse (z. B. `java.net.SocketTimeoutException`).
  Beim Start trägt die App zusätzlich ein, wie Android frühere App-Prozesse
  beendet hat (ab Android 11, `ApplicationExitInfo`: Grund, Wichtigkeit,
  Zeitpunkt).
- **Was nicht drinsteht:** keine Standorte, keine Touren oder Tourennamen,
  keine Gesundheitswerte, keine Server-Adressen, Dateipfade, Zugangsdaten oder
  Fehlermeldungstexte. Das ist nicht nur Vorsatz, sondern Bauart: Die
  Protokoll-Funktion nimmt gar keinen Freitext entgegen, nur feste
  Ereignisnamen und Zahlen.
- **Wohin es geht:** nirgendwohin von selbst. Im Problembericht ist
  „Technische Diagnose anhängen" **vorausgewählt** — du siehst die Einträge im
  Bericht, bevor du ihn abschickst, und kannst den Haken entfernen. Ein
  Absturzbericht enthält die letzten Einträge ebenfalls, mit demselben
  abwählbaren Haken.
- **Löschen:** im Problembericht über „Diagnose-Protokoll löschen", sonst wie
  alle App-Daten über *Daten löschen* in den Android-Einstellungen oder die
  Deinstallation.

---

## 7. Android-Backup

Die App erlaubt Androids **Auto Backup** (`android:allowBackup="true"`) —
im Kern für die **Touren**. Das bedeutet: Android kann die Tourdateien unter
`rides/` (dazu kleine Dateien wie eigene Workouts und Challenges) im Rahmen des Systembackups in dein Google-Konto sichern und auf
einem neuen Gerät wiederherstellen. Das ist absichtlich so — es gibt keine
Trailscape-Cloud, aus der sich bei einem Gerätewechsel etwas nachladen ließe.

Was du dazu wissen solltest:

- Das Backup läuft über **Google**, nicht über den Entwickler. Ob es
  Ende-zu-Ende-verschlüsselt ist, hängt von deinem Gerät und deiner
  Android-Version ab (bei den meisten aktuellen Geräten mit Bildschirmsperre:
  ja, mit einem aus der Sperre abgeleiteten Schlüssel).
- **Ausgeschlossen sind die gesamten SharedPreferences**
  (`trailscape_prefs.xml` und alle weiteren Prefs-Dateien der App) — und damit
  das Sync-Zugangstoken (das dort im Klartext liegt), die Vitalhistorie mit
  400 Tagen Ruhepuls/HRV/Schlaf/VO₂max sowie deine Tour-Notizen,
  Anstrengungswerte, Räder und dein Spielstand. All das bleibt auf dem Gerät und geht weder ins
  Google-Backup noch in den direkten Gerätewechsel-Transfer. Die Kehrseite,
  bewusst in Kauf genommen: Einstellungen, Trainingsprofil, Notizen, Räder
  und Spielstand wandern beim Gerätewechsel **nicht** automatisch mit — für
  Profil, Notizen, Räder und Spielstand ist der manuelle Backup-Export da (*Mehr → Daten & Backup*).
  Auch der **Strava-Zugang** geht beim Gerätewechsel nicht mit — auf dem neuen Gerät Strava einfach neu
  verbinden.
- Ebenfalls ausgenommen sind die laufende Aufzeichnung, die heruntergeladenen
  Offline-Karten und -Routing-Kacheln, die Absturzberichte und das
  Diagnose-Log (siehe `res/xml/backup_rules.xml` und
  `res/xml/data_extraction_rules.xml`). Absturzberichte und Diagnose-Log
  stehen ausdrücklich auf dieser Ausschlussliste, damit sie das Gerät wirklich
  nur dann verlassen, wenn du sie selbst verschickst.
- Du kannst das Backup vollständig abschalten: in den Android-Einstellungen
  unter *System → Sicherung* (Bezeichnung je nach Hersteller). Dann bleibt
  alles ausschließlich lokal — dann aber bitte an den manuellen
  Backup-Export denken (*Mehr → Daten & Backup*).
- Der **manuelle Backup-Export** schreibt eine unverschlüsselte
  Klartext-JSON-Datei mit allen Touren (jeder GPS-Punkt, mit Zeitstempeln und
  ggf. Puls), dem Trainingsprofil (Alter, Geschlecht, Gewicht, Ruhepuls,
  LTHR, FTP), deinen Tour-Notizen samt Anstrengung, deinen Rädern mit
  Verschleißteilen, deinen eigenen Workouts und deinem Spielstand (samt der
  zufälligen Gerätekennung). Wo sie liegt und wem du sie
  gibst, entscheidest du — die App weist an der Export-Stelle darauf hin. Bei Weitergabe über Mail oder Cloud
  entsprechend vertraulich behandeln.

---

## 8. Deine Rechte und wie du sie ausübst

Da keine Daten bei einem Anbieter liegen, brauchst du für nichts davon eine
Anfrage an jemanden:

- **Auskunft und Datenübertragbarkeit** — *Mehr → Daten & Backup → Backup
  exportieren* schreibt alle Touren, das Trainingsprofil, Notizen, Räder,
  eigene Workouts und den Spielstand in eine lesbare JSON-Datei. Einzelne Touren lassen sich
  zusätzlich als GPX oder als Bild teilen. Ein Tour-Bild entsteht vollständig auf dem Gerät; es zeigt die Form
  der Strecke ohne Karte. Ab Werk blendet es Start und Ziel aus: Die Linie
  beginnt und endet erst 300 m Luftlinie von beiden entfernt, Start- und
  Zielmarke entfallen, und ist die Tour dafür zu kurz, zeigt das Bild nur die
  Kennzahlen. Den Schalter „Start und Ziel ausblenden“ im Teilen-Dialog kannst
  du ausschalten. Wer die Gegend kennt, kann die übrige Strecke trotzdem
  erkennen. Fährt die Tour unterwegs noch einmal nah an Start oder Ziel
  vorbei, bleibt diese Durchfahrt im Bild sichtbar – ausgeblendet werden nur
  die Enden der Linie. Kennzahlen und Höhenprofil gelten für die ganze Tour, und eine
  geteilte GPX-Datei enthält immer die vollständige Spur. Weitergegeben wird
  es nur über das Teilen-Menü an die App, die du auswählst.
- **Löschung** — einzelne Touren in der Tourenliste löschen; alles auf einmal
  über die Android-Einstellungen (*Apps → Trailscape → Speicher → Daten
  löschen*) oder durch Deinstallation der App. Damit sind auch der letzte
  Absturzbericht und das Diagnose-Log weg. Ist der optionale Selfhost-Sync eingerichtet, wird das
  Löschen einer Tour beim nächsten Abgleich an **deinen** Server weitergegeben
  (als Löschvermerk, sog. Tombstone), damit die Tour nicht beim übernächsten
  Sync von dort zurückkehrt — der Server ist deiner, gelöscht wird also
  ausschließlich bei dir.
- **Widerruf** — die Health-Connect-Freigabe in Health Connect, die
  Standortfreigabe in den Android-Einstellungen, den Sync durch Leeren der
  Serveradresse in *Mehr → Sync*.
- **Berichtigung** — Touren lassen sich umbenennen, das Trainingsprofil
  jederzeit ändern.

Rechte gegenüber den in Abschnitt 4 genannten Dritten (FOSSGIS, CyclOSM,
OpenStreetMap Foundation, OpenTopoMap, Esri, OpenFreeMap, Cloudflare,
brouter.de, GitHub, Google sowie für Indoor Amazon Web Services, die
Vermessungsverwaltungen der Länder und — für bekannte Strecken — GitHub) machst du direkt dort geltend; wir geben ihnen nichts über dich weiter, was über die dort
genannten Anfragen hinausgeht.

---

## 9. Kinder

Die App richtet sich nicht an Kinder und erhebt bewusst keine Daten, die eine
Person identifizieren.

---

## 10. Änderungen

Änderungen an dieser Erklärung erscheinen in der Versionsgeschichte dieser
Datei im Repository. Wesentliche Änderungen werden in den Release-Notizen
erwähnt.
