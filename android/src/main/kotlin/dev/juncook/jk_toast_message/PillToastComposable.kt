package dev.juncook.jk_toast_message

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/** Điểm vào của Compose: vẽ pill nếu đang có toast. */
@Composable
internal fun PillToastHost(ctrl: PillToastController, ui: PillUiState) {
    val content = ui.content ?: return
    val style = ctrl.style
    val topInset = with(LocalDensity.current) { ui.topInsetPx.toDp() }

    // Ở giữa: ComposeView được canh giữa theo chiều dọc, padding đều hai phía.
    // Ở đỉnh: padding trên = inset + 4dp; padding dưới chừa chỗ cho bóng đổ (vùng trống này
    // không có pointerInput nên touch rơi xuống Flutter).
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                top = if (content.centered) style.shadowRoom else topInset + style.topMargin,
                bottom = style.shadowRoom,
            ),
        contentAlignment = Alignment.TopCenter,
    ) {
        val maxPillWidth = maxWidth - style.edgeMargin * 2
        val rootWidthPx = constraints.maxWidth
        // Mỗi session là một lần vào mới (animation vào chạy lại).
        key(ui.session) {
            PillToastBody(ctrl, ui, content, maxPillWidth, rootWidthPx)
        }
    }
}

/** State chuyển động / chạm của pill. */
@Stable
private class PillMotion {
    var pressed by mutableStateOf(false)
    var dragX by mutableFloatStateOf(0f)
    var dragY by mutableFloatStateOf(0f)
    var exitAlpha by mutableFloatStateOf(1f)
    var horizontal by mutableStateOf(false)
    var springJob: Job? = null

    /** Thả tay mà không đóng: spring về vị trí cũ. */
    fun springBack(scope: CoroutineScope) {
        springJob?.cancel()
        springJob = scope.launch {
            coroutineScope {
                launch {
                    animate(dragX, 0f, animationSpec = spring(0.7f, 400f)) { v, _ -> dragX = v }
                }
                launch {
                    animate(dragY, 0f, animationSpec = spring(0.7f, 400f)) { v, _ -> dragY = v }
                }
            }
            horizontal = false
        }
    }
}

