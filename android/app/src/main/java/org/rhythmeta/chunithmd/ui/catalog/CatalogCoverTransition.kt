package org.rhythmeta.chunithmd.ui.catalog

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.nav.transition.NavMotion
import top.yukonga.miuix.kmp.nav.transition.NavSettleSpec
import top.yukonga.miuix.kmp.nav.transition.NavTransition
import top.yukonga.miuix.kmp.nav.transition.NavTransitionScope
import top.yukonga.miuix.kmp.nav.transition.navGraphicsTransition

internal val LocalCatalogCoverTransition = staticCompositionLocalOf<CatalogCoverTransition?> { null }

/** One navigation driver owns the page container and the optional shared jacket path. */
internal class CatalogCoverTransition(
    val songId: String,
    source: Rect,
    val coverPainter: Painter?,
    private val deviceCornerRadius: Dp,
    private val isReturning: () -> Boolean = { false },
    private val navigationOrigin: () -> Offset,
) {
    var isPresented by mutableStateOf(true)
        private set
    private var source by mutableStateOf(source)
    var genericSource by mutableStateOf<SongCoverSource?>(null)
    var listSource by mutableStateOf<CatalogListTransitionSource?>(null)
    private val sourceCover: Rect get() = (genericSource?.bounds ?: listSource?.coverBounds)?.translate(-navigationOrigin()) ?: source
    private val sourceContainer: Rect get() = (genericSource?.cardBounds ?: genericSource?.bounds ?: listSource?.cardBounds)?.translate(-navigationOrigin()) ?: source
    val usesListMotion: Boolean get() = listSource != null || genericSource?.cardBounds != null
    fun genericBodyBounds(): Rect? = genericSource?.bodyBounds?.translate(-navigationOrigin())

    fun listCardBounds(): Rect? = listSource?.cardBounds?.translate(-navigationOrigin())
    fun listBadgeBounds(): Rect? = listSource?.badgeBounds?.translate(-navigationOrigin())

    fun sourceText(element: CatalogTextElement): CatalogTextAnchor? = listSource?.texts?.get(element)?.let {
        it.copy(bounds = it.bounds.translate(-navigationOrigin()))
    }

    // Both outgoing and incoming text groups share this vertical displacement. Only the jacket
    // has its own persistent path; text never travels sideways to chase individual destinations.
    fun listContentTranslation(progress: Float): Float = sourceContainer.top * (1f - progress.coerceIn(0f, 1f))

    private var navigation by mutableStateOf<NavTransitionScope?>(null)
    val hidesSource: Boolean get() = isPresented && navigation?.let {
        catalogContainerProgress(it.relativeDepth) > 0f
    } == true

    private var detailRoot: LayoutCoordinates? = null
    private var detailCover: LayoutCoordinates? = null
    private var detailViewportTop = 0f
    var detailBounds by mutableStateOf<Rect?>(null)
        private set
    private var detailCoverUnderTopBar by mutableStateOf(false)

    /**
     * The jacket image the detail page decodes for itself. It is far sharper than the list cell's
     * painter, so the flying cover draws it as soon as it is available and only falls back to
     * [coverPainter] until then — otherwise the cover stays blurry for the whole flight and snaps
     * into focus on the last frame.
     */
    var detailCoverPainter by mutableStateOf<Painter?>(null)
        private set
    val detailCoverAlpha: Float
        get() {
            val progress = navigation?.let { catalogContainerProgress(it.relativeDepth) } ?: return 1f
            if (detailBounds == null || progress >= 1f) return 1f
            return if (detailCoverUnderTopBar) coverRamp(progress, 0.82f, 0.90f) else 0f
        }

    val detailShadowAlpha: Float
        get() {
            val progress = navigation?.let { catalogContainerProgress(it.relativeDepth) } ?: return 1f
            return if (detailBounds == null) 1f else 1f - floatingCoverAlpha(progress)
        }

    fun updateDetailRoot(coordinates: LayoutCoordinates) {
        detailRoot = coordinates
        updateDetailBounds()
    }

    fun updateDetailCover(coordinates: LayoutCoordinates?, viewportTop: Float) {
        detailCover = coordinates
        detailViewportTop = viewportTop
        updateDetailBounds()
    }

    fun updateDetailCoverPainter(painter: Painter?) {
        detailCoverPainter = painter
    }

    private fun updateDetailBounds() {
        val root = detailRoot?.takeIf { it.isAttached }
        val cover = detailCover?.takeIf { it.isAttached }
        if (root == null || cover == null) {
            detailBounds = null
            detailCoverUnderTopBar = false
            return
        }
        // Measure inside the scaled page, so its animated ancestor never feeds back into the anchor.
        val bounds = root.localBoundingBoxOf(cover, clipBounds = false)
        val visible = root.localBoundingBoxOf(cover, clipBounds = true)
            .intersect(Rect(0f, 0f, root.size.width.toFloat(), root.size.height.toFloat()))
        detailBounds = bounds.takeIf { visible.width > 0f && visible.height > 0f }
        detailCoverUnderTopBar = detailBounds != null && bounds.top < detailViewportTop
    }

    fun floatingCoverAlpha(progress: Float): Float = when {
        detailBounds == null -> catalogCoverAlpha(progress)
        progress >= 1f -> 0f
        detailCoverUnderTopBar -> 1f - coverRamp(progress, 0.90f, 1f)
        else -> 1f
    }

    fun detailContentScale(pageSize: Size, bounds: Rect): Float = if (usesListMotion) {
        1f
    } else {
        maxOf(bounds.width / pageSize.width.coerceAtLeast(1f), bounds.height / pageSize.height.coerceAtLeast(1f))
    }

    fun detailContentOffset(pageSize: Size, bounds: Rect, scale: Float, progress: Float): Offset =
        if (usesListMotion) Offset(0f, listContentTranslation(progress))
        else Offset(bounds.center.x - pageSize.width * scale / 2f, bounds.top)

    fun sharedCoverBounds(target: Rect, pageSize: Size, progress: Float): Rect {
        val flightBounds = catalogSharedCoverBounds(sourceCover, target, progress)
        if (!detailCoverUnderTopBar || progress <= 0.65f) return flightBounds
        val container = bounds(pageSize, progress)
        val scale = detailContentScale(pageSize, container)
        val offset = detailContentOffset(pageSize, container, scale, progress)
        val attached = Rect(target.topLeft * scale + offset, target.bottomRight * scale + offset)
        return catalogSharedCoverBounds(flightBounds, attached, coverRamp(progress, 0.65f, 0.82f))
    }

    private fun coverRamp(progress: Float, start: Float, end: Float): Float {
        val fraction = ((progress - start) / (end - start)).coerceIn(0f, 1f)
        return fraction * fraction * (3f - 2f * fraction)
    }

    var progressBadge by mutableStateOf<CatalogProgressBadgeData?>(null)
        private set
    private var progressBadgeBounds by mutableStateOf<Rect?>(null)

    fun updateProgressBadge(badge: CatalogProgressBadgeData, boundsInRoot: Rect) {
        progressBadge = badge
        progressBadgeBounds = boundsInRoot.translate(-navigationOrigin())
    }

    fun badgeBounds(coverBounds: Rect): Rect? = progressBadgeBounds?.let { badge ->
        val scale = coverBounds.width / source.width.coerceAtLeast(1f)
        Rect(
            coverBounds.left + (badge.left - source.left) * scale,
            coverBounds.top + (badge.top - source.top) * scale,
            coverBounds.left + (badge.right - source.left) * scale,
            coverBounds.top + (badge.bottom - source.top) * scale,
        )
    }

    fun updateSource(boundsInRoot: Rect) {
        source = boundsInRoot.translate(-navigationOrigin())
    }

    fun attach(scope: NavTransitionScope) {
        navigation = scope
        isPresented = true
    }
    fun detach() {
        isPresented = false
        navigation = null
        detailRoot = null
        detailCover = null
        detailBounds = null
        detailCoverUnderTopBar = false
        detailCoverPainter = null
    }

    fun bounds(pageSize: Size, progress: Float): Rect = catalogContainerBounds(sourceContainer, pageSize, progress)
    fun fallbackCoverBounds(pageSize: Size, progress: Float): Rect = catalogContainerBounds(sourceCover, pageSize, progress)

    fun boundsCornerRadiusPx(density: Density, progress: Float): Float {
        val sourceRadius = with(density) {
            val card = genericSource?.takeIf { it.cardBounds != null }
            when {
                card != null -> card.cardCornerRadius.toPx()
                listSource != null -> 14.dp.toPx()
                else -> coverCornerRadiusPx(this)
            }
        }
        return interpolate(sourceRadius, with(density) { deviceCornerRadius.toPx() }, progress)
    }

    fun coverCornerRadiusPx(density: Density): Float = with(density) {
        val cover = genericSource
        if (cover != null) {
            // Pinch grids scale their cells outside layout; match the visible jacket's radius.
            val scale = if (cover.layoutSize.width > 0) sourceCover.width / cover.layoutSize.width else 1f
            cover.cornerRadius.toPx() * scale
        } else if (listSource != null) 12.dp.toPx() else 0f
    }

    // Both return paths use the original gesture spring; gesture commits also retain
    // release velocity while the cover, labels, badges and background settle together.
    private val returnSpec = NavSettleSpec.Spring(dampingRatio = 1f, stiffness = 700f)
    private val enterMotion = NavMotion(
        commit = returnSpec,
        programmatic = NavSettleSpec.Tween(600, CatalogEmphasizedEasing),
    )
    private val returnMotion = NavMotion(
        commit = returnSpec,
        programmatic = returnSpec,
    )

    private val visualTransition = navGraphicsTransition(
        scrim = { 0f },
    ) { scope ->
        scaleX = 1f
        scaleY = 1f
        translationX = 0f
        translationY = 0f
        alpha = 1f
        clip = false
        shape = RectangleShape
        // The catalog stays stationary. Only the covering container changes its bounds.
        if (scope.relativeDepth <= 0f) {
            val progress = catalogContainerProgress(scope.relativeDepth)
            // At the exact handoff frame the real tile owns all drawing, including its badges.
            // The source reads this same entry's progress, not the root's animation lifecycle.
            alpha = if (progress > 0f) 1f else 0f
            scope.gesture?.let { gesture ->
                translationY = catalogContainerDragOffset(gesture.touchY - gesture.initialTouchY, progress)
            }
            clip = progress < 1f
            val sourceRadius = boundsCornerRadiusPx(scope.density, 0f)
            val radius = boundsCornerRadiusPx(scope.density, progress)
            shape = CoverContainerShape(bounds(size, progress),
                if (usesListMotion) radius else radius.coerceAtLeast(sourceRadius))
        }
    }

    val transition: NavTransition = object : NavTransition by visualTransition {
        // Read the target stack when the driver resolves its motion, before entry scopes update.
        override val motion: NavMotion get() = if (isReturning()) returnMotion else enterMotion
    }
}

