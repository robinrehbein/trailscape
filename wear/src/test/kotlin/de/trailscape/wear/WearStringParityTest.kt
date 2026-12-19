package de.trailscape.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Stellt sicher, dass alle uebersetzbaren String-Ressourcen der Wear-App
 * zwischen `values/strings.xml` (Deutsch) und `values-en/strings.xml` (Englisch)
 * vollstaendig synchron sind.
 */
class WearStringParityTest {

    @Test
    fun deutschUndEnglischHabenIdentischeSchluessel() {
        val resDir = File("src/main/res")
        val deFile = File(resDir, "values/strings.xml")
        val enFile = File(resDir, "values-en/strings.xml")
        assertTrue("values/strings.xml fehlt: ${deFile.absolutePath}", deFile.isFile)
        assertTrue("values-en/strings.xml fehlt: ${enFile.absolutePath}", enFile.isFile)

        val deKeys = ladeUebersetzbareSchluessel(deFile)
        val enKeys = ladeUebersetzbareSchluessel(enFile)
        assertEquals("Fehlende/ueberzaehlige Wear-Strings zwischen DE und EN", deKeys, enKeys)
    }

    private fun ladeUebersetzbareSchluessel(file: File): Set<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val result = linkedSetOf<String>()
        for (tag in listOf("string", "plurals")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val attrs = nodes.item(i).attributes ?: continue
                val translatable = attrs.getNamedItem("translatable")?.nodeValue
                if (translatable == "false") continue
                val name = attrs.getNamedItem("name")?.nodeValue ?: continue
                result += "$tag:$name"
            }
        }
        return result
    }
}