@Composable
private fun PillToastBody(
    ctrl: PillToastController,
    ui: PillUiState,
    content: PillContent,
    maxPillWidth: Dp,
    rootWidthPx: Int,
) {
    val style = ctrl.style
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val motion = remember { PillMotion() }

    val dark = when (content.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }

    // ---- Animation ----
    val appear = remember { Animatable(0f) }
    val bounce = remember { Animatable(1f) }
    val backdropAlpha = remember { Animatable(0f) }
    val pressScale = animateFloatAsState(
        targetValue = if (motion.pressed) style.pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "pillPressScale",
    )
    val pressHighlight = animateFloatAsState(
        targetValue = if (motion.pressed) style.pressHighlightAlpha else 0f,
        animationSpec = tween(120),
        label = "pillPressHighlight",
    )

    // Một session không đổi vị trí (đổi vị trí thì controller dựng session mới).
    val centered = remember { content.centered }
    // Vị trí layout của pill trong window (chỉ cần đo khi ở giữa).
    var measuredTopPx by remember { mutableFloatStateOf(0f) }

    // Vào: nhô ra từ đỉnh, scale 0.6 -> 1, translateY -24 -> 0, spring hơi nảy.
    // Ở giữa: chỉ phóng nhẹ 0.85 -> 1 + fade.
    LaunchedEffect(Unit) {
        appear.animateTo(1f, spring(dampingRatio = 0.66f, stiffness = 380f))
    }

    // Thay nội dung tại chỗ: nảy scale nhẹ.
    LaunchedEffect(ui.replaceTick) {
        if (ui.replaceTick > 0) {
            bounce.animateTo(1.06f, tween(90))
            bounce.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 400f))
        }
    }

    // Backdrop fade in khi chụp xong; trong lúc chờ dùng tint đậm.
    val hasBackdrop = ui.backdrop != null
    LaunchedEffect(hasBackdrop) {
        if (hasBackdrop) backdropAlpha.animateTo(1f, tween(220)) else backdropAlpha.snapTo(0f)
    }

    // Ra: Shrink chạy ngược lại ~200ms easeIn, Fly bay theo hướng vuốt + mờ dần ~250ms.
    val exit = ui.exit
    LaunchedEffect(exit) {
        when (exit) {
            null -> Unit
            PillExit.Shrink -> {
                motion.springJob?.cancel()
                appear.animateTo(0f, tween(200, easing = FastOutLinearInEasing))
                ctrl.onExitFinished()
            }
            is PillExit.Fly -> {
                motion.springJob?.cancel()
                coroutineScope {
                    launch {
                        animate(motion.dragX, exit.dx, animationSpec = tween(250, easing = LinearOutSlowInEasing)) { v, _ ->
                            motion.dragX = v
                        }
                    }
                    launch {
                        animate(motion.dragY, exit.dy, animationSpec = tween(250, easing = LinearOutSlowInEasing)) { v, _ ->
                            motion.dragY = v
                        }
                    }
                    launch {
                        animate(motion.exitAlpha, 0f, animationSpec = tween(250)) { v, _ -> motion.exitAlpha = v }
                    }
                }
                ctrl.onExitFinished()
            }
        }
    }

    val appearOffsetPx = if (centered) 0f else with(density) { (-24).dp.toPx() }
    val startScale = if (centered) 0.85f else 0.6f
    val anchorY = if (centered) 0.5f else 0f
    val scaleProvider = { (startScale + (1f - startScale) * appear.value) * pressScale.value * bounce.value }
    val translationProvider = { Offset(motion.dragX, motion.dragY + appearOffsetPx * (1f - appear.value)) }

    val spokenText = content.spokenText
    val dismissLabel = content.dismissLabel

    Box(
        modifier = Modifier
            // Đứng TRƯỚC graphicsLayer nên không bị ảnh hưởng bởi animation.
            .onGloballyPositioned { measuredTopPx = it.positionInWindow().y }
            // pointerInput đứng TRƯỚC graphicsLayer: vùng nhận touch không bị dịch/scale theo
            // animation nên vị trí local luôn ổn định. Toast ở giữa không gắn pointerInput
            // nên touch rơi thẳng xuống Flutter.
            .then(
                if (centered) Modifier else Modifier.pillGestures(ctrl, ui, motion, scope, rootWidthPx),
            )
            .graphicsLayer {
                val s = scaleProvider()
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0.5f, anchorY)
                val t = translationProvider()
                translationX = t.x
                translationY = t.y
                val dragAlpha = if (motion.horizontal) {
                    1f - min(abs(motion.dragX) / (rootWidthPx * 0.6f), 0.7f)
                } else {
                    1f
                }
                alpha = appear.value.coerceIn(0f, 1f) * motion.exitAlpha * dragAlpha
                // Lớp 6: outer shadow qua graphicsLayer.
                shadowElevation = style.shadowElevation.toPx()
                shape = CircleShape
                clip = false
                ambientShadowColor = Color.Black.copy(alpha = style.shadowAlpha)
                spotShadowColor = Color.Black.copy(alpha = style.shadowAlpha)
            }
            .semantics(mergeDescendants = true) {
                contentDescription = spokenText
                if (!centered) {
                    role = Role.Button
                    onClick { ctrl.onTap(); true }
                    customActions = listOf(
                        CustomAccessibilityAction(dismissLabel) { ctrl.onAccessibilityDismiss(); true },
                    )
                }
            },
    ) {
        GlassBackground(
            style = style,
            dark = dark,
            snapshot = ui.backdrop,
            backdropAlpha = { backdropAlpha.value },
            pressHighlight = { pressHighlight.value },
            scale = scaleProvider,
            translation = translationProvider,
            layoutTopPx = if (centered) {
                measuredTopPx
            } else {
                with(density) { ui.topInsetPx + style.topMargin.toPx() }
            },
            anchorY = anchorY,
            rootWidthPx = rootWidthPx,
        )

        AnimatedContent(
            targetState = content,
            modifier = Modifier.widthIn(max = maxPillWidth),
            contentAlignment = Alignment.Center,
            transitionSpec = {
                (fadeIn(tween(280)) togetherWith fadeOut(tween(280)))
                    .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 0.8f, stiffness = 400f) })
            },
            label = "pillContent",
        ) { target ->
            PillRow(target, style, dark)
        }
    }
}

