package dev.juncook.jk_toast_message

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Toàn bộ tham số của kiểu glass. Chỉnh ở đây là đổi được cả giao diện.
 *
 * Các lớp vẽ từ dưới lên:
 * 1. backdrop (snapshot Flutter đã blur + tăng saturation)
 * 2. tint
 * 3. specular highlight (nửa trên)
 * 4. inner shade (1/3 dưới)
 * 5. rim (viền gradient 1dp)
 * 6. outer shadow
 * 7. press highlight
 */
data class GlassStyle(
    // ---- Kích thước ----
    val minHeight: Dp = 56.dp,
    val horizontalPadding: Dp = 22.dp,
    val avatarSize: Dp = 32.dp,
    val avatarSpacing: Dp = 12.dp,
    val iconSize: Dp = 24.dp,
    /** Khoảng cách từ mép dưới status bar / cutout tới đỉnh pill. */
    val topMargin: Dp = 4.dp,
    /** Lề tối thiểu hai bên màn hình. */
    val edgeMargin: Dp = 24.dp,
    /** Chỗ chừa dưới pill để bóng đổ không bị cắt bởi ComposeView. */
    val shadowRoom: Dp = 36.dp,
    val messageSize: TextUnit = 16.sp,
    val subtitleSize: TextUnit = 13.sp,

    // ---- Lớp 1: backdrop ----
    val blurRadius: Dp = 24.dp,
    val saturation: Float = 1.8f,
    /** Snapshot được chụp ở kích thước 1/divisor. */
    val backdropDivisor: Int = 6,
    val backdropRefreshMs: Long = 250L,
    /** Phần chụp thêm bên dưới pill để che animation kéo xuống / bounce. */
    val backdropExtraHeight: Dp = 120.dp,
    /** Chiều cao pill tạm tính (1 message + subtitle) khi chưa đo được. */
    val backdropAssumedPillHeight: Dp = 72.dp,

    // ---- Lớp 2: tint ----
    val tintDark: Color = Color.Black.copy(alpha = 0.20f),
    val tintLight: Color = Color.White.copy(alpha = 0.30f),
    /** Tint đậm dùng khi chưa có / không chụp được backdrop. */
    val fallbackTintDark: Color = Color.Black.copy(alpha = 0.85f),
    val fallbackTintLight: Color = Color.White.copy(alpha = 0.90f),

    // ---- Lớp 3: specular ----
    val specularTopAlpha: Float = 0.18f,
    val specularCoverage: Float = 0.5f,

    // ---- Lớp 4: inner shade ----
    val innerShadeAlpha: Float = 0.12f,
    val innerShadeCoverage: Float = 1f / 3f,

    // ---- Lớp 5: rim ----
    val rimTopAlpha: Float = 0.45f,
    val rimBottomAlpha: Float = 0.08f,
    val rimWidth: Dp = 1.dp,

    // ---- Lớp 6: shadow ----
    val shadowAlpha: Float = 0.25f,
    val shadowElevation: Dp = 12.dp,

    // ---- Lớp 7: press ----
    val pressHighlightAlpha: Float = 0.06f,
    val pressedScale: Float = 0.96f,

    // ---- Chữ ----
    val textDark: Color = Color.White,
    val textLight: Color = Color(0xFF111111),
    val subtitleAlpha: Float = 0.70f,
    val textShadowAlpha: Float = 0.15f,

    // ---- Gesture ----
    val dismissUp: Dp = 28.dp,
    val dismissSide: Dp = 90.dp,
    val rubberLimit: Dp = 70.dp,
    val flingVelocity: Dp = 400.dp,
)
