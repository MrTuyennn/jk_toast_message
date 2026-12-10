package dev.juncook.jk_toast_message

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.roundToInt

/** Kiểu đóng toast, quyết định animation ra. */
internal sealed interface PillExit {
    /** Thu lên đỉnh (timeout / tap / programmatic), ~200ms easeIn. */
    data object Shrink : PillExit

    /** Bay tiếp theo hướng vuốt tới (dx, dy) px rồi mờ dần ~250ms. */
    data class Fly(val dx: Float, val dy: Float) : PillExit
}

/** Nội dung một lần `show()`. */
@Stable
internal class PillContent(
    val id: Int,
    val message: String,
    val subtitle: String?,
    val avatarBytes: ByteArray?,
    val avatarUrl: String?,
    iconBytes: ByteArray?,
    /** ARGB; `null` = cùng màu chữ. */
    val iconColor: Int?,
    /** Hiện giữa màn hình, chỉ để xem (không gesture). */
    val centered: Boolean,
    val durationMs: Long,
    val haptic: Boolean,
    val dismissOnTap: Boolean,
    val liveBackdrop: Boolean,
    val theme: String,
    val dismissLabel: String,
) {
    /** Avatar đã decode (quan sát được để Compose tự recompose khi tải xong). */
    var avatar by mutableStateOf<ImageBitmap?>(null)
    var avatarJob: Job? = null

    /** PNG nhỏ (96px) nên decode ngay. */
    val icon: ImageBitmap? =
        iconBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }

    val hasAvatar: Boolean get() = avatarBytes != null || avatarUrl != null

    val spokenText: String
        get() = if (subtitle.isNullOrBlank()) message else "$message. $subtitle"
}

/** State mà Compose quan sát. */
@Stable
internal class PillUiState {
    var content by mutableStateOf<PillContent?>(null)
    var session by mutableIntStateOf(0)
    var exit by mutableStateOf<PillExit?>(null)
    var replaceTick by mutableIntStateOf(0)
    var backdrop by mutableStateOf<BackdropSnapshot?>(null)
    var topInsetPx by mutableIntStateOf(0)
}

/**
 * State machine của toast trên Android. Compose chỉ lo render và gửi sự kiện
 * gesture lên đây; timer, hàng đợi, backdrop, view gắn vào window đều nằm ở đây.
 *
 * Tất cả hàm phải được gọi trên main thread.
 */