// ----------------------------------------------------------------------
// Gesture: MỘT handler duy nhất (không ghép nhiều detector để tránh conflict)
// ----------------------------------------------------------------------

private fun Modifier.pillGestures(
    ctrl: PillToastController,
    ui: PillUiState,
    motion: PillMotion,
    scope: CoroutineScope,
    rootWidthPx: Int,
): Modifier = pointerInput(Unit) {
    val style = ctrl.style
    val slop = viewConfiguration.touchSlop
    val dismissUpPx = style.dismissUp.toPx()
    val dismissSidePx = style.dismissSide.toPx()
    val limitPx = style.rubberLimit.toPx()
    val flingPx = style.flingVelocity.toPx()
    val flyUpExtraPx = 80.dp.toPx() + style.topMargin.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (ui.exit != null || ui.content == null) {
            // Đang chạy animation ra: bỏ qua touch này.
            waitForUpOrCancellation()
            return@awaitEachGesture
        }
        down.consume()

        motion.springJob?.cancel()
        motion.pressed = true // co về 0.96 + lớp highlight (lớp 7)
        ctrl.onTouchDown() // tạm dừng timer auto-hide

        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)

        var total = Offset.Zero
        var released = false
        var cancelled = false
        var slopped = false

        // Giai đoạn 1: chờ thả (tap), vượt slop (kéo) hoặc hết thời gian giữ (long press).
        val finishedInTime = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null) {
                    cancelled = true
                    break
                }
                // Vận tốc tính từ down.position + tổng delta, không dùng position local
                // vì view đang dịch chuyển.
                total = change.position - down.position
                tracker.addPosition(change.uptimeMillis, down.position + total)
                if (!change.pressed) {
                    released = true
                    change.consume()
                    break
                }
                if (total.getDistance() > slop) {
                    slopped = true
                    break
                }
            }
            true
        }
        val longPressed = finishedInTime == null && !cancelled && !released && !slopped

        when {
            cancelled -> {
                motion.pressed = false
                ctrl.onTouchEnd()
            }

            released -> {
                // Tap: không kéo, không long press.
                motion.pressed = false
                ctrl.onTap()
            }

            longPressed -> {
                // Giữ yên: haptic + event longPress, toast đứng yên đến khi thả tay.
                ctrl.onLongPress()
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null) break
                    change.consume()
                    if (!change.pressed) break
                }
                motion.pressed = false
                ctrl.onTouchEnd()
            }

            else -> {
                // Giai đoạn 2: kéo. Khoá trục theo hướng vượt slop đầu tiên.
                val horizontal = abs(total.x) > abs(total.y)
                motion.horizontal = horizontal
                var crossed = false

                fun updateDrag() {
                    if (horizontal) {
                        // Kéo ngang: bám tay 1:1, alpha giảm dần theo khoảng cách.
                        motion.dragX = total.x
                        motion.dragY = 0f
                    } else {
                        motion.dragX = 0f
                        motion.dragY = if (total.y < 0f) {
                            // Kéo lên: bám ngón tay 1:1.
                            total.y
                        } else {
                            // Kéo xuống: rubber-band.
                            (1f - 1f / (total.y * 0.55f / limitPx + 1f)) * limitPx
                        }
                    }
                    val past = if (horizontal) abs(total.x) > dismissSidePx else total.y < -dismissUpPx
                    if (past && !crossed) {
                        crossed = true
                        ctrl.onThresholdTick() // haptic tick đúng 1 lần khi vượt ngưỡng
                    } else if (!past) {
                        crossed = false
                    }
                }

                updateDrag()
                while (!released && !cancelled) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null) {
                        cancelled = true
                        break
                    }
                    total = change.position - down.position
                    tracker.addPosition(change.uptimeMillis, down.position + total)
                    if (!change.pressed) {
                        released = true
                    } else {
                        change.consume()
                        updateDrag()
                    }
                }

                motion.pressed = false
                val velocity = tracker.calculateVelocity()

                if (cancelled) {
                    motion.springBack(scope)
                    ctrl.onTouchEnd()
                } else if (horizontal) {
                    val flingDir = if (abs(velocity.x) > flingPx) sign(velocity.x) else 0f
                    if (abs(total.x) > dismissSidePx || flingDir != 0f) {
                        val dir = if (flingDir != 0f) flingDir else sign(total.x)
                        ctrl.onSwipeDismiss(PillExit.Fly(dx = dir * rootWidthPx, dy = 0f))
                    } else {
                        motion.springBack(scope)
                        ctrl.onTouchEnd()
                    }
                } else {
                    val flingUp = velocity.y < -flingPx
                    if (total.y < -dismissUpPx || flingUp) {
                        ctrl.onSwipeDismiss(
                            PillExit.Fly(dx = 0f, dy = -(size.height + ui.topInsetPx + flyUpExtraPx)),
                        )
                    } else {
                        motion.springBack(scope)
                        ctrl.onTouchEnd()
                    }
                }
            }
        }
    }
}

