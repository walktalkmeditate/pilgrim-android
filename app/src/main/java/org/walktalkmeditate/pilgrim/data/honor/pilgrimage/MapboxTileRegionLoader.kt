// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.honor.pilgrimage

import android.content.res.Resources
import android.os.Looper
import androidx.annotation.MainThread
import com.mapbox.bindgen.Expected
import com.mapbox.bindgen.Value
import com.mapbox.common.Cancelable
import com.mapbox.common.NetworkRestriction
import com.mapbox.common.TileRegion
import com.mapbox.common.TileRegionError
import com.mapbox.common.TileRegionErrorType
import com.mapbox.common.TileRegionLoadOptions
import com.mapbox.common.TileStore
import com.mapbox.common.TilesetDescriptor
import com.mapbox.geojson.MultiPolygon
import com.mapbox.geojson.Point
import com.mapbox.maps.GlyphsRasterizationMode
import com.mapbox.maps.OfflineManager
import com.mapbox.maps.Style
import com.mapbox.maps.StylePack
import com.mapbox.maps.StylePackError
import com.mapbox.maps.StylePackErrorType
import com.mapbox.maps.StylePackLoadOptions
import com.mapbox.maps.TilesetDescriptorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The one file that speaks to Mapbox's offline API (iOS `MapboxTileRegionLoader`,
 * `MapboxTileRegionLoader.swift@7c200bf`, spec D C3). Everything above it
 * talks in [TileRegionRequest] and [TileRegionSummary]; what it knows of the
 * store between reads is [TileStoreCache].
 *
 * **The store** is Mapbox's default, `TileStore.create()` under
 * `files/.mapbox/`, the store the map already reads in its default
 * READ_ONLY mode, so no map option is written (owner decision 2026-10-06,
 * C3 §2.3, §3.1). The backup rules keep `.mapbox/` out of a device transfer.
 *
 * **First use.** Building the loader makes no Mapbox object, so a graph
 * built in `:tracker` or with the flag off opens nothing. The store, the
 * offline manager and both descriptors are made by the first call, on the
 * main thread, and held for the process; that call also starts the first
 * store read, as iOS's `init` does (C3 §8.2).
 *
 * **One thread.** Every method is main-only, checked at entry: the offline
 * manager is `@MainThread`, and calling it from another thread is undefined
 * rather than an exception. Every SDK callback arrives on a Mapbox worker
 * thread and does one thing there: post itself to the main thread through
 * [scope], so a hop that throws reaches the scope's handler instead of
 * taking down the UI process (C3 §8.2, §C2.12 point 6).
 *
 * Errors map by type only (C3 §9.2). A load's progress is never reported:
 * its one caller, the tiles manager, passes iOS's no-op for it.
 *
 * A Mapbox call that throws is a failed answer, still posted, never a throw
 * to the caller: a read's half, a load's failure, a removal that does
 * nothing. A store that can't open answers as an empty, unread one: no
 * regions, no packs, a refresh drained, a load failed, the first answer
 * `FAILED`; every call tries the open again. Any non-cancellation
 * `Throwable` counts, since a device whose Mapbox natives didn't load throws
 * an `Error` there: Mapbox's startup swallows the failure, and the next
 * Mapbox class to load retries it and throws. What was thrown goes to the
 * scope's handler, which logs it, since nothing in this package does.
 */