internal class PillToastController(
    private val emit: (type: String, id: Int, reason: String?) -> Unit,
) {
    val style = GlassStyle()
    val ui = PillUiState()

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val capturer = BackdropCapturer(handler)

    private var activity: Activity? = null
    private var composeView: ComposeView? = null
    private var lifecycleOwner: PillLifecycleOwner? = null
    private var ownersOnDecor = false

    private var pending: PillContent? = null
    private var exitReason = "programmatic"

    // ---- Timer ----
    private var deadlineMs = 0L
    private var remainingMs = 0L
    private val timeoutRunnable = Runnable { beginDismiss("timeout", PillExit.Shrink) }

    // ---- Backdrop ----
    private var captureGeneration = 0
    private var capturing = false
    private val refreshRunnable = Runnable {
        if (ui.content != null && ui.exit == null) {
            if (capturing) scheduleRefresh() else requestBackdrop()
        }
    }

    // ------------------------------------------------------------------
    // Activity
    // ------------------------------------------------------------------

    fun attach(activity: Activity) {
        this.activity = activity
    }

    /** Mất activity: gỡ view, dừng refresh, trả `unavailable` cho mọi toast. */
    fun detach() {
        val current = ui.content
        val queued = pending
        pending = null
        cancelTimer()
        handler.removeCallbacks(refreshRunnable)
        captureGeneration++
        capturing = false

        current?.let {
            it.avatarJob?.cancel()
            emit("dismissed", it.id, "unavailable")
        }
        queued?.let { emit("dismissed", it.id, "unavailable") }

        ui.content = null
        ui.exit = null
        releaseBackdrop()
        removeView()
        activity = null
    }

    /** Engine bị huỷ. */
    fun destroy() {
        detach()
        scope.cancel()
    }

    // ------------------------------------------------------------------
    // API
    // ------------------------------------------------------------------

    fun show(content: PillContent) {
        if (activity == null) {
            emit("dismissed", content.id, "unavailable")
            return
        }
        when {
            ui.content == null -> present(content)
            ui.exit != null -> {
                // Đang chạy animation đóng: chỉ giữ 1 pending.
                pending?.let { emit("dismissed", it.id, "replaced") }
                pending = content
            }
            ui.content?.centered != content.centered -> {
                // Đổi vị trí: không thay tại chỗ, dựng toast mới ở vị trí mới.
                ui.content?.let {
                    it.avatarJob?.cancel()
                    emit("dismissed", it.id, "replaced")
                }
                handler.removeCallbacks(refreshRunnable)
                present(content)
            }
            else -> replace(content)
        }
    }

    fun dismiss() {
        pending?.let {
            pending = null
            emit("dismissed", it.id, "programmatic")
        }
        if (ui.content != null && ui.exit == null) beginDismiss("programmatic", PillExit.Shrink)
    }

    // ------------------------------------------------------------------
    // Sự kiện từ Compose
    // ------------------------------------------------------------------

    fun onTouchDown() {
        pauseTimer()
    }

    /** Thả tay mà không đóng toast: timer chạy tiếp với thời gian còn lại (tối thiểu 1s). */
    fun onTouchEnd() {
        if (ui.exit == null) resumeTimer()
    }

    fun onTap() {
        val content = ui.content ?: return
        if (ui.exit != null) return
        emit("tap", content.id, null)
        if (content.dismissOnTap) beginDismiss("tap", PillExit.Shrink) else resumeTimer()
    }

    fun onLongPress() {
        val content = ui.content ?: return
        haptic(HapticFeedbackConstants.LONG_PRESS)
        emit("longPress", content.id, null)
    }

    fun onThresholdTick() {
        haptic(
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
            else HapticFeedbackConstants.CLOCK_TICK,
        )
    }

    fun onSwipeDismiss(exit: PillExit.Fly) {
        beginDismiss("swipe", exit)
    }

    fun onAccessibilityDismiss() {
        beginDismiss("tap", PillExit.Shrink)
    }

    /** Compose gọi khi animation ra kết thúc. */
    fun onExitFinished() {
        // Có thể đang chạy trong coroutine của chính composition bị gỡ, nên post.
        handler.post { finishExit() }
    }

    // ------------------------------------------------------------------
    // State machine
    // ------------------------------------------------------------------

    private fun present(content: PillContent) {
        val act = activity ?: return
        ensureView(act, content.centered)

        releaseBackdrop()
        ui.replaceTick = 0
        ui.exit = null
        ui.session++
        ui.content = content

        loadAvatar(content)
        if (content.haptic) haptic(HapticFeedbackConstants.VIRTUAL_KEY)
        announce(content)
        startTimer(effectiveDuration(content.durationMs))
        requestBackdrop()
    }

    private fun replace(content: PillContent) {
        val old = ui.content ?: return
        emit("dismissed", old.id, "replaced")
        old.avatarJob?.cancel()

        ui.content = content
        ui.replaceTick++

        loadAvatar(content)
        if (content.haptic) haptic(HapticFeedbackConstants.VIRTUAL_KEY)
        announce(content)
        startTimer(effectiveDuration(content.durationMs))
        requestBackdrop()
    }

    private fun beginDismiss(reason: String, exit: PillExit) {
        if (ui.content == null || ui.exit != null) return
        cancelTimer()
        // Dừng refresh khi đang chạy animation ra.
        handler.removeCallbacks(refreshRunnable)
        exitReason = reason
        ui.exit = exit
    }

    private fun finishExit() {
        val content = ui.content ?: return
        if (ui.exit == null) return

        content.avatarJob?.cancel()
        releaseBackdrop()
        captureGeneration++
        capturing = false
        ui.content = null
        ui.exit = null
        emit("dismissed", content.id, exitReason)

        val next = pending
        pending = null
        if (next != null && activity != null) {
            present(next)
        } else {
            next?.let { emit("dismissed", it.id, "unavailable") }
            removeView()
        }
    }

    // ------------------------------------------------------------------
    // Timer
    // ------------------------------------------------------------------

    private fun startTimer(durationMs: Long) {
        handler.removeCallbacks(timeoutRunnable)
        remainingMs = max(durationMs, 1000L)
        deadlineMs = SystemClock.uptimeMillis() + remainingMs
        handler.postDelayed(timeoutRunnable, remainingMs)
    }

    private fun pauseTimer() {
        handler.removeCallbacks(timeoutRunnable)
        remainingMs = max(0L, deadlineMs - SystemClock.uptimeMillis())
    }

    private fun resumeTimer() {
        if (ui.content == null) return
        handler.removeCallbacks(timeoutRunnable)
        remainingMs = max(remainingMs, 1000L)
        deadlineMs = SystemClock.uptimeMillis() + remainingMs
        handler.postDelayed(timeoutRunnable, remainingMs)
    }

    private fun cancelTimer() {
        handler.removeCallbacks(timeoutRunnable)
    }

    /** Tôn trọng cài đặt thời gian chờ accessibility (TalkBack...). */
    private fun effectiveDuration(durationMs: Long): Long {
        val manager = activity?.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return durationMs
        return if (Build.VERSION.SDK_INT >= 29) {
            manager.getRecommendedTimeoutMillis(
                durationMs.toInt(),
                AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
            ).toLong()
        } else if (manager.isEnabled && manager.isTouchExplorationEnabled) {
            max(durationMs * 2, 5000L)
        } else {
            durationMs
        }
    }

    // ------------------------------------------------------------------
    // View
    // ------------------------------------------------------------------

    private fun layoutParams(centered: Boolean) = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        if (centered) Gravity.CENTER_VERTICAL else Gravity.TOP,
    )

    @OptIn(ExperimentalComposeUiApi::class)
    private fun ensureView(act: Activity, centered: Boolean) {
        val existing = composeView
        if (existing != null && existing.isAttachedToWindow) {
            existing.layoutParams = layoutParams(centered)
            updateInsets(ViewCompat.getRootWindowInsets(act.window.decorView))
            return
        }
        removeView()

        val decor = act.window.decorView as ViewGroup
        val owner = PillLifecycleOwner()
        val view = ComposeView(act)

        // Gắn owner ngay trên ComposeView.
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        // Recomposer RIÊNG cho view này, huỷ cùng owner. Không dùng recomposer chung của
        // cửa sổ: nó được cache trên decorView, nên `show()` ngay sau khi toast trước
        // đóng sẽ nhận lại recomposer đã huỷ => toast không vẽ và không bao giờ đóng.
        view.setParentCompositionContext(
            view.createLifecycleAwareWindowRecomposer(lifecycle = owner.lifecycle),
        )

        // Compose lấy recomposer theo "root" của cửa sổ (decorView, vì view không nằm
        // dưới android.R.id.content). FlutterActivity không set owner cho decorView
        // nên bổ sung nếu thiếu, và gỡ lại khi xong.
        if (decor.findViewTreeLifecycleOwner() == null &&
            decor.findViewTreeSavedStateRegistryOwner() == null
        ) {
            decor.setViewTreeLifecycleOwner(owner)
            decor.setViewTreeSavedStateRegistryOwner(owner)
            ownersOnDecor = true
        }

        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            updateInsets(insets)
            insets
        }
        view.setContent { PillToastHost(this, ui) }

        decor.addView(view, layoutParams(centered))
        composeView = view
        lifecycleOwner = owner
        updateInsets(ViewCompat.getRootWindowInsets(decor))
    }

    private fun updateInsets(insets: WindowInsetsCompat?) {
        val bars = insets?.getInsets(
            WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout(),
        )
        val top = bars?.top ?: 0
        if (ui.topInsetPx != top) ui.topInsetPx = top
    }

    /** Gỡ view bằng Handler.post vì có thể đang được gọi từ coroutine của chính composition đó. */
    private fun removeView() {
        val view = composeView ?: return
        val owner = lifecycleOwner
        val decorHadOwners = ownersOnDecor
        composeView = null
        lifecycleOwner = null
        ownersOnDecor = false

        handler.post {
            val parent = view.parent as? ViewGroup
            parent?.removeView(view)
            if (decorHadOwners) {
                val decor = parent ?: (view.rootView as? ViewGroup)
                decor?.setViewTreeLifecycleOwner(null)
                decor?.setViewTreeSavedStateRegistryOwner(null)
            }
            owner?.destroy()
        }
    }

    private fun haptic(kind: Int) {
        composeView?.performHapticFeedback(kind)
    }

    @Suppress("DEPRECATION")
    private fun announce(content: PillContent) {
        val manager = activity?.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        if (manager?.isEnabled == true && manager.isTouchExplorationEnabled) {
            composeView?.announceForAccessibility(content.spokenText)
        }
    }

    // ------------------------------------------------------------------
    // Backdrop
    // ------------------------------------------------------------------

    private fun dp(value: Float): Int {
        val density = activity?.resources?.displayMetrics?.density ?: 1f
        return (value * density + 0.5f).toInt()
    }

    /** Chụp lại nền Flutter. Gọi lúc show, khi thay nội dung, và định kỳ nếu `liveBackdrop`. */
    private fun requestBackdrop() {
        val act = activity ?: return
        val generation = ++captureGeneration
        capturing = true

        // Chỉ chụp dải màn hình quanh vị trí pill.
        val regionTop: Int
        val regionBottom: Int
        if (ui.content?.centered == true) {
            val middle = act.window.decorView.height / 2
            val half = dp(style.backdropAssumedPillHeight.value)
            regionTop = middle - half
            regionBottom = middle + half
        } else {
            regionTop = 0
            regionBottom = ui.topInsetPx +
                dp(style.topMargin.value + style.backdropAssumedPillHeight.value + style.backdropExtraHeight.value)
        }

        capturer.capture(act.window.decorView, regionTop, regionBottom, style.backdropDivisor) { outcome ->
            if (generation != captureGeneration) {
                // Có yêu cầu mới hơn, bỏ kết quả này.
                (outcome as? BackdropOutcome.Ok)?.snapshot?.bitmap?.recycle()
                return@capture
            }
            capturing = false
            if (ui.content == null) {
                (outcome as? BackdropOutcome.Ok)?.snapshot?.bitmap?.recycle()
                return@capture
            }
            when (outcome) {
                is BackdropOutcome.Ok -> applySnapshot(outcome.snapshot, generation)
                // Surface bị chặn: bỏ backdrop, dùng tint đậm.
                BackdropOutcome.Blank -> releaseBackdrop()
                // Lỗi thoáng qua: giữ snapshot cũ (nếu có).
                BackdropOutcome.Failed -> Unit
            }
            scheduleRefresh()
        }
    }

    private fun applySnapshot(snapshot: BackdropSnapshot, generation: Int) {
        if (Build.VERSION.SDK_INT >= 31) {
            // API 31+: blur bằng RenderEffect ở phía Compose.
            swapBackdrop(snapshot)
        } else {
            // API thấp: stack blur trên bitmap nhỏ, off main thread.
            capturing = true
            scope.launch {
                val sigma = style.blurRadius.value * (activity?.resources?.displayMetrics?.density ?: 1f) /
                    2f / style.backdropDivisor
                val radius = (sigma * 2.4f).roundToInt().coerceIn(1, 40)
                withContext(Dispatchers.Default) { StackBlur.blur(snapshot.bitmap, radius) }
                capturing = false
                if (generation != captureGeneration || ui.content == null) {
                    snapshot.bitmap.recycle()
                } else {
                    swapBackdrop(snapshot)
                    scheduleRefresh()
                }
            }
        }
    }

    private fun swapBackdrop(snapshot: BackdropSnapshot) {
        val old = ui.backdrop
        ui.backdrop = snapshot
        old?.let { recycleLater(it.bitmap) }
    }

    private fun releaseBackdrop() {
        val old = ui.backdrop ?: return
        ui.backdrop = null
        recycleLater(old.bitmap)
    }

    /** Chờ vài frame để chắc chắn RenderThread không còn dùng bitmap rồi mới recycle. */
    private fun recycleLater(bitmap: Bitmap) {
        handler.postDelayed({ if (!bitmap.isRecycled) bitmap.recycle() }, 700L)
    }

    private fun scheduleRefresh() {
        handler.removeCallbacks(refreshRunnable)
        val content = ui.content ?: return
        if (content.liveBackdrop && ui.exit == null) {
            handler.postDelayed(refreshRunnable, style.backdropRefreshMs)
        }
    }

    // ------------------------------------------------------------------
    // Avatar
    // ------------------------------------------------------------------

    private fun loadAvatar(content: PillContent) {
        if (!content.hasAvatar) return
        val density = activity?.resources?.displayMetrics?.density ?: 1f
        val targetPx = (style.avatarSize.value * density).roundToInt().coerceAtLeast(1)

        content.avatarJob?.cancel()
        content.avatarJob = scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                val bytes = content.avatarBytes ?: content.avatarUrl?.let { downloadBytes(it) }
                bytes?.let { decodeSampled(it, targetPx) }
            }
            if (bitmap != null) content.avatar = bitmap.asImageBitmap()
        }
    }

    /** Decode có `inSampleSize` theo kích thước đích. */
    private fun decodeSampled(bytes: ByteArray, targetPx: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetPx && bounds.outHeight / (sample * 2) >= targetPx) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (_: Throwable) {
            null
        }
    }

    /** Tải bằng HttpURLConnection, không dùng Coil/Glide. */
    private fun downloadBytes(url: String): ByteArray? {
        var connection: HttpURLConnection? = null
        return try {
            val parsed = URL(url)
            if (parsed.protocol != "http" && parsed.protocol != "https") return null
            connection = (parsed.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
            }
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_AVATAR_BYTES) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private companion object {
        const val MAX_AVATAR_BYTES = 6 * 1024 * 1024
    }
}
