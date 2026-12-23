package de.trailscape.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import org.w3c.dom.Element

/**
 * `PRIVACY.md` (Abschnitt 7) verspricht, dass Android keine SharedPreferences
 * der App sichert. Dieser Test sucht die Dateinamen in den Quellen — wer eine
 * neue Prefs-Datei anlegt, ohne sie in allen Abschnitten auszuschliessen,
 * bekommt hier einen Fehlschlag.
 */
class BackupRulesTest {

    /** Arbeitsverzeichnis der Tests ist das Modulverzeichnis von `:app`. */
    private val sources = File("src/main/kotlin")

    private fun prefsFileNames(): Map<String, String> {
        val call = Regex("""getSharedPreferences\(\s*([^,)]+?)\s*,""")
        val names = sortedMapOf<String, String>()
        for (file in sources.walkTopDown().filter { it.extension == "kt" }) {
            val text = file.readText()
            // Wege zu einer Prefs-Datei, deren Namen dieser Test nicht kennt.
            for (other in listOf("getDefaultSharedPreferences", "preferencesDataStore", "EncryptedSharedPreferences.create", "getPreferences(")) {
                if (other in text) fail("${file.name} nutzt $other — bitte BackupRulesTest und die Backup-Regeln erweitern")
            }
            for (match in call.findAll(text)) {
                val argument = match.groupValues[1]
                val name = Regex("^\"([^\"$]+)\"$").find(argument)?.groupValues?.get(1)
                    ?: Regex("""val\s+${Regex.escape(argument)}\s*(?::\s*String)?\s*=\s*"([^"$]+)"""").find(text)?.groupValues?.get(1)
                    ?: fail("${file.name}: Prefs-Name \"$argument\" steht nicht als Konstante in derselben Datei")
                names[name] = file.name
            }
        }
        return names
    }

    private fun excludedPrefs(section: Element): Set<String> {
        val nodes = section.getElementsByTagName("exclude")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttribute("domain") == "sharedpref" }
            .map { it.getAttribute("path") }
            .toSet()
    }

    private fun root(name: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/$name")).documentElement

    @Test
    fun `jede Prefs-Datei ist in allen Backup-Abschnitten ausgeschlossen`() {
        val names = prefsFileNames()
        // Sicherheitsnetz: findet die Suche nichts, prueft der Test nichts.
        assertTrue("trailscape_prefs" in names && "trailscape.gear_and_notes" in names, "gefunden: $names")

        val extraction = root("data_extraction_rules.xml")
        val sections = mapOf(
            "backup_rules.xml" to root("backup_rules.xml"),
            "cloud-backup" to extraction.getElementsByTagName("cloud-backup").item(0) as Element,
            "device-transfer" to extraction.getElementsByTagName("device-transfer").item(0) as Element,
        )
        for ((title, section) in sections) {
            val missing = names.filterKeys { "$it.xml" !in excludedPrefs(section) }
            assertTrue(missing.isEmpty(), "$title schliesst nicht aus: $missing")
        }
        assertEquals(1, sections.values.map(::excludedPrefs).toSet().size, "die Abschnitte weichen voneinander ab")
    }
}
