// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** `UnitTests/Emaki/EmakiLedgerTests.swift:5@6b112a5` */
class EmakiLedgerTest {
    @get:Rule val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "emaki/ledger.json") }
    private val kept by lazy { EmakiLedgerFile(file) }

    private val sample = EmakiLedger(
        mapOf(
            330 to EmakiLedger.Entry(
                scene = EmakiSceneKind.LAKES,
                visitor = EmakiVisitor.OWL,
                walks = listOf(EmakiLedger.Seat("a", isDark = true, place = 0)),
                brush = 1,
                leftOut = setOf(EmakiAccent.GOLD),
            ),
        ),
    )

    @Test
    fun `a written ledger reads back`() {
        kept.write(sample)
        assertEquals(sample, kept.read())
        assertEquals("nothing else is left behind", listOf(file), file.parentFile?.listFiles()?.toList())
    }

    @Test
    fun `a missing or damaged file is an empty ledger`() {
        assertEquals(EmakiLedger(), kept.read())
        kept.write(sample)
        file.writeText("not a ledger")
        assertEquals(EmakiLedger(), kept.read())
    }

    @Test
    fun `delete removes the file and forgives a missing one`() {
        kept.write(sample)
        kept.delete()
        assertFalse(file.exists())
        kept.delete()
    }
}