// ----------------------------------------------------------------------
// Glass
// ----------------------------------------------------------------------

/**
 * Các lớp 1–5 và 7 của kính, vẽ từ dưới lên, clip capsule. Lớp 6 (shadow) nằm ở
 * graphicsLayer của pill.
 */
@Composable
private fun BoxScope.GlassBackground(
    style: GlassStyle,
    dark: Boolean,
    snapshot: BackdropSnapshot?,
    backdropAlpha: () -> Float,
    pressHighlight: () -> Float,
    scale: () -> Float,
    translation: () -> Offset,
    layoutTopPx: Float,
    anchorY: Float,
    rootWidthPx: Int,
) {
    val tint = if (dark) style.tintDark else style.tintLight
    val fallbackTint = if (dark) style.fallbackTintDark else style.fallbackTintLight

    Box(
        modifier = Modifier
            .matchParentSize()
            .clip(CircleShape),
    ) {
        // Lớp 1: backdrop (blur + saturation) — snapshot được dịch ngược theo vị trí pill.
        if (snapshot != null) {
            BackdropLayer(
                snapshot = snapshot,
                style = style,
                alpha = backdropAlpha,
                scale = scale,
                translation = translation,
                layoutTopPx = layoutTopPx,
                anchorY = anchorY,
                rootWidthPx = rootWidthPx,
            )
        }

        // Lớp 2, 3, 4, 7
        Spacer(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    // 2. Tint: đậm khi chưa có backdrop, nhạt dần khi backdrop hiện ra.
                    drawRect(lerp(fallbackTint, tint, backdropAlpha().coerceIn(0f, 1f)))

                    // 3. Specular highlight: trắng 18% -> 0% phủ nửa trên.
                    val specularHeight = size.height * style.specularCoverage
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = style.specularTopAlpha), Color.Transparent),
                            startY = 0f,
                            endY = specularHeight,
                        ),
                        size = Size(size.width, specularHeight),
                    )

                    // 4. Inner shade: đen 0% -> 12% ở 1/3 dưới, tạo độ dày cho kính.
                    val shadeTop = size.height * (1f - style.innerShadeCoverage)
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = style.innerShadeAlpha)),
                            startY = shadeTop,
                            endY = size.height,
                        ),
                        topLeft = Offset(0f, shadeTop),
                        size = Size(size.width, size.height - shadeTop),
                    )

                    // 7. Press highlight: sáng thêm ~6% khi đang chạm.
                    val press = pressHighlight()
                    if (press > 0f) drawRect(Color.White.copy(alpha = press))
                },
        )

        // Lớp 5: rim — stroke gradient trắng 45% (trên) -> 8% (dưới).
        Spacer(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    val stroke = style.rimWidth.toPx()
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = style.rimTopAlpha),
                                Color.White.copy(alpha = style.rimBottomAlpha),
                            ),
                        ),
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius((size.height - stroke) / 2f),
                        style = Stroke(width = stroke),
                    )
                },
        )
    }
}

/**
 * Vẽ snapshot nền Flutter (đã thu nhỏ) lên làm lớp dưới cùng của pill.
 *
 * Pill bị graphicsLayer dịch/scale (kéo, animation vào/ra, press), nên snapshot phải được
 * dịch ngược để luôn khớp với nội dung thật phía sau — nhìn như kính đang trượt trên nền.
 *
 * Với local point `p` (trong pill) và window point `q`:
 *   q = L + t + o + s * (p - o)       (L: vị trí layout, t: translation, o: origin, s: scale)
 * => p = o + (q - L - t - o) / s
 */
