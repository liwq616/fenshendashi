package top.niunaijun.blackboxa.view.fake

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.app.NotificationCompat
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import top.niunaijun.blackboxa.R
import java.util.Locale

/**
 * Foreground overlay service providing a floating virtual GPS joystick and
 * automated route cruising (walk / bike / drive) that updates sandboxed apps in real time.
 */
class LocationJoystickService : Service() {

    companion object {
        const val EXTRA_USER_ID = "extra_user_id"
        const val EXTRA_PKG = "extra_pkg"
        const val EXTRA_GLOBAL_MODE = "extra_global_mode"
        const val EXTRA_USE_SYSTEM_MOCK = "extra_use_system_mock"
        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LNG = "extra_lng"
        const val EXTRA_DEST_LAT = "extra_dest_lat"
        const val EXTRA_DEST_LNG = "extra_dest_lng"
        const val ACTION_STOP = "top.niunaijun.blackboxa.action.STOP_JOYSTICK"

        private const val CHANNEL_ID = "virtual_location_joystick"
        private const val NOTIFICATION_ID = 4091
        private const val TICK_INTERVAL_MS = 500L

        @Volatile
        var isRunning: Boolean = false
            private set

        fun canDrawOverlays(context: Context): Boolean {
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        }

        fun start(
            context: Context,
            userId: Int,
            pkg: String?,
            globalMode: Boolean,
            lat: Double,
            lng: Double,
            destLat: Double? = null,
            destLng: Double? = null,
            useSystemMock: Boolean = false
        ) {
            val intent = Intent(context, LocationJoystickService::class.java).apply {
                putExtra(EXTRA_USER_ID, userId)
                putExtra(EXTRA_PKG, pkg)
                putExtra(EXTRA_GLOBAL_MODE, globalMode)
                putExtra(EXTRA_USE_SYSTEM_MOCK, useSystemMock)
                putExtra(EXTRA_LAT, lat)
                putExtra(EXTRA_LNG, lng)
                if (destLat != null && destLng != null) {
                    putExtra(EXTRA_DEST_LAT, destLat)
                    putExtra(EXTRA_DEST_LNG, destLng)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LocationJoystickService::class.java))
        }
    }

    private data class SpeedProfile(val label: String, val metersPerSecond: Float)

    private val speedProfiles = listOf(
        SpeedProfile("步行 1.5m/s", 1.5f),
        SpeedProfile("慢跑 3.2m/s", 3.2f),
        SpeedProfile("骑行 6.0m/s", 6.0f),
        SpeedProfile("驾车 15m/s", 15.0f)
    )

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var userId: Int = 0
    private var targetPkg: String? = null
    private var isGlobalMode: Boolean = false
    private var useSystemMock: Boolean = false

    private var currentLat: Double = 39.904690
    private var currentLng: Double = 116.391275
    private var startLat: Double = 39.904690
    private var startLng: Double = 116.391275
    private var destLat: Double? = null
    private var destLng: Double? = null

    private var currentBearing: Float = 0f
    private var speedIndex: Int = 0
    private var activeManualBearing: Float? = null
    private var isCruising: Boolean = false
    private var isCollapsed: Boolean = false

