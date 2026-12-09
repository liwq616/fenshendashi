package top.niunaijun.blackboxa.view.fake

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.databinding.ActivityOsmdroidBinding
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.util.toast
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Interactive Map Picker supporting:
 * - High-speed domestic AMap vector tiles (with automatic GCJ-02 <-> WGS-84 alignment) & OSM tiles
 * - Place search & manual WGS-84 / GCJ-02 / BD-09 coordinate entry
 * - Favorite presets
 * - Route destination planning (for automated walking/driving patrol)
 * - Launching the real-time floating joystick overlay
 */
class FollowMyLocationOverlay : AppCompatActivity() {

    companion object {
        const val EXTRA_LOCATION = "location"
        const val EXTRA_PKG = "pkg"
        const val EXTRA_USER_ID = "userID"
        const val EXTRA_GLOBAL_MODE = "global_mode"
        const val EXTRA_APP_NAME = "app_name"
        const val RESULT_LATITUDE = "latitude"
        const val RESULT_LONGITUDE = "longitude"
        const val RESULT_DEST_LAT = "dest_lat"
        const val RESULT_DEST_LNG = "dest_lng"
    }

    private val binding: ActivityOsmdroidBinding by inflate()
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private var targetPkg: String? = null
    private var targetAppName: String? = null
    private var userId: Int = 0
    private var isGlobalMode: Boolean = false

    // Authoritative selected coordinates are ALWAYS stored in WGS-84.
    private var selectedWgsLat: Double = 39.904690
    private var selectedWgsLng: Double = 116.391275
    private var destWgsLat: Double? = null
    private var destWgsLng: Double? = null

    private var useAmapTiles: Boolean = true
    private var isPickingDestination: Boolean = false

    private lateinit var startMarker: Marker
    private var destMarker: Marker? = null
    private var routeLine: Polyline? = null