internal fun catalogContainerProgress(relativeDepth: Float): Float = (1f + relativeDepth).coerceIn(0f, 1f)

internal fun catalogContainerBounds(source: Rect, pageSize: Size, progress: Float): Rect {
    val fraction = progress.coerceIn(0f, 1f)
    return Rect(
        interpolate(source.left, 0f, fraction),
        interpolate(source.top, 0f, fraction),
        interpolate(source.right, pageSize.width, fraction),
        interpolate(source.bottom, pageSize.height, fraction),
    )
}

// The cover finishes fading before detail content appears; reversing progress reverses the phases.
internal fun catalogCoverAlpha(progress: Float): Float = 1f - ((progress - 0.10f) / 0.18f).coerceIn(0f, 1f)

/**
 * Opacity of the shadow under the cover that flies between the list and the detail page.
 *
 * The source cover casts no shadow and the jacket is fully shadowed once it is at rest, so the
 * shadow deepens together with the growing cover instead of appearing at full strength: the curve
 * is a smoothstep that settles at 1 shortly before the hand-off to the jacket's own shadow, which
 * keeps both ends of the ramp free of a visible step.
 */
internal fun catalogCoverShadowAlpha(progress: Float): Float {
    val fraction = (progress.coerceIn(0f, 1f) / CatalogCoverShadowSettle).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}