    private val handler = Handler(Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        override fun run() {
            val speed = speedProfiles[speedIndex].metersPerSecond
            val stepMeters = speed * (TICK_INTERVAL_MS / 1000.0)

            val manualBearing = activeManualBearing
            if (manualBearing != null) {
                val next = CoordinateConverter.moveBy(currentLat, currentLng, stepMeters, manualBearing)
                currentLat = next.lat
                currentLng = next.lng
                currentBearing = manualBearing
                dispatchLocation(speed, currentBearing)
            } else if (isCruising && destLat != null && destLng != null) {
                val dLat = destLat!!
                val dLng = destLng!!
                val remaining = CoordinateConverter.distanceMeters(currentLat, currentLng, dLat, dLng)
                if (remaining <= stepMeters) {
                    currentLat = dLat
                    currentLng = dLng
                    // Swap start and destination for smooth round-trip patrol, or stop
                    val tmpLat = startLat
                    val tmpLng = startLng
                    startLat = dLat
                    startLng = dLng
                    destLat = tmpLat
                    destLng = tmpLng
                    dispatchLocation(speed, currentBearing)
                } else {
                    currentBearing = CoordinateConverter.bearingDegrees(currentLat, currentLng, dLat, dLng)
                    val next = CoordinateConverter.moveBy(currentLat, currentLng, stepMeters, currentBearing)
                    currentLat = next.lat
                    currentLng = next.lng
                    dispatchLocation(speed, currentBearing)
                }
            } else if (useSystemMock) {
                // Keep native mock provider heartbeat alive
                SystemMockLocationHelper.pushLocation(this@LocationJoystickService, currentLat, currentLng, 0f, currentBearing)
            }

            updateCoordDisplay()
            handler.postDelayed(this, TICK_INTERVAL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        startForegroundSafely()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent != null) {
            userId = intent.getIntExtra(EXTRA_USER_ID, 0)
            targetPkg = intent.getStringExtra(EXTRA_PKG)
            isGlobalMode = intent.getBooleanExtra(EXTRA_GLOBAL_MODE, false)
            useSystemMock = intent.getBooleanExtra(EXTRA_USE_SYSTEM_MOCK, false)
            currentLat = intent.getDoubleExtra(EXTRA_LAT, currentLat)
            currentLng = intent.getDoubleExtra(EXTRA_LNG, currentLng)
            startLat = currentLat
            startLng = currentLng
            if (intent.hasExtra(EXTRA_DEST_LAT) && intent.hasExtra(EXTRA_DEST_LNG)) {
                destLat = intent.getDoubleExtra(EXTRA_DEST_LAT, 0.0)
                destLng = intent.getDoubleExtra(EXTRA_DEST_LNG, 0.0)
                isCruising = true
            } else {
                destLat = null
                destLng = null
                isCruising = false
            }
        }

        if (rootView == null && canDrawOverlays(this)) {
            setupOverlay()
        } else {
            updateCoordDisplay()
            updateCruiseButton()
        }

        dispatchLocation(0f, currentBearing)
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(tickRunnable)
        if (useSystemMock) {
            SystemMockLocationHelper.stopMock(this)
        }
        try {
            if (rootView != null) {
                windowManager?.removeView(rootView)
                rootView = null
            }
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun startForegroundSafely() {
        createNotificationChannel()
        val stopIntent = Intent(this, LocationJoystickService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            pendingFlags
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_location_change)
            .setContentTitle(getString(R.string.joystick_notification_title))
            .setContentText(getString(R.string.joystick_notification_text))
            .setOngoing(true)
            .addAction(0, getString(R.string.joystick_stop), stopPendingIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.joystick_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun setupOverlay() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 260
        }
        layoutParams = params

        val view = LayoutInflater.from(this).inflate(R.layout.view_floating_joystick, null)
        rootView = view

        val dragBar = view.findViewById<View>(R.id.joystickDragBar)
        val panelBody = view.findViewById<View>(R.id.joystickPanelBody)
        val btnCollapse = view.findViewById<TextView>(R.id.btnJoystickCollapse)
        val btnClose = view.findViewById<TextView>(R.id.btnJoystickClose)
        val btnSpeed = view.findViewById<TextView>(R.id.btnJoystickSpeed)
        val btnCruise = view.findViewById<TextView>(R.id.btnJoystickCruise)

        setupDrag(dragBar)

        btnCollapse.setOnClickListener {
            isCollapsed = !isCollapsed
            panelBody.visibility = if (isCollapsed) View.GONE else View.VISIBLE
            btnCollapse.text = if (isCollapsed) "展开" else "收起"
        }

        btnClose.setOnClickListener {
            stopSelf()
        }

        btnSpeed.text = speedProfiles[speedIndex].label
        btnSpeed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speedProfiles.size
            btnSpeed.text = speedProfiles[speedIndex].label
        }

        btnCruise.setOnClickListener {
            if (destLat != null && destLng != null) {
                isCruising = !isCruising
                updateCruiseButton()
            }
        }
        updateCruiseButton()

        bindDirectionButton(view.findViewById(R.id.btnDirN), 0f)
        bindDirectionButton(view.findViewById(R.id.btnDirNE), 45f)
        bindDirectionButton(view.findViewById(R.id.btnDirE), 90f)
        bindDirectionButton(view.findViewById(R.id.btnDirSE), 135f)
        bindDirectionButton(view.findViewById(R.id.btnDirS), 180f)
        bindDirectionButton(view.findViewById(R.id.btnDirSW), 225f)
        bindDirectionButton(view.findViewById(R.id.btnDirW), 270f)
        bindDirectionButton(view.findViewById(R.id.btnDirNW), 315f)

        view.findViewById<ImageButton>(R.id.btnDirStop).setOnClickListener {
            activeManualBearing = null
            isCruising = false
            updateCruiseButton()
            dispatchLocation(0f, currentBearing)
        }

        windowManager?.addView(view, params)
        updateCoordDisplay()
    }

    private fun setupDrag(dragView: View) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        dragView.setOnTouchListener { _, event ->
            val params = layoutParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager?.updateViewLayout(rootView, params)
                    true
                }
                else -> false
            }
        }
    }

    private fun bindDirectionButton(button: View, bearing: Float) {
        button.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    isCruising = false
                    updateCruiseButton()
                    activeManualBearing = bearing
                    val speed = speedProfiles[speedIndex].metersPerSecond
                    val next = CoordinateConverter.moveBy(currentLat, currentLng, speed * 0.5, bearing)
                    currentLat = next.lat
                    currentLng = next.lng
                    currentBearing = bearing
                    dispatchLocation(speed, bearing)
                    updateCoordDisplay()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    activeManualBearing = null
                    dispatchLocation(0f, currentBearing)
                    true
                }
                else -> false
            }
        }
    }

    private fun updateCruiseButton() {
        val btn = rootView?.findViewById<TextView>(R.id.btnJoystickCruise) ?: return
        if (destLat == null || destLng == null) {
            btn.visibility = View.GONE
        } else {
            btn.visibility = View.VISIBLE
            btn.text = if (isCruising) "暂停巡航" else "继续巡航"
        }
    }

    private fun updateCoordDisplay() {
        val tv = rootView?.findViewById<TextView>(R.id.tvJoystickCoords) ?: return
        val modeTag = when {
            useSystemMock -> "系统Mock"
            isGlobalMode -> "全局沙盒"
            else -> "单应用"
        }
        tv.text = String.format(Locale.US, "[%s] %.5f, %.5f", modeTag, currentLat, currentLng)
    }

    private fun dispatchLocation(speed: Float, bearing: Float) {
        val bLocation = BLocation(currentLat, currentLng, 40.0, speed, bearing, 6.5f)
        if (isGlobalMode) {
            BLocationManager.get().setGlobalLocation(bLocation)
        } else if (!targetPkg.isNullOrEmpty()) {
            BLocationManager.get().setPattern(userId, targetPkg, BLocationManager.OWN_MODE)
            BLocationManager.get().setLocation(userId, targetPkg, bLocation)
        }
        if (useSystemMock) {
            SystemMockLocationHelper.pushLocation(this, currentLat, currentLng, speed, bearing, 6.5f)
        }
    }
}
