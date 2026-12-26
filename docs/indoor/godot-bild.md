# Indoor — Bild der Godot-Welt

Stand Dezember 2026. Beschreibt, was `app/src/main/assets/shaders` und
`scripts/world_controller.gd` aus den fertigen Weltkacheln machen. `render.md`,
`baeume.md`, `wasser.md` und `pbr-texturen.md` beschreiben den früheren Filament-Renderer.

## Farbraum (zuerst lesen)

`gl_compatibility` reicht `source_color`-Texturen **roh als sRGB** an den Shader weiter und
erwartet `ALBEDO`/`EMISSION` ebenfalls sRGB-kodiert. Die Vertexfarben der glTF-Kacheln sind
dagegen linear. Wer beides mischt, bekommt schwarzes Gras und schwarze Pfosten. Deshalb:

- Eingaben durch `ts_lin()`, gerechnet wird linear, Ausgabe durch `ts_srgb()`
  (`common.gdshaderinc`).
- Kacheln ohne eigenen Shader (Pfosten, Zäune, Kanten) laufen über `tile_matte*.gdshader`,
  weil `StandardMaterial3D` lineare Vertexfarben falsch liest.
- `building_detail` rechnet bewusst weiter in sRGB.

## Fallen in `gl_compatibility`

- `ALPHA` ohne `ALPHA_SCISSOR_THRESHOLD` macht ein Material transparent: keine Tiefe, kein
  Schattenwurf im gewohnten Durchgang, keine Spiegelung im Wasser. Laub und Gras setzen die Schwelle.
- `alpha_to_coverage` hat keine Wirkung. Weiche Blattkanten zeichnet `foliage_fringe.gdshader`
  als `next_pass` (Hoch: nahe Bäume, Ultra: alle).
- `depth_tex`/`screen_tex` sind nur innerhalb von `fragment()` sichtbar, nicht in eigenen Funktionen.
- Ein MultiMesh mit Custom-Daten, aber ohne Instanzfarben liefert `COLOR = 0`.
- Der Himmelswürfel kommt als Umgebungslicht viel zu dunkel an; den Hauptteil trägt `ambient_light_color`.
- Der Szenenursprung springt in Vielfachen von 256 m: Rauschen muss auf 256 m periodisch sein (`ts_noise`).

## Bausteine

| Datei | Aufgabe |
| --- | --- |
| `ground_body.gdshaderinc` | Gelände, Randstreifen, Saum: Luftbild als Farbe, vier Detailtexturen, Hangbewuchs, Schnee, Nässe |
| `road_detail.gdshader` | Belag mit Radspuren, staubigem Rand, Pfützen |
| `foliage_body.gdshaderinc` | Laub, Nadeln, Rinde; gemeinsame Farbfamilie, Stufenwechsel blattweise, Winterlaub |
| `grass_wind.gdshader` | Horste am Wegrand in der Farbe des Bodens darunter |
| `water_body.gdshaderinc` | Fresnel, Wellen, Spiegelung aus dem Bild (Hoch/Ultra) oder nur Himmel (Standard) |
| `cloud_sky.gdshader` | Himmel, Wolken, Sterne |

`water_body` rechnet die Tonwertkurve zurück: `screen_exposure` muss `tonemap_exposure`
in `indoor_world.tscn` entsprechen (0,70).

Laub- und Grasbilder erzeugt `python3 tool/indoor-dev/baeume/laubatlas.py app/src/main/assets/textures/foliage`.

## Offen

- Kosten auf einem echten Telefon sind nicht gemessen, geprüft wurde nur mit Softwarerenderer.
- Spiegelungen zeigen am Rand einzelne Punkte; was außerhalb des Bilds liegt, wird nur fortgesetzt.
- Form von Häusern, Nadelbäumen und Hängen steckt in den Kacheln und braucht einen neuen Weltbau.