    private val amapTileSource = object : OnlineTileSourceBase(
        "AMapVector",
        3,
        18,
        256,
        ".png",
        arrayOf(
            "https://webrd01.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&",
            "https://webrd02.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&",
            "https://webrd03.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&",
            "https://webrd04.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return "${baseUrl}x=$x&y=$y&z=$z"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().load(this, PreferenceManager.getDefaultSharedPreferences(this))
        Configuration.getInstance().userAgentValue = packageName
        setContentView(binding.root)

        targetPkg = intent.getStringExtra(EXTRA_PKG)
        targetAppName = intent.getStringExtra(EXTRA_APP_NAME)
        userId = intent.getIntExtra(EXTRA_USER_ID, 0)
        isGlobalMode = intent.getBooleanExtra(EXTRA_GLOBAL_MODE, false)

        @Suppress("DEPRECATION")
        val initialLocation: BLocation? = intent.getParcelableExtra(EXTRA_LOCATION)
        if (initialLocation != null && !initialLocation.isEmpty()) {
            selectedWgsLat = initialLocation.latitude
            selectedWgsLng = initialLocation.longitude
        }

        setupMap()
        setupControls()
        updateTargetHeader()
        refreshMarkersAndInfo(centerMap = true)
    }

    private fun setupMap() {
        binding.map.setMultiTouchControls(true)
        binding.map.setTileSource(amapTileSource)
        binding.map.controller.setZoom(15.0)

        startMarker = Marker(binding.map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            title = "目标虚拟位置"
        }
        binding.map.overlays.add(startMarker)

        val receiver = object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                val wgs = mapPointToWgs84(p)
                if (isPickingDestination) {
                    destWgsLat = wgs.lat
                    destWgsLng = wgs.lng
                    isPickingDestination = false
                    binding.btnRouteMode.text = getString(R.string.map_clear_route)
                    toast(getString(R.string.map_route_dest_set))
                } else {
                    selectedWgsLat = wgs.lat
                    selectedWgsLng = wgs.lng
                }
                refreshMarkersAndInfo(centerMap = false)
                return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                val wgs = mapPointToWgs84(p)
                destWgsLat = wgs.lat
                destWgsLng = wgs.lng
                isPickingDestination = false
                binding.btnRouteMode.text = getString(R.string.map_clear_route)
                toast(getString(R.string.map_route_dest_set))
                refreshMarkersAndInfo(centerMap = false)
                return true
            }
        }
        binding.map.overlays.add(0, MapEventsOverlay(receiver))
    }

    private fun setupControls() {
        binding.btnSearchPlace.setOnClickListener {
            performSearch(binding.etSearchPlace.text.toString())
        }
        binding.etSearchPlace.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch(binding.etSearchPlace.text.toString())
                true
            } else {
                false
            }
        }

        binding.btnManualCoord.setOnClickListener {
            showManualCoordDialog()
        }

        binding.btnSwitchTile.setOnClickListener {
            useAmapTiles = !useAmapTiles
            if (useAmapTiles) {
                binding.map.setTileSource(amapTileSource)
                binding.btnSwitchTile.text = getString(R.string.map_tile_amap)
            } else {
                binding.map.setTileSource(TileSourceFactory.MAPNIK)
                binding.btnSwitchTile.text = getString(R.string.map_tile_osm)
            }
            refreshMarkersAndInfo(centerMap = true)
        }

        binding.btnPresets.setOnClickListener {
            showPresetsDialog()
        }

        binding.btnRouteMode.setOnClickListener {
            if (destWgsLat != null && destWgsLng != null) {
                destWgsLat = null
                destWgsLng = null
                isPickingDestination = false
                binding.btnRouteMode.text = getString(R.string.map_set_route_dest)
                refreshMarkersAndInfo(centerMap = false)
            } else {
                isPickingDestination = !isPickingDestination
                binding.btnRouteMode.text = if (isPickingDestination) {
                    getString(R.string.map_picking_route_dest)
                } else {
                    getString(R.string.map_set_route_dest)
                }
                if (isPickingDestination) {
                    toast(getString(R.string.map_tap_route_dest_hint))
                }
            }
        }

        binding.btnSaveFavorite.setOnClickListener {
            showSaveFavoriteDialog()
        }

        binding.btnLaunchJoystick.setOnClickListener {
            applyAndStartJoystick()
        }

        binding.btnConfirmLocation.setOnClickListener {
            finishWithSelectedLocation()
        }
    }

    private fun updateTargetHeader() {
        binding.tvSelectedTarget.text = when {
            isGlobalMode -> getString(R.string.map_target_global)
            !targetAppName.isNullOrEmpty() -> getString(R.string.map_target_app, targetAppName)
            !targetPkg.isNullOrEmpty() -> getString(R.string.map_target_app, targetPkg)
            else -> getString(R.string.map_tap_hint)
        }
    }

    private fun wgs84ToMapPoint(wgsLat: Double, wgsLng: Double): GeoPoint {
        return if (useAmapTiles) {
            val gcj = CoordinateConverter.wgs84ToGcj02(wgsLat, wgsLng)
            GeoPoint(gcj.lat, gcj.lng)
        } else {
            GeoPoint(wgsLat, wgsLng)
        }
    }

    private fun mapPointToWgs84(point: GeoPoint): CoordinateConverter.LatLng {
        return if (useAmapTiles) {
            CoordinateConverter.gcj02ToWgs84(point.latitude, point.longitude)
        } else {
            CoordinateConverter.LatLng(point.latitude, point.longitude)
        }
    }

    private fun refreshMarkersAndInfo(centerMap: Boolean) {
        val startGeo = wgs84ToMapPoint(selectedWgsLat, selectedWgsLng)
        startMarker.position = startGeo

        val dLat = destWgsLat
        val dLng = destWgsLng
        if (dLat != null && dLng != null) {
            val destGeo = wgs84ToMapPoint(dLat, dLng)
            if (destMarker == null) {
                destMarker = Marker(binding.map).apply {
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    title = "巡航终点"
                }
                binding.map.overlays.add(destMarker)
            }
            destMarker?.position = destGeo

            if (routeLine == null) {
                routeLine = Polyline(binding.map).apply {
                    outlinePaint.color = Color.parseColor("#1976D2")
                    outlinePaint.strokeWidth = 7f
                }
                binding.map.overlays.add(routeLine)
            }
            routeLine?.setPoints(listOf(startGeo, destGeo))

            val dist = CoordinateConverter.distanceMeters(selectedWgsLat, selectedWgsLng, dLat, dLng)
            val distText = if (dist >= 1000) {
                String.format(Locale.US, "%.2f km", dist / 1000.0)
            } else {
                String.format(Locale.US, "%.0f m", dist)
            }
            binding.tvRouteSummary.visibility = View.VISIBLE
            binding.tvRouteSummary.text = getString(R.string.map_route_summary, distText)
        } else {
            destMarker?.let { binding.map.overlays.remove(it) }
            destMarker = null
            routeLine?.let { binding.map.overlays.remove(it) }
            routeLine = null
            binding.tvRouteSummary.visibility = View.GONE
        }

        if (centerMap) {
            binding.map.controller.animateTo(startGeo)
        }
        binding.map.invalidate()

        val gcj = CoordinateConverter.wgs84ToGcj02(selectedWgsLat, selectedWgsLng)
        binding.tvCoordDetail.text = String.format(
            Locale.US,
            "WGS-84: %.6f, %.6f\nGCJ-02: %.6f, %.6f",
            selectedWgsLat, selectedWgsLng, gcj.lat, gcj.lng
        )
    }

    private fun performSearch(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return
        hideKeyboard()

        // Allow direct "lat, lng" coordinate paste in search box
        val parts = query.split(",", "，", " ").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size == 2) {
            val lat = parts[0].toDoubleOrNull()
            val lng = parts[1].toDoubleOrNull()
            if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) {
                selectedWgsLat = lat
                selectedWgsLng = lng
                refreshMarkersAndInfo(centerMap = true)
                toast(getString(R.string.map_jumped_to_coord))
                return
            }
        }

        toast(getString(R.string.map_searching))
        ioExecutor.execute {
            try {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val url = URL("https://nominatim.openstreetmap.org/search?format=json&limit=5&accept-language=zh-CN&q=$encoded")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", "VirtualLocationApp/1.0")
                }
                val code = conn.responseCode
                if (code == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val arr = JSONArray(body)
                    if (arr.length() == 0) {
                        runOnUiThread { toast(getString(R.string.map_search_empty)) }
                        return@execute
                    }
                    val names = ArrayList<String>()
                    val coords = ArrayList<CoordinateConverter.LatLng>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        names.add(obj.optString("display_name", query))
                        coords.add(
                            CoordinateConverter.LatLng(
                                obj.optString("lat").toDouble(),
                                obj.optString("lon").toDouble()
                            )
                        )
                    }
                    runOnUiThread {
                        if (coords.size == 1) {
                            selectedWgsLat = coords[0].lat
                            selectedWgsLng = coords[0].lng
                            refreshMarkersAndInfo(centerMap = true)
                        } else {
                            AlertDialog.Builder(this)
                                .setTitle(R.string.map_search_results)
                                .setItems(names.toTypedArray()) { _, which ->
                                    selectedWgsLat = coords[which].lat
                                    selectedWgsLng = coords[which].lng
                                    refreshMarkersAndInfo(centerMap = true)
                                }
                                .show()
                        }
                    }
                } else {
                    runOnUiThread { toast(getString(R.string.map_search_failed)) }
                }
            } catch (_: Exception) {
                runOnUiThread { toast(getString(R.string.map_search_failed)) }
            }
        }
    }

    private fun showManualCoordDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val etLat = EditText(this).apply {
            hint = "纬度 Latitude (例如 39.90469)"
            setText(String.format(Locale.US, "%.6f", selectedWgsLat))
        }
        val etLng = EditText(this).apply {
            hint = "经度 Longitude (例如 116.39127)"
            setText(String.format(Locale.US, "%.6f", selectedWgsLng))
        }
        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }
        val rbWgs = RadioButton(this).apply {
            id = View.generateViewId()
            text = CoordinateConverter.CoordSystem.WGS84.label
            isChecked = true
        }
        val rbGcj = RadioButton(this).apply {
            id = View.generateViewId()
            text = CoordinateConverter.CoordSystem.GCJ02.label
        }
        val rbBd = RadioButton(this).apply {
            id = View.generateViewId()
            text = CoordinateConverter.CoordSystem.BD09.label
        }
        radioGroup.addView(rbWgs)
        radioGroup.addView(rbGcj)
        radioGroup.addView(rbBd)

        container.addView(etLat)
        container.addView(etLng)
        container.addView(radioGroup)

        AlertDialog.Builder(this)
            .setTitle(R.string.map_input_coord)
            .setView(container)
            .setPositiveButton(R.string.done) { _, _ ->
                val lat = etLat.text.toString().trim().toDoubleOrNull()
                val lng = etLng.text.toString().trim().toDoubleOrNull()
                if (lat == null || lng == null || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
                    toast(getString(R.string.map_invalid_coord))
                    return@setPositiveButton
                }
                val system = when (radioGroup.checkedRadioButtonId) {
                    rbGcj.id -> CoordinateConverter.CoordSystem.GCJ02
                    rbBd.id -> CoordinateConverter.CoordSystem.BD09
                    else -> CoordinateConverter.CoordSystem.WGS84
                }
                val wgs = CoordinateConverter.toWgs84(lat, lng, system)
                selectedWgsLat = wgs.lat
                selectedWgsLng = wgs.lng
                refreshMarkersAndInfo(centerMap = true)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showPresetsDialog() {
        val presets = LocationPresetStore.getAllPresets(this)
        val labels = presets.map {
            val tag = if (it.isBuiltIn) "[热门] " else "[收藏] "
            "$tag${it.name} (${String.format(Locale.US, "%.4f, %.4f", it.wgsLat, it.wgsLng)})"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(R.string.map_presets)
            .setItems(labels) { _, which ->
                val picked = presets[which]
                selectedWgsLat = picked.wgsLat
                selectedWgsLng = picked.wgsLng
                refreshMarkersAndInfo(centerMap = true)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showSaveFavoriteDialog() {
        val input = EditText(this).apply {
            hint = "给这个地点起个名字（例如：公司、外滩）"
        }
        val wrapper = LinearLayout(this).apply {
            setPadding(48, 24, 48, 12)
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.map_favorite)
            .setView(wrapper)
            .setPositiveButton(R.string.done) { _, _ ->
                val name = input.text.toString().trim()
                LocationPresetStore.addUserPreset(this, name, selectedWgsLat, selectedWgsLng)
                toast(getString(R.string.map_favorite_saved))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun applyAndStartJoystick() {
        if (!LocationJoystickService.canDrawOverlays(this)) {
            toast(getString(R.string.joystick_need_overlay_permission))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
            return
        }

        val loc = BLocation(selectedWgsLat, selectedWgsLng)
        if (isGlobalMode) {
            BLocationManager.get().setGlobalLocation(loc)
        } else if (!targetPkg.isNullOrEmpty()) {
            BLocationManager.get().setPattern(userId, targetPkg, BLocationManager.OWN_MODE)
            BLocationManager.get().setLocation(userId, targetPkg, loc)
        }

        LocationJoystickService.start(
            context = this,
            userId = userId,
            pkg = targetPkg,
            globalMode = isGlobalMode,
            lat = selectedWgsLat,
            lng = selectedWgsLng,
            destLat = destWgsLat,
            destLng = destWgsLng
        )
        toast(getString(R.string.joystick_started))
        finishWithSelectedLocation()
    }

    private fun finishWithSelectedLocation() {
        hideKeyboard()
        val resultIntent = Intent().apply {
            putExtra(EXTRA_PKG, targetPkg)
            putExtra(EXTRA_GLOBAL_MODE, isGlobalMode)
            putExtra(RESULT_LATITUDE, selectedWgsLat)
            putExtra(RESULT_LONGITUDE, selectedWgsLng)
            if (destWgsLat != null && destWgsLng != null) {
                putExtra(RESULT_DEST_LAT, destWgsLat!!)
                putExtra(RESULT_DEST_LNG, destWgsLng!!)
            }
        }
        setResult(Activity.RESULT_OK, resultIntent)
        finish()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        window.peekDecorView()?.let { imm?.hideSoftInputFromWindow(it.windowToken, 0) }
    }

    override fun onResume() {
        super.onResume()
        binding.map.onResume()
    }

    override fun onPause() {
        super.onPause()
        binding.map.onPause()
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        super.onDestroy()
    }
}