@Composable
private fun BoxScope.BackdropLayer(
    snapshot: BackdropSnapshot,
    style: GlassStyle,
    alpha: () -> Float,
    scale: () -> Float,
    translation: () -> Offset,
    layoutTopPx: Float,
    anchorY: Float,
    rootWidthPx: Int,
) {
    val density = LocalDensity.current
    val image = remember(snapshot) { snapshot.bitmap.asImageBitmap() }
    val saturation = remember(style.saturation) {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(style.saturation) })
    }
    // Sigma Gaussian = blurRadius / 2.
    val sigma = with(density) { style.blurRadius.toPx() } / 2f
    // Lớp blur lớn hơn pill một khoảng overscan để rìa không bị clamp.
    val overscan = (sigma * 3f).toInt()

    Spacer(
        modifier = Modifier
            .matchParentSize()
            .layout { measurable, constraints ->
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val placeable = measurable.measure(Constraints.fixed(w + overscan * 2, h + overscan * 2))
                layout(w, h) { placeable.place(-overscan, -overscan) }
            }
            .graphicsLayer {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    renderEffect = BlurEffect(sigma, sigma, TileMode.Clamp)
                }
                this.alpha = alpha().coerceIn(0f, 1f)
                clip = false
            }
            .drawBehind {
                val s = scale().coerceAtLeast(0.01f)
                val t = translation()
                val pillWidth = size.width - overscan * 2f
                val layoutLeft = (rootWidthPx - pillWidth) / 2f
                val originX = pillWidth / 2f
                val originY = (size.height - overscan * 2f) * anchorY
                val kx = layoutLeft + t.x + originX
                val ky = layoutTopPx + t.y + originY

                withTransform({
                    translate(left = originX - kx / s + overscan, top = originY - ky / s + overscan)
                    scale(1f / s, 1f / s, Offset.Zero)
                }) {
                    translate(snapshot.originX.toFloat(), snapshot.originY.toFloat()) {
                        drawImage(
                            image = image,
                            dstSize = IntSize(snapshot.width, snapshot.height),
                            colorFilter = saturation,
                            filterQuality = FilterQuality.Low,
                        )
                    }
                }
            },
    )
}

// ----------------------------------------------------------------------
// Nội dung
// ----------------------------------------------------------------------

@Composable
private fun PillRow(content: PillContent, style: GlassStyle, dark: Boolean) {
    val textColor = if (dark) style.textDark else style.textLight
    val shadow = Shadow(
        color = (if (dark) Color.Black else Color.White).copy(alpha = style.textShadowAlpha),
        offset = Offset(0f, 1f),
        blurRadius = 2f,
    )

    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = style.minHeight)
            .padding(horizontal = style.horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (content.hasAvatar) {
            Avatar(content, style)
            Spacer(Modifier.width(style.avatarSpacing))
        } else if (content.icon != null) {
            Image(
                bitmap = content.icon,
                contentDescription = null,
                colorFilter = ColorFilter.tint(content.iconColor?.let { Color(it) } ?: textColor),
                modifier = Modifier.size(style.iconSize),
            )
            Spacer(Modifier.width(style.avatarSpacing))
        }
        Column(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(
                text = content.message,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = textColor,
                    fontSize = style.messageSize,
                    fontWeight = FontWeight.Medium,
                    shadow = shadow,
                ),
            )
            if (!content.subtitle.isNullOrBlank()) {
                BasicText(
                    text = content.subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = textColor.copy(alpha = style.subtitleAlpha),
                        fontSize = style.subtitleSize,
                        shadow = shadow,
                    ),
                )
            }
        }
    }
}

@Composable
private fun Avatar(content: PillContent, style: GlassStyle) {
    val bitmap = content.avatar
    Box(
        modifier = Modifier
            .size(style.avatarSize)
            .clip(CircleShape)
            .background(Color.Gray.copy(alpha = 0.35f)),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(style.avatarSize),
            )
        }
    }
}
