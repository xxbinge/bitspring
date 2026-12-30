package dev.local.hifi.ui.theme

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * E8Glass 外观的窗口适配：
 * - 窗口缩小到内容区（状态栏 72px、dock 96px 留给系统），应用不覆盖这两块区域；
 * - 窗口宽度撑满屏幕，避免左右留白；
 * - 窗口透明 + 系统栏透明，让半透明玻璃透出下层；
 * - 根 Box 首笔 BlendMode.Clear 清屏，避免不透明渲染器保留脏区导致闪烁。
 * 只在 look == Look.E8Glass 时生效，其他外观什么都不做。
 *
 * 屏幕 2348x936：状态栏 72px，dock 96px。
 */
@Composable
fun E8GlassWindow(look: Look, content: @Composable () -> Unit) {
    if (look == Look.E8Glass) {
        val view = LocalView.current
        DisposableEffect(view) {
            // 从 Context 链里找 Activity（LocalView.context 可能是 ContextWrapper）
            var ctx: Context? = view.context
            while (ctx is android.content.ContextWrapper && ctx !is Activity) {
                ctx = ctx.baseContext
            }
            val activity = ctx as? Activity
            val window = activity?.window
            if (window != null) {
                val density = view.resources.displayMetrics.density
                val screenHeight = physicalScreenHeight(view.context)
                val topInset = (72 * density).toInt()
                val bottomInset = (96 * density).toInt()
                val contentHeight = (screenHeight - topInset - bottomInset).coerceAtLeast(1)

                window.setBackgroundDrawableResource(android.R.color.transparent)
                window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                window.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
                window.statusBarColor = Color.TRANSPARENT
                window.navigationBarColor = Color.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                WindowCompat.setDecorFitsSystemWindows(window, false)

                val lp = window.attributes
                lp.gravity = Gravity.TOP
                lp.y = topInset
                lp.height = contentHeight
                // 新增：宽度撑满屏幕，消除左右留白
                lp.width = WindowManager.LayoutParams.MATCH_PARENT
                window.attributes = lp
            }
            onDispose {
                val window = activity?.window
                if (window != null) {
                    val lp = window.attributes
                    lp.gravity = Gravity.TOP
                    lp.y = 0
                    lp.height = WindowManager.LayoutParams.MATCH_PARENT
                    // 恢复宽度为 MATCH_PARENT，和其他外观一致
                    lp.width = WindowManager.LayoutParams.MATCH_PARENT
                    window.attributes = lp
                }
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    // 首笔清屏：清掉上一帧残留像素，避免不透明渲染器保留脏区导致闪烁
                    drawRect(color = ComposeColor.Transparent, blendMode = BlendMode.Clear)
                }
        ) {
            content()
        }
    } else {
        content()
    }
}

/** 物理屏幕高度（含系统栏区域），不受应用可用区域影响。 */
private fun physicalScreenHeight(context: Context): Int {
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        wm.currentWindowMetrics.bounds.height()
    } else {
        @Suppress("DEPRECATION")
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        dm.heightPixels
    }
}