// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.abs
import kotlin.math.max
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * iOS's own cases, copied from `UnitTests/Fixtures/Emaki/` at 6b112a5: made-up
 * months, probe numbers and one small picture for each case.
 */
internal object EmakiFixtures {
    fun probes(name: String): List<JsonObject> =
        parse("probes.json").getValue(name).jsonArray.map { it.jsonObject }.also { check(it.isNotEmpty()) }

    private val file by lazy { parse("fixtures.json") }

    private val cases by lazy {
        file.getValue("cases").jsonArray.map { it.jsonObject }.associateBy { it.getValue("name").jsonPrimitive.content }
    }

    val names: List<String> get() = cases.keys.toList()

    fun composition(name: String): EmakiComposition {
        val entry = cases.getValue(name)
        val shared = file.getValue("months").jsonObject.getValue(entry.getValue("month").jsonPrimitive.content).jsonObject
        val month = shared + (entry["set"]?.jsonObject ?: emptyMap())
        val walks = month.getValue("walks").jsonArray.map { it.jsonObject }.toMutableList<Map<String, JsonElement>>()
        for ((index, changes) in entry["walks"]?.jsonObject ?: emptyMap()) {
            walks[index.toInt()] = walks[index.toInt()] + changes.jsonObject
        }
        val whole = month + ("walks" to JsonArray(walks.map(::JsonObject)))
        return Json.decodeFromJsonElement(
            EmakiComposition.serializer(),
            JsonObject(mapOf("scene" to entry.getValue("scene"), "month" to JsonObject(whole))),
        )
    }

    fun composition(scene: EmakiSceneKind): EmakiComposition = composition(scene.name.lowercase())

    fun reference(name: String): Bitmap = resource("reference/$name.png").use(BitmapFactory::decodeStream)

    private fun parse(path: String): JsonObject =
        Json.parseToJsonElement(resource(path).bufferedReader().use { it.readText() }).jsonObject

    private fun resource(path: String) =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("emaki/$path")) { "no emaki/$path" }
}

internal fun EmakiMonth.withWalks(change: (EmakiMonth.Walk) -> EmakiMonth.Walk): EmakiMonth = copy(walks = walks.map(change))

internal fun EmakiMonth.withWalk(index: Int, change: (EmakiMonth.Walk) -> EmakiMonth.Walk): EmakiMonth =
    copy(walks = walks.mapIndexed { at, walk -> if (at == index) change(walk) else walk })

/** The same walks over again until there are [count]. */
internal fun EmakiComposition.withWalkCount(count: Int): EmakiComposition =
    copy(month = month.copy(walks = List(count) { month.walks[it % month.walks.size].copy(index = it) }))

internal fun Bitmap.argb(): IntArray = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

internal fun paintedPixels(composition: EmakiComposition): IntArray =
    checkNotNull(EmakiPainter.paint(composition)) { "nothing was painted" }.argb()

/**
 * Compares a painting with its 100 x 150 reference picture. The two systems
 * smooth stroke edges differently, so single pixels may differ while the
 * picture is the same (`UnitTests/Emaki/EmakiPictureComparison.swift:8@6b112a5`).
 */
internal class EmakiPictureComparison(painting: Bitmap, reference: Bitmap) {
    val meanDifference: Double
    val worstDifference: Double

    init {
        check(painting.width == reference.width * 10 && painting.height == reference.height * 10)
        val actual = painting.argb()
        val expected = reference.argb()
        var total = 0.0
        var worst = 0.0
        for (y in 0 until reference.height) for (x in 0 until reference.width) for (shift in intArrayOf(16, 8, 0)) {
            var sum = 0
            for (dy in 0 until 10) for (dx in 0 until 10) {
                sum += (actual[(y * 10 + dy) * painting.width + x * 10 + dx] shr shift) and 0xFF
            }
            val wanted = (expected[y * reference.width + x] shr shift) and 0xFF
            val difference = abs(sum / 100.0 - wanted) / 255
            total += difference
            worst = max(worst, difference)
        }
        meanDifference = total / (reference.width * reference.height * 3)
        worstDifference = worst
    }
}

internal fun paintedOwners(composition: EmakiComposition): EmakiOwnerMap =
    checkNotNull(EmakiPainter.painting(composition)) { "nothing was painted" }.owners

/** Every cell of the page, row by row. */
internal fun EmakiOwnerMap.cells(): List<EmakiOwner?> =
    (0 until EmakiOwnerMap.ROWS).flatMap { row -> (0 until EmakiOwnerMap.COLUMNS).map { owner(it, row) } }
