package id.ac.ulbi.route

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import id.ac.ulbi.route.databinding.ActivityMainBinding
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import kotlin.math.*

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var mapLibreMap: MapLibreMap? = null
    private lateinit var campusData: CampusData

    private var originCoord: Coord? = null
    private var destCoord: Coord? = null
    private var nextTapIsOrigin = true
    private var isDarkTheme = true
    private var isHudVisible = true

    private enum class WorldBasemap { OSM, SATELIT, POLOS }
    private enum class CampusFormat { VECTOR, RASTER }

    private var activeBasemap = WorldBasemap.OSM
    private var activeFormat = CampusFormat.VECTOR

    companion object {
        private const val ULBI_LAT = -6.8733285
        private const val ULBI_LNG = 107.5759695
        private const val DEFAULT_ZOOM = 17.0
        private const val GLOBE_ZOOM = 1.4
        private const val WALK_SPEED_MPS = 1.4
        private const val PREFS_NAME = "ulbi_route_prefs"
        private const val KEY_THEME = "theme_mode"

        private const val STATE_ORIGIN_LNG = "origin_lng"
        private const val STATE_ORIGIN_LAT = "origin_lat"
        private const val STATE_DEST_LNG = "dest_lng"
        private const val STATE_DEST_LAT = "dest_lat"
        private const val STATE_ORIGIN_TXT = "origin_txt"
        private const val STATE_DEST_TXT = "dest_txt"
        private const val STATE_BASEMAP = "basemap"
        private const val STATE_FORMAT = "format"

        private const val SRC_AREAS = "ulbi-areas"
        private const val SRC_ROADS = "ulbi-roads"
        private const val SRC_CANOPY = "ulbi-canopy"
        private const val SRC_ROUTE = "ulbi-route"
        private const val SRC_PINS = "ulbi-pins"

        private const val LAYER_AREAS_FILL = "ulbi-areas-fill"
        private const val LAYER_AREAS_LINE = "ulbi-areas-line"
        private const val LAYER_ROADS = "ulbi-roads-line"
        private const val LAYER_CANOPY = "ulbi-canopy-line"
        private const val LAYER_ROUTE = "ulbi-route-line"
        private const val LAYER_PINS = "ulbi-pins-circle"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val savedTheme = prefs.getString(KEY_THEME, null)
        when (savedTheme) {
            "dark" -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            "light" -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }

        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val nightFlags = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        isDarkTheme = nightFlags == Configuration.UI_MODE_NIGHT_YES

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        hideSystemBars()

        binding.btnTheme.text = getString(if (isDarkTheme) R.string.btn_theme_light else R.string.btn_theme_dark)

        val rawGeoJson = assets.open("ulbi_lengkap.geojson").bufferedReader().use { it.readText() }
        campusData = GeoRoute.parseGeoJson(rawGeoJson)

        if (savedInstanceState != null) {
            if (savedInstanceState.containsKey(STATE_ORIGIN_LNG)) {
                originCoord = Coord(
                    savedInstanceState.getDouble(STATE_ORIGIN_LNG),
                    savedInstanceState.getDouble(STATE_ORIGIN_LAT)
                )
            }
            if (savedInstanceState.containsKey(STATE_DEST_LNG)) {
                destCoord = Coord(
                    savedInstanceState.getDouble(STATE_DEST_LNG),
                    savedInstanceState.getDouble(STATE_DEST_LAT)
                )
            }
            activeBasemap = WorldBasemap.entries[savedInstanceState.getInt(STATE_BASEMAP, 0)]
            activeFormat = CampusFormat.entries[savedInstanceState.getInt(STATE_FORMAT, 0)]
        }

        setupDropdowns(savedInstanceState)
        setupControls()
        checkForAppUpdate()

        binding.mapView.onCreate(savedInstanceState)
        binding.mapView.getMapAsync { map ->
            mapLibreMap = map
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(ULBI_LAT, ULBI_LNG))
                .zoom(DEFAULT_ZOOM)
                .build()

            applyStyle(map)

            map.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    hideHud()
                }
            }

            map.addOnCameraMoveListener {
                updateTelemetry(map.cameraPosition)
            }

            map.addOnMapClickListener { point ->
                if (!isHudVisible) {
                    showHud()
                    return@addOnMapClickListener true
                }
                val clicked = Coord(point.longitude, point.latitude)
                if (nextTapIsOrigin || originCoord == null) {
                    originCoord = clicked
                    binding.dropdownOrigin.setText("Pin Peta (Asal)", false)
                    nextTapIsOrigin = false
                } else {
                    destCoord = clicked
                    binding.dropdownDestination.setText("Pin Peta (Tujuan)", false)
                    nextTapIsOrigin = true
                }
                updateRouteAndPins()
                true
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, binding.root)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun hideHud() {
        if (!isHudVisible) return
        isHudVisible = false
        val interp = DecelerateInterpolator()
        binding.topGlassCard.animate()
            .translationY(-(binding.topGlassCard.height + 64f))
            .alpha(0f)
            .setDuration(220)
            .setInterpolator(interp)
            .start()
        binding.bottomGlassCard.animate()
            .translationY(binding.bottomGlassCard.height + 64f)
            .alpha(0f)
            .setDuration(220)
            .setInterpolator(interp)
            .start()
    }

    private fun showHud() {
        if (isHudVisible) return
        isHudVisible = true
        val interp = DecelerateInterpolator()
        binding.topGlassCard.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(240)
            .setInterpolator(interp)
            .start()
        binding.bottomGlassCard.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(240)
            .setInterpolator(interp)
            .start()
    }

    private fun updateTelemetry(pos: CameraPosition) {
        val target = pos.target ?: return
        val z = pos.zoom.toInt().coerceIn(0, 21)
        val n = 1 shl z
        val clampedLat = target.latitude.coerceIn(-85.0511, 85.0511)
        val rad = Math.toRadians(clampedLat)
        val x = floor(((target.longitude + 180.0) / 360.0) * n).toInt().coerceIn(0, n - 1)
        val y = floor(((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / Math.PI) / 2.0) * n)
            .toInt()
            .coerceIn(0, n - 1)
        binding.tvTelemetry.text = "$z / $x / $y · z${"%.1f".format(pos.zoom)}"
    }

    private fun setupDropdowns(savedInstanceState: Bundle?) {
        val names = campusData.doors.map { it.name }
        val originAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, names)
        val destAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, names)

        binding.dropdownOrigin.setAdapter(originAdapter)
        binding.dropdownDestination.setAdapter(destAdapter)

        savedInstanceState?.getString(STATE_ORIGIN_TXT)?.let {
            if (it.isNotEmpty()) binding.dropdownOrigin.setText(it, false)
        }
        savedInstanceState?.getString(STATE_DEST_TXT)?.let {
            if (it.isNotEmpty()) binding.dropdownDestination.setText(it, false)
        }

        binding.dropdownOrigin.setOnItemClickListener { _, _, position, _ ->
            originCoord = campusData.doors[position].coord
            nextTapIsOrigin = false
            updateRouteAndPins()
        }

        binding.dropdownDestination.setOnItemClickListener { _, _, position, _ ->
            destCoord = campusData.doors[position].coord
            nextTapIsOrigin = true
            updateRouteAndPins()
        }
    }

    private fun setupControls() {
        when (activeFormat) {
            CampusFormat.VECTOR -> binding.toggleFormat.check(R.id.btnVector)
            CampusFormat.RASTER -> binding.toggleFormat.check(R.id.btnRaster)
        }
        when (activeBasemap) {
            WorldBasemap.OSM -> binding.toggleBasemap.check(R.id.btnOsm)
            WorldBasemap.SATELIT -> binding.toggleBasemap.check(R.id.btnSatelit)
            WorldBasemap.POLOS -> binding.toggleBasemap.check(R.id.btnPolos)
        }

        binding.btnFocusUlbi.setOnClickListener {
            mapLibreMap?.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(ULBI_LAT, ULBI_LNG))
                        .zoom(DEFAULT_ZOOM)
                        .tilt(0.0)
                        .bearing(0.0)
                        .build()
                ),
                700
            )
        }

        binding.btnGlobe.setOnClickListener {
            mapLibreMap?.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(ULBI_LAT, ULBI_LNG))
                        .zoom(GLOBE_ZOOM)
                        .tilt(20.0)
                        .build()
                ),
                900
            )
        }

        binding.btnTheme.setOnClickListener {
            val nextDark = !isDarkTheme
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putString(KEY_THEME, if (nextDark) "dark" else "light")
                .apply()
            AppCompatDelegate.setDefaultNightMode(
                if (nextDark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
            )
        }

        binding.btnSwap.setOnClickListener {
            val tmpCoord = originCoord
            originCoord = destCoord
            destCoord = tmpCoord

            val tmpText = binding.dropdownOrigin.text.toString()
            binding.dropdownOrigin.setText(binding.dropdownDestination.text.toString(), false)
            binding.dropdownDestination.setText(tmpText, false)
            updateRouteAndPins()
        }

        binding.btnReset.setOnClickListener {
            originCoord = null
            destCoord = null
            nextTapIsOrigin = true
            binding.dropdownOrigin.setText("", false)
            binding.dropdownDestination.setText("", false)
            binding.routeResultBox.visibility = View.GONE
            updateRouteAndPins()
        }

        binding.toggleFormat.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val next = if (checkedId == R.id.btnRaster) CampusFormat.RASTER else CampusFormat.VECTOR
            if (next != activeFormat) {
                activeFormat = next
                mapLibreMap?.let { applyStyle(it) }
            }
        }

        binding.toggleBasemap.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val next = when (checkedId) {
                R.id.btnSatelit -> WorldBasemap.SATELIT
                R.id.btnPolos -> WorldBasemap.POLOS
                else -> WorldBasemap.OSM
            }
            if (next != activeBasemap) {
                activeBasemap = next
                mapLibreMap?.let { applyStyle(it) }
            }
        }
    }

    private fun applyStyle(map: MapLibreMap) {
        val styleJson = buildStyleJson(activeBasemap, activeFormat)
        map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
            addCampusOverlayLayers(style)
            updateRouteAndPins()
            updateTelemetry(map.cameraPosition)
        }
    }

    private fun buildStyleJson(basemap: WorldBasemap, format: CampusFormat): String {
        val sources = mutableListOf<String>()
        val layers = mutableListOf<String>()
        val bgHex = if (isDarkTheme) "#07131a" else "#eef3f7"

        layers.add("""{"id":"bg","type":"background","paint":{"background-color":"$bgHex"}}""")

        when (basemap) {
            WorldBasemap.OSM -> {
                sources.add(
                    """
                    "osm": {
                      "type": "raster",
                      "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
                      "tileSize": 256,
                      "maxzoom": 19
                    }
                    """.trimIndent()
                )
                layers.add("""{"id":"osm-layer","type":"raster","source":"osm"}""")
            }
            WorldBasemap.SATELIT -> {
                sources.add(
                    """
                    "satelit": {
                      "type": "raster",
                      "tiles": ["https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"],
                      "tileSize": 256,
                      "maxzoom": 19
                    }
                    """.trimIndent()
                )
                layers.add("""{"id":"satelit-layer","type":"raster","source":"satelit"}""")
            }
            WorldBasemap.POLOS -> { /* Background only */ }
        }

        if (format == CampusFormat.RASTER) {
            sources.add(
                """
                "ulbi_raster": {
                  "type": "raster",
                  "tiles": ["https://ameringkseh.github.io/ulbi.route/tiles/{z}/{x}/{y}.png"],
                  "tileSize": 256,
                  "minzoom": 14,
                  "maxzoom": 21,
                  "bounds": [107.572967, -6.876541, 107.578972, -6.870116]
                }
                """.trimIndent()
            )
            layers.add("""{"id":"vmt-raster-layer","type":"raster","source":"ulbi_raster"}""")
        } else {
            sources.add(
                """
                "ulbi_vector": {
                  "type": "vector",
                  "tiles": ["https://ameringkseh.github.io/ulbi.route/vmt/{z}/{x}/{y}.pbf"],
                  "minzoom": 0,
                  "maxzoom": 21,
                  "bounds": [107.574767, -6.874741, 107.577172, -6.871916]
                }
                """.trimIndent()
            )
            layers.add(
                """{"id":"vmt-bangunan","type":"fill","source":"ulbi_vector","source-layer":"bangunan","paint":{"fill-color":"#c9a24b","fill-opacity":0.82}}"""
            )
            layers.add(
                """{"id":"vmt-jalan","type":"line","source":"ulbi_vector","source-layer":"jalan","paint":{"line-color":"#e76f51","line-width":2.2}}"""
            )
            layers.add(
                """{"id":"vmt-kanopi","type":"line","source":"ulbi_vector","source-layer":"kanopi","paint":{"line-color":"#0d9488","line-width":3.0}}"""
            )
        }

        return """
        {
          "version": 8,
          "projection": { "type": "globe" },
          "sources": { ${sources.joinToString(",")} },
          "layers": [ ${layers.joinToString(",")} ]
        }
        """.trimIndent()
    }

    private fun addCampusOverlayLayers(style: Style) {
        style.addSource(GeoJsonSource(SRC_AREAS, campusData.areasGeoJson))
        style.addSource(GeoJsonSource(SRC_ROADS, campusData.roadsGeoJson))
        style.addSource(GeoJsonSource(SRC_CANOPY, campusData.canopyGeoJson))

        val buildingStroke = if (isDarkTheme) Color.WHITE else Color.parseColor("#334155")
        val canopyColor = if (isDarkTheme) "#3FB8AF" else "#0D9488"

        style.addLayer(
            FillLayer(LAYER_AREAS_FILL, SRC_AREAS).withProperties(
                fillColor(Color.parseColor("#C9A24B")),
                fillOpacity(0.70f)
            )
        )
        style.addLayer(
            LineLayer(LAYER_AREAS_LINE, SRC_AREAS).withProperties(
                lineColor(buildingStroke),
                lineWidth(1.0f),
                lineOpacity(0.85f)
            )
        )
        style.addLayer(
            LineLayer(LAYER_ROADS, SRC_ROADS).withProperties(
                lineColor(Color.parseColor("#E76F51")),
                lineWidth(2.0f),
                lineOpacity(0.85f)
            )
        )
        style.addLayer(
            LineLayer(LAYER_CANOPY, SRC_CANOPY).withProperties(
                lineColor(Color.parseColor(canopyColor)),
                lineWidth(2.5f)
            )
        )

        style.addSource(GeoJsonSource(SRC_ROUTE, GeoRoute.routeToGeoJson(emptyList())))
        style.addSource(GeoJsonSource(SRC_PINS, GeoRoute.pinsToGeoJson(originCoord, destCoord)))

        val routeColor = if (isDarkTheme) "#38BDF8" else "#0284C7"
        val originColor = if (isDarkTheme) "#22C55E" else "#16A34A"
        val destColor = if (isDarkTheme) "#60A5FA" else "#2563EB"

        style.addLayer(
            LineLayer(LAYER_ROUTE, SRC_ROUTE).withProperties(
                lineColor(Color.parseColor(routeColor)),
                lineWidth(5.0f),
                lineCap(Property.LINE_CAP_ROUND),
                lineJoin(Property.LINE_JOIN_ROUND)
            )
        )

        style.addLayer(
            CircleLayer(LAYER_PINS, SRC_PINS).withProperties(
                circleRadius(8.0f),
                circleStrokeWidth(2.5f),
                circleStrokeColor(Color.WHITE),
                circleColor(
                    match(
                        get("pin"),
                        color(Color.parseColor(routeColor)),
                        stop("A", color(Color.parseColor(originColor))),
                        stop("B", color(Color.parseColor(destColor)))
                    )
                )
            )
        )
    }

    private fun updateRouteAndPins() {
        val style = mapLibreMap?.style ?: return

        style.getSourceAs<GeoJsonSource>(SRC_PINS)?.setGeoJson(
            GeoRoute.pinsToGeoJson(originCoord, destCoord)
        )

        val origin = originCoord
        val dest = destCoord
        if (origin == null || dest == null) {
            style.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(GeoRoute.routeToGeoJson(emptyList()))
            binding.routeResultBox.visibility = View.GONE
            return
        }

        val result = campusData.findRoute(origin, dest)
        if (result == null) {
            Toast.makeText(this, "Rute tidak ditemukan di jaringan jalan.", Toast.LENGTH_SHORT).show()
            binding.routeResultBox.visibility = View.GONE
            return
        }

        style.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(GeoRoute.routeToGeoJson(result.points))

        val totalSec = (result.totalMeters / WALK_SPEED_MPS).roundToInt()
        val timeText = if (totalSec < 60) "$totalSec dtk" else "${(totalSec / 60.0).roundToInt()} mnt"
        binding.tvDistanceTime.text = "${formatMeters(result.totalMeters)} · $timeText jalan kaki"
        binding.tvRouteDetails.text = "Jalan: ${formatMeters(result.roadMeters)} · Garis lurus: ${formatMeters(result.straightMeters)}"
        binding.routeResultBox.visibility = View.VISIBLE
    }

    private fun formatMeters(m: Double): String {
        return if (m < 1000) "${m.roundToInt()} m" else "${"%.2f".format(m / 1000.0)} km"
    }

    private fun checkForAppUpdate() {
        Thread {
            try {
                val url = URL("https://api.github.com/repos/Ameringkseh/ulbi.route/releases/latest")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val latestTag = json.optString("tag_name")
                    if (isNewerVersion(latestTag, BuildConfig.VERSION_NAME)) {
                        runOnUiThread {
                            binding.tvUpdateInfo.text = "Versi baru $latestTag tersedia (sekarang v${BuildConfig.VERSION_NAME})"
                            binding.updateBanner.visibility = View.VISIBLE
                            binding.btnUpdateApp.setOnClickListener {
                                val apkUri = Uri.parse("https://github.com/Ameringkseh/ulbi.route/releases/latest/download/ulbi-route.apk")
                                startActivity(Intent(Intent.ACTION_VIEW, apkUri))
                            }
                        }
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {
                // Offline or rate-limited: ignore silently.
            }
        }.start()
    }

    private fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = remoteTag.removePrefix("v").split(".").mapNotNull { it.toIntOrNull() }
        val localParts = currentVersion.removePrefix("v").split(".").mapNotNull { it.toIntOrNull() }
        if (remoteParts.size < 3 || localParts.size < 3) return false
        for (i in 0..2) {
            if (remoteParts[i] > localParts[i]) return true
            if (remoteParts[i] < localParts[i]) return false
        }
        return false
    }

    override fun onStart() {
        super.onStart()
        binding.mapView.onStart()
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        binding.mapView.onPause()
    }

    override fun onStop() {
        super.onStop()
        binding.mapView.onStop()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        binding.mapView.onLowMemory()
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.mapView.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        binding.mapView.onSaveInstanceState(outState)
        originCoord?.let {
            outState.putDouble(STATE_ORIGIN_LNG, it.lng)
            outState.putDouble(STATE_ORIGIN_LAT, it.lat)
        }
        destCoord?.let {
            outState.putDouble(STATE_DEST_LNG, it.lng)
            outState.putDouble(STATE_DEST_LAT, it.lat)
        }
        outState.putString(STATE_ORIGIN_TXT, binding.dropdownOrigin.text?.toString().orEmpty())
        outState.putString(STATE_DEST_TXT, binding.dropdownDestination.text?.toString().orEmpty())
        outState.putInt(STATE_BASEMAP, activeBasemap.ordinal)
        outState.putInt(STATE_FORMAT, activeFormat.ordinal)
    }
}