class MapboxTileRegionLoader internal constructor(
    private val scope: CoroutineScope,
    /** The first Mapbox object a call makes; a test's throws, as a device's does when Mapbox can't initialize. */
    private val makeOfflineManager: () -> OfflineManager = { OfflineManager() },
) : TileRegionLoading {

    private class MapboxObjects(val store: TileStore, val offline: OfflineManager, val descriptors: List<TilesetDescriptor>)

    private var opened: MapboxObjects? = null

    /** The entry failure the scope's handler last heard, by its `toString()`. */
    private var lastEntryFailure: String? = null

    private val cache = TileStoreCache(startRead = ::read)

    /** Removals the store hasn't answered yet, and whether a release waits for them. */
    private var pendingRemovals = 0
    private var releaseWaits = false

    init {
        require(scope.coroutineContext[CoroutineExceptionHandler] != null) {
            "the tiles scope needs an exception handler, or a failed hop crashes the UI process"
        }
    }

    override var onChange: ((TileStoreChange) -> Unit)?
        get() = cache.onChange
        set(value) {
            cache.onChange = value
        }

    @MainThread
    override fun hasStylePack(pack: StylePackRequest): Boolean {
        mapboxCall { open() } ?: return false
        return cache.hasStylePack(pack)
    }

    @MainThread
    override fun loadStylePack(pack: StylePackRequest, completion: (TileLoadResult<Unit>) -> Unit): TileLoadHandle =
        startLoad(completion) {
            open().offline.loadStylePack(styleUri(pack), stylePackLoadOptions()) { answer ->
                onMain {
                    if (answer.value != null) {
                        cache.packLoaded(pack, completion)
                    } else {
                        completion(TileLoadResult.Failure(answer.error?.let { mapped(it) } ?: TileRegionLoadingError.FAILED))
                    }
                }
            }
        }

    @MainThread
    override fun loadRegion(
        request: TileRegionRequest,
        progress: (completed: Long, required: Long) -> Unit,
        completion: (TileLoadResult<TileRegionSummary>) -> Unit,
    ): TileLoadHandle = startLoad(completion) {
        val mapbox = open()
        mapbox.store.loadTileRegion(request.id, regionLoadOptions(request, mapbox.descriptors)) { answer ->
            onMain {
                val region = answer.value
                if (region != null) {
                    // The request's hash, not a metadata read-back: it is what the load was given.
                    cache.regionLoaded(summary(region, request.corridorHash), completion)
                } else {
                    completion(TileLoadResult.Failure(answer.error?.let { mapped(it) } ?: TileRegionLoadingError.FAILED))
                }
            }
        }
    }

    @MainThread
    override fun regions(): List<TileRegionSummary> {
        mapboxCall { open() } ?: return emptyList()
        return cache.regions()
    }

    @MainThread
    override fun refreshRegions(completion: () -> Unit) {
        mapboxCall(completion) { open() } ?: return
        cache.refreshRegions(completion)
    }

    /** Fire-and-forget to the caller: a load of the same id still pending fails as cancelled. */
    @MainThread
    override fun removeRegion(id: String) {
        removing { answered -> open().store.removeTileRegion(id) { answered() } } ?: return
        cache.regionRemoved(id)
    }

    /**
     * The store moves a removed region's tiles to its ambient cache, which
     * has no limit, so clearing that is what frees them. It waits for the
     * removals, or it would clear the cache before they reach it.
     */
    @MainThread
    override fun releaseRemoved() {
        checkMainThread()
        releaseWaits = true
        releaseOnceRemoved()
    }

    @MainThread
    override fun removeStylePacks() {
        for (pack in StylePackRequest.entries) {
            removing { answered -> open().offline.removeStylePack(styleUri(pack)) { answered() } } ?: return
        }
        cache.packsRemoved()
    }

    /** A removal's SDK call, counted until the store answers it; null when the call threw. */
    private fun removing(call: (answered: () -> Unit) -> Unit): Unit? {
        val started = mapboxCall {
            call {
                onMain {
                    pendingRemovals -= 1
                    releaseOnceRemoved()
                }
            }
        }
        if (started != null) pendingRemovals += 1
        return started
    }

    private fun releaseOnceRemoved() {
        if (!releaseWaits || pendingRemovals > 0) return
        releaseWaits = false
        mapboxCall { open().store.clearAmbientCache { } }
    }

    @MainThread
    override fun firstAnswer(completion: (TileStoreRead) -> Unit) {
        mapboxCall({ completion(TileStoreRead.FAILED) }) { open() } ?: return
        cache.firstAnswer(completion)
    }

    /** A load's entry: a failed load when the SDK call throws, with nothing to cancel. */
    private fun <T> startLoad(completion: (TileLoadResult<T>) -> Unit, start: () -> Cancelable): TileLoadHandle {
        val cancelable = mapboxCall({ completion(TileLoadResult.Failure(TileRegionLoadingError.FAILED)) }, start)
            ?: return NOT_STARTED
        return TileLoadHandle(cancelable::cancel)
    }

    /**
     * An entry's Mapbox work, from the open to the SDK call it makes: its
     * value, or null when it threw. Then the failure is rethrown in [scope],
     * unless it is the one last rethrown from here, so a store failing alike
     * on every call is logged once, and [answer], the caller's failed
     * answer, runs posted behind it, the last step.
     */
    private fun <T : Any> mapboxCall(answer: (() -> Unit)? = null, call: () -> T): T? {
        checkMainThread()
        return try {
            call()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            val heard = failure.toString()
            if (heard != lastEntryFailure) {
                lastEntryFailure = heard
                onMain { throw failure }
            }
            if (answer != null) onMain(answer)
            null
        }
    }

    private fun open(): MapboxObjects {
        opened?.let { return it }
        val offline = makeOfflineManager()
        val descriptors = descriptorOptions(Resources.getSystem().displayMetrics.density).map(offline::createTilesetDescriptor)
        return MapboxObjects(TileStore.create(), offline, descriptors).also {
            opened = it
            cache.refresh()
        }
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "the tile region loader is main-thread only" }
    }

    /**
     * The regions and the packs, each answered on a worker thread and hopped
     * back. A request the SDK refuses outright is that half's failed answer,
     * still posted, so a waiter is never answered before its call returns.
     */
    private fun read(token: Int) {
        val mapbox = checkNotNull(opened) { "a store read before the store opened" }
        readCall(failed = { cache.regionsAnswered(token, null) }) {
            mapbox.store.getAllTileRegions { answer ->
                onMain {
                    val regions = answer.value
                    if (regions == null) cache.regionsAnswered(token, null) else readMetadata(mapbox.store, token, regions)
                }
            }
        }
        readCall(failed = { cache.packsAnswered(token, null) }) {
            mapbox.offline.getAllStylePacks { answer ->
                // A failed packs read is hopped too, unlike iOS's, so the first answer hears it (C3 §7).
                onMain { cache.packsAnswered(token, answer.value?.let(::presentPacks)) }
            }
        }
    }

    /**
     * One metadata read per region, issued from the main thread and each
     * answer hopped back to it, so the count needs no lock; the generation
     * is checked once, when the last lands (C3 §6.4).
     */
    private fun readMetadata(store: TileStore, token: Int, regions: List<TileRegion>) {
        if (regions.isEmpty()) {
            cache.regionsAnswered(token, emptyList())
            return
        }
        val summaries = ArrayList<TileRegionSummary>(regions.size)
        // On a throw the count can no longer reach the list's size, so the failure is the read's only answer.
        readCall(failed = { cache.regionsAnswered(token, null) }) {
            for (region in regions) {
                store.getTileRegionMetadata(region.id) { metadata ->
                    onMain {
                        summaries += summary(region, metadata)
                        if (summaries.size == regions.size) cache.regionsAnswered(token, summaries)
                    }
                }
            }
        }
    }

    /**
     * A store read's SDK call, which no entry asked for, so every failure is
     * sent: it reaches the scope's handler first, then [failed] runs, posted
     * behind it, so a completion is still the last step.
     */
    private inline fun readCall(noinline failed: () -> Unit, call: () -> Unit) {
        try {
            call()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            onMain { throw failure }
            onMain(failed)
        }
    }

    /** iOS's `DispatchQueue.main.async`: always enqueued behind what the main thread already holds, never run inline. */
    private fun onMain(block: () -> Unit) {
        scope.launch(Dispatchers.Main) { block() }
    }

    /** What `onChange(REGIONS)` speaks for: which regions exist, whether each is done, and which corridor it was loaded for. */
    internal data class SettledRegion(val id: String, val isComplete: Boolean, val corridorHash: String?)

    companion object {

        /** A load the SDK never took: its failed answer is already posted, and there is nothing to cancel. */
        private val NOT_STARTED = TileLoadHandle {}

        /** From the pinned constant rather than the SDK's default, which agrees today and is exactly what gets "fixed". */
        internal val glyphsRasterizationMode: GlyphsRasterizationMode
            get() = if (PilgrimageTilesDescriptors.RASTERIZES_IDEOGRAPHS_LOCALLY) {
                GlyphsRasterizationMode.IDEOGRAPHS_RASTERIZED_LOCALLY
            } else {
                GlyphsRasterizationMode.NO_GLYPHS_RASTERIZED_LOCALLY
            }

        /** The map's own two styles: the descriptors, the pack loads and the pack filter all key on these. */
        internal fun styleUri(pack: StylePackRequest): String = when (pack) {
            StylePackRequest.LIGHT -> Style.LIGHT
            StylePackRequest.DARK -> Style.DARK
        }

        /**
         * The two descriptors every region is loaded with, light then dark,
         * at the streets band. No `tilesets`: the styles' composite source
         * already carries Streets and terrain-v2, and no DEM is saved. No
         * style pack either; the packs load on their own. [pixelRatio] is
         * the screen density, the value iOS's SDK fills in (C3-3); with
         * all-vector styles it changes no download.
         */
        internal fun descriptorOptions(pixelRatio: Float): List<TilesetDescriptorOptions> = StylePackRequest.entries.map { pack ->
            TilesetDescriptorOptions.Builder()
                .styleURI(styleUri(pack))
                .minZoom(PilgrimageTilesDescriptors.STREETS_ZOOM.first.toByte())
                .maxZoom(PilgrimageTilesDescriptors.STREETS_ZOOM.last.toByte())
                .pixelRatio(pixelRatio)
                .build()
        }

        /** The glyph mode set explicitly, since the builder leaves it unset; nothing else. */
        internal fun stylePackLoadOptions(): StylePackLoadOptions =
            StylePackLoadOptions.Builder().glyphsRasterizationMode(glyphsRasterizationMode).build()

        /**
         * One polygon per convex part, longitude first, in the rings' own
         * order; the store unions them when it tiles. Cellular is allowed,
         * as on iOS, and set so the test can pin it.
         */
        internal fun regionLoadOptions(request: TileRegionRequest, descriptors: List<TilesetDescriptor>): TileRegionLoadOptions =
            TileRegionLoadOptions.Builder()
                .geometry(MultiPolygon.fromLngLats(request.rings.map { ring -> listOf(ring.map { Point.fromLngLat(it.lon, it.lat) }) }))
                .descriptors(descriptors)
                .metadata(Value.valueOf(hashMapOf(TileRegionSummary.CORRIDOR_HASH_KEY to Value.valueOf(request.corridorHash))))
                .acceptExpired(request.acceptExpired)
                .networkRestriction(NetworkRestriction.NONE)
                .build()

        internal fun mapped(error: TileRegionError): TileRegionLoadingError = when (error.type) {
            TileRegionErrorType.DISK_FULL -> TileRegionLoadingError.DISK_FULL
            TileRegionErrorType.TILE_COUNT_EXCEEDED -> TileRegionLoadingError.TILE_COUNT_EXCEEDED
            TileRegionErrorType.CANCELED -> TileRegionLoadingError.CANCELLED
            TileRegionErrorType.DOES_NOT_EXIST, TileRegionErrorType.TILESET_DESCRIPTOR, TileRegionErrorType.OTHER ->
                TileRegionLoadingError.FAILED
        }

        /** A cancelled pack is a failure, not a cancel, as iOS maps it (C3-2); the walker reads the same line either way. */
        internal fun mapped(error: StylePackError): TileRegionLoadingError = when (error.type) {
            StylePackErrorType.DISK_FULL -> TileRegionLoadingError.DISK_FULL
            StylePackErrorType.CANCELED, StylePackErrorType.DOES_NOT_EXIST, StylePackErrorType.OTHER ->
                TileRegionLoadingError.FAILED
        }

        /** A read's region: the snapshot's counts and bytes, with the hash its metadata holds. */
        internal fun summary(region: TileRegion, metadata: Expected<TileRegionError, Value>): TileRegionSummary =
            summary(region, corridorHash(metadata))

        internal fun summary(region: TileRegion, corridorHash: String): TileRegionSummary = TileRegionSummary(
            id = region.id,
            completedResourceCount = region.completedResourceCount,
            requiredResourceCount = region.requiredResourceCount,
            completedResourceSize = region.completedResourceSize,
            metadata = mapOf(TileRegionSummary.CORRIDOR_HASH_KEY to corridorHash),
        )

        /** `""`, never null, for a failed read, a value that isn't an object, or one with no hash string, as iOS's `try?` and `as?` give. */
        internal fun corridorHash(metadata: Expected<TileRegionError, Value>): String {
            val fields = metadata.value?.contents as? Map<*, *>
            return (fields?.get(TileRegionSummary.CORRIDOR_HASH_KEY) as? Value)?.contents as? String ?: ""
        }

        /** An interrupted pack persists and still names its style, so only a complete one counts, by the regions' rule. */
        internal fun presentPacks(packs: List<StylePack>): Set<StylePackRequest> {
            val complete = packs.filter { isComplete(it.completedResourceCount, it.requiredResourceCount) }.map { it.styleURI }.toSet()
            return StylePackRequest.entries.filter { styleUri(it) in complete }.toSet()
        }

        /** Counts and bytes move on every progress tick of a save and are left out, so a reader that reloads on a signal never spins. */
        internal fun settled(regions: List<TileRegionSummary>): List<SettledRegion> =
            regions.map { SettledRegion(it.id, it.isComplete, it.corridorHash) }

        /** iOS's static, which its ported test reads; the rule itself is `TileRegionLoading.kt`'s, the package's one. */
        internal fun isComplete(completed: Long, required: Long): Boolean =
            org.walktalkmeditate.pilgrim.data.honor.pilgrimage.isComplete(completed, required)
    }
}