private const val CatalogCoverShadowSettle = 0.85f
internal fun catalogDetailAlpha(progress: Float): Float = ((progress - 0.28f) / 0.28f).coerceIn(0f, 1f)

internal fun catalogContainerDragOffset(deltaY: Float, progress: Float): Float {
    val fraction = progress.coerceIn(0f, 1f)
    return deltaY * 0.35f * 4f * fraction * (1f - fraction)
}

private data class CoverContainerShape(val bounds: Rect, val cornerRadius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(bounds, CornerRadius(cornerRadius.coerceIn(0f, bounds.minDimension / 2f))))
}

/** Square endpoints keep the jacket proportional throughout both directions of the same path. */
internal fun catalogSharedCoverBounds(source: Rect, target: Rect, progress: Float): Rect {
    val fraction = progress.coerceIn(0f, 1f)
    return Rect(
        interpolate(source.left, target.left, fraction),
        interpolate(source.top, target.top, fraction),
        interpolate(source.right, target.right, fraction),
        interpolate(source.bottom, target.bottom, fraction),
    )
}

// Returning: begin at halfway, reach full opacity before handing drawing back to the tile.
// The same curve naturally fades the badge out on entry and during a cancelled back gesture.
internal fun catalogProgressBadgeAlpha(progress: Float): Float = ((0.5f - progress) / 0.25f).coerceIn(0f, 1f)
