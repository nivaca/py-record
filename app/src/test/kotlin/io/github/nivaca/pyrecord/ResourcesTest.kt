// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que debe ir de la mano: cada texto de la ventana en inglés y en
 * español, con las mismas partes (%1$d...), y las licencias en LICENSES/
 * y en docs/THIRD-PARTY.md.
 */
package io.github.nivaca.pyrecord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ResourcesTest {
    // (las pruebas corren en app/; LICENSES/ y docs/ están un nivel más arriba)
    private val root = File("..").canonicalFile

    /** {name: text} of a strings.xml. */
    private fun strings(path: String): Map<String, String> =
        Regex("""<string name="([a-z0-9_]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(File(root, "app/src/main/res/$path").readText())
            .associate { it.groupValues[1] to it.groupValues[2] }

    @Test fun everyTextInSpanish() {
        val en = strings("values/strings.xml") - "app_name"
        val es = strings("values-es/strings.xml")
        assertEquals(en.keys, es.keys)
        // the same parts to fill in, in both
        val parts = Regex("""%\d\$[a-z]""")
        for ((k, v) in en) assertEquals(k, parts.findAll(v).map { it.value }.toSet(),
            parts.findAll(es.getValue(k)).map { it.value }.toSet())
    }

    @Test fun licencesAreListedAndShipped() {
        val thirdParty = File(root, "docs/THIRD-PARTY.md").readText()
        for (c in Licenses.components) {
            for (f in c.files) assertTrue(f, File(root, "LICENSES/$f").isFile)
            if (c.url.endsWith("/py-record")) continue
            assertTrue(c.name, thirdParty.contains(c.name))
            assertTrue(c.name, thirdParty.contains(c.version))
        }
    }
}
