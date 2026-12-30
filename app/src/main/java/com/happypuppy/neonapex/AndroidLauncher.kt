package com.happypuppy.neonapex

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import com.happypuppy.neonapex.sim.AppBuildInfo
import com.happypuppy.neonapex.sim.GestureExclusionRect
import com.happypuppy.neonapex.sim.HapticKind
import com.happypuppy.neonapex.sim.PlatformCallbacks

class AndroidLauncher : AndroidApplication() {
    private lateinit var game: NeonApexGame
    private var backCallback: OnBackInvokedCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.R until Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
        }

        val config = AndroidApplicationConfiguration().apply {
            useGL30 = true
            r = 8
            g = 8
            b = 8
            a = 8
            depth = 24
            stencil = 0
            numSamples = 0
            useAccelerometer = false
            useCompass = false
            useImmersiveMode = Build.VERSION.SDK_INT < Build.VERSION_CODES.R
        }

        game = NeonApexGame(
            buildInfo = readBuildInfo(),
            callbacks = PlatformCallbacks(
                onExitRequested = { runOnUiThread { finish() } },
                onOpenPrivacyPolicy = { openPrivacyPolicy() },
                onRateApp = { openPlayStore() },
                onVibrate = { kind -> performHaptic(kind) },
                onGestureExclusionChanged = { rects -> updateGestureExclusion(rects) },
            ),
        )
        game.setSystemReducedMotion(isSystemAnimatorDisabled())
        initialize(game, config)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback {
                postRunnable {
                    game.handleBackPressed()
                }
            }
            backCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback,
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.setOnApplyWindowInsetsListener { view, insets ->
                val barsAndCutout = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                game.updateSafeAreaInsets(
                    leftPx = barsAndCutout.left,
                    topPx = barsAndCutout.top,
                    rightPx = barsAndCutout.right,
                    bottomPx = barsAndCutout.bottom,
                )
                view.onApplyWindowInsets(insets)
            }
            window.decorView.post {
                applyImmersiveSystemBars()
                window.decorView.requestApplyInsets()
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.decorView.setOnApplyWindowInsetsListener { view, insets ->
                val cutout = insets.displayCutout
                game.updateSafeAreaInsets(
                    leftPx = cutout?.safeInsetLeft ?: 0,
                    topPx = cutout?.safeInsetTop ?: 0,
                    rightPx = cutout?.safeInsetRight ?: 0,
                    bottomPx = cutout?.safeInsetBottom ?: 0,
                )
                view.onApplyWindowInsets(insets)
            }
            window.decorView.requestApplyInsets()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::game.isInitialized) {
            game.setSystemReducedMotion(isSystemAnimatorDisabled())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            applyImmersiveSystemBars()
        }
    }

    private fun applyImmersiveSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            }
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            backCallback = null
        }
        super.onDestroy()
    }

    private fun readBuildInfo(): AppBuildInfo = try {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        val vName = pkgInfo.versionName ?: "1.0.0"
        val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        AppBuildInfo(versionName = vName, versionCode = vCode)
    } catch (_: Exception) {
        AppBuildInfo.UNKNOWN
    }

    private fun openPrivacyPolicy() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            openBrowserUrl(PRIVACY_POLICY_URL)
        }
    }

    private fun openPlayStore() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val marketIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://details?id=$packageName"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                startActivity(marketIntent)
            } catch (_: ActivityNotFoundException) {
                openBrowserUrl("https://play.google.com/store/apps/details?id=$packageName")
            }
        }
    }

    private fun openBrowserUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // No browser installed on device; fail safely.
        }
    }

    private fun updateGestureExclusion(rects: List<GestureExclusionRect>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val maxHeightPx = (200f * resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val androidRects = if (rects.isEmpty()) {
            emptyList()
        } else {
            rects.map { r ->
                val height = (r.bottomPx - r.topPx).coerceIn(0, maxHeightPx)
                val clampedTop = (r.bottomPx - height).coerceAtLeast(0)
                Rect(r.leftPx, clampedTop, r.rightPx, r.bottomPx)
            }
        }
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                window.decorView.systemGestureExclusionRects = androidRects
            }
        }
    }

    private fun performHaptic(kind: HapticKind) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            val (durationMs, amplitude) = when (kind) {
                HapticKind.TAP -> 14L to 90
                HapticKind.COUNTDOWN -> 22L to 120
                HapticKind.NEAR_MISS -> 28L to 150
                HapticKind.BOOST -> 42L to 190
                HapticKind.CHECKPOINT -> 48L to 180
                HapticKind.COLLISION -> 85L to 255
            }
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
        } catch (_: Throwable) {
            // Ignore haptic failures on devices/emulators without vibration hardware.
        }
    }

    private fun isSystemAnimatorDisabled(): Boolean = try {
        Settings.Global.getFloat(
            contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val PRIVACY_POLICY_URL = "https://guyguy2.github.io/NeonApex/privacy.html"
    }
}
