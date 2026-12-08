package id.ac.ulbi.route

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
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
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var mapLibreMap: MapLibreMap? = null
    private lateinit var campusData: CampusData

    private var originCoord: Coord? = null
    private var destCoord: Coord? = null
    private var nextTapIsOrigin = true
    private var isDarkTheme = true

    private enum class BasemapMode { OSM, SATELIT, VMT_VECTOR, VMT_RASTER }
    private var activeBasemap = BasemapMode.OSM

    companion object {
        private const val ULBI_LAT = -6.8733285
        private const val ULBI_LNG = 107.5759695
        private const val DEFAULT_ZOOM = 17.0
        private const val GLOBE_ZOOM = 1.6
        private const val WALK_SPEED_MPS = 1.4
        private const val PREFS_NAME = "ulbi_route_prefs"
        private const val KEY_THEME = "theme_mode"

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
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val savedTheme = prefs.getString(KEY_THEME, null)
        val nightFlags = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        isDarkTheme = when (savedTheme) {
            "dark" -> true
            "light" -> false
            else -> nightFlags == Configuration.UI_MODE_NIGHT_YES
        }

        val rawGeoJson = assets.open("ulbi_lengkap.geojson").bufferedReader().use { it.readText() }
        campusData = GeoRoute.parseGeoJson(rawGeoJson)

        applyWindowInsets()
        applyGlassTheme()
        setupDropdowns()
        setupControls()

        binding.mapView.onCreate(savedInstanceState)
        binding.mapView.getMapAsync { map ->
            mapLibreMap = map
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(ULBI_LAT, ULBI_LNG))
                .zoom(DEFAULT_ZOOM)
                .build()

            applyStyle(map)

            map.addOnMapClickListener { point ->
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

    private fun applyWindowInsets() {
        val marginPx = (12 * resources.displayMetrics.density).roundToInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootLayout) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.topGlassCard.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = bars.top + marginPx
            }
            binding.bottomGlassCard.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = bars.bottom + marginPx
            }
            insets
        }
    }

    private fun applyGlassTheme() {
        val bgColor = Color.parseColor(if (isDarkTheme) "#07131A" else "#EEF3F7")
        val glassBg = Color.parseColor(if (isDarkTheme) "#CC0D1E28" else "#E0F8FAFC")
        val solidBg = Color.parseColor(if (isDarkTheme) "#E6112430" else "#F2FFFFFF")
        val border = Color.parseColor(if (isDarkTheme) "#3D5B6E" else "#CBD5E1")
        val textPrimary = Color.parseColor(if (isDarkTheme) "#F4F8FB" else "#0F172A")
        val textSecondary = Color.parseColor(if (isDarkTheme) "#B4C6D2" else "#475569")
        val accent = Color.parseColor(if (isDarkTheme) "#38BDF8" else "#0284C7")

        binding.rootLayout.setBackgroundColor(bgColor)
        binding.topGlassCard.setCardBackgroundColor(glassBg)
        binding.topGlassCard.strokeColor = border
        binding.bottomGlassCard.setCardBackgroundColor(glassBg)
        binding.bottomGlassCard.strokeColor = border
        binding.routeResultBox.setBackgroundColor(solidBg)

        binding.tvAppTitle.setTextColor(textPrimary)
        binding.tvAppSubtitle.setTextColor(textSecondary)
        binding.tvDistanceTime.setTextColor(accent)
        binding.tvRouteDetails.setTextColor(textSecondary)
        binding.tvHint.setTextColor(textSecondary)

        binding.dropdownOrigin.setTextColor(textPrimary)
        binding.dropdownDestination.setTextColor(textPrimary)
        binding.layoutOrigin.boxStrokeColor = border
        binding.layoutDestination.boxStrokeColor = border

        val borderState = ColorStateList.valueOf(border)
        listOf(
            binding.btnFocusUlbi, binding.btnGlobe, binding.btnTheme,
            binding.btnOsm, binding.btnSatelit, binding.btnVector, binding.btnRaster,
            binding.btnSwap, binding.btnReset
        ).forEach { btn ->
            btn.strokeColor = borderState
        }

        binding.btnFocusUlbi.setTextColor(accent)
        binding.btnGlobe.setTextColor(textPrimary)
        binding.btnTheme.setTextColor(textPrimary)
        binding.btnTheme.text = getString(if (isDarkTheme) R.string.btn_theme_light else R.string.btn_theme_dark)
        binding.btnSwap.setTextColor(textPrimary)
        binding.btnReset.setTextColor(textSecondary)
        listOf(binding.btnOsm, binding.btnSatelit, binding.btnVector, binding.btnRaster).forEach {
            it.setTextColor(textPrimary)
        }

        val controller = WindowCompat.getInsetsController(window, binding.root)
        controller.isAppearanceLightStatusBars = !isDarkTheme
        controller.isAppearanceLightNavigationBars = !isDarkTheme
    }

    private fun setupDropdowns() {
        val names = campusData.doors.map { it.name }
        val originAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, names)
        val destAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, names)

        binding.dropdownOrigin.setAdapter(originAdapter)
        binding.dropdownDestination.setAdapter(destAdapter)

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
                600
            )
        }

        binding.btnGlobe.setOnClickListener {
            mapLibreMap?.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(ULBI_LAT, ULBI_LNG))
                        .zoom(GLOBE_ZOOM)
                        .tilt(25.0)
                        .build()
                ),
                900
            )
        }

        binding.btnTheme.setOnClickListener {
            isDarkTheme = !isDarkTheme
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putString(KEY_THEME, if (isDarkTheme) "dark" else "light")
                .apply()
            applyGlassTheme()
            mapLibreMap?.let { applyStyle(it) }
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

        binding.toggleBasemap.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val nextMode = when (checkedId) {
                R.id.btnOsm -> BasemapMode.OSM
                R.id.btnSatelit -> BasemapMode.SATELIT
                R.id.btnVector -> BasemapMode.VMT_VECTOR
                R.id.btnRaster -> BasemapMode.VMT_RASTER
                else -> BasemapMode.OSM
            }
            if (nextMode != activeBasemap) {
                activeBasemap = nextMode
                mapLibreMap?.let { applyStyle(it) }
            }
        }
    }

    private fun applyStyle(map: MapLibreMap) {
        val styleJson = buildStyleJson(activeBasemap)
        map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
            addCampusOverlayLayers(style)
            updateRouteAndPins()
        }
    }

    private fun buildStyleJson(mode: BasemapMode): String {
        val sources = StringBuilder()
        val layers = StringBuilder()
        val bgHex = if (isDarkTheme) "#07131a" else "#eef3f7"

        layers.append("""{"id":"bg","type":"background","paint":{"background-color":"$bgHex"}}""")

        when (mode) {
            BasemapMode.OSM -> {
                sources.append(
                    """
                    "osm": {
                      "type": "raster",
                      "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
                      "tileSize": 256,
                      "maxzoom": 19
                    }
                    """.trimIndent()
                )
                layers.append(""",{"id":"osm-layer","type":"raster","source":"osm"}""")
            }
            BasemapMode.SATELIT -> {
                sources.append(
                    """
                    "satelit": {
                      "type": "raster",
                      "tiles": ["https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"],
                      "tileSize": 256,
                      "maxzoom": 19
                    }
                    """.trimIndent()
                )
                layers.append(""",{"id":"satelit-layer","type":"raster","source":"satelit"}""")
            }
            BasemapMode.VMT_RASTER -> {
                sources.append(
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
                layers.append(""",{"id":"vmt-raster-layer","type":"raster","source":"ulbi_raster"}""")
            }
            BasemapMode.VMT_VECTOR -> {
                sources.append(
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
                val roadColor = if (isDarkTheme) "#38bdf8" else "#0284c7"
                layers.append(
                    """,
                    {"id":"vmt-bangunan","type":"fill","source":"ulbi_vector","source-layer":"bangunan","paint":{"fill-color":"#c9a24b","fill-opacity":0.85}},
                    {"id":"vmt-jalan","type":"line","source":"ulbi_vector","source-layer":"jalan","paint":{"line-color":"$roadColor","line-width":2.0}},
                    {"id":"vmt-kanopi","type":"line","source":"ulbi_vector","source-layer":"kanopi","paint":{"line-color":"#22c55e","line-width":2.0}}
                    """.trimIndent()
                )
            }
        }

        return """
        {
          "version": 8,
          "sources": { $sources },
          "layers": [ $layers ]
        }
        """.trimIndent()
    }

    private fun addCampusOverlayLayers(style: Style) {
        // Always include local GeoJSON campus geometry so buildings & roads remain visible
        // offline or while remote VMT tiles are loading/propagating.
        style.addSource(GeoJsonSource(SRC_AREAS, campusData.areasGeoJson))
        style.addSource(GeoJsonSource(SRC_ROADS, campusData.roadsGeoJson))
        style.addSource(GeoJsonSource(SRC_CANOPY, campusData.canopyGeoJson))

        val buildingStroke = if (isDarkTheme) Color.WHITE else Color.parseColor("#334155")
        val roadFallbackColor = if (isDarkTheme) "#64748B" else "#475569"

        style.addLayer(
            FillLayer(LAYER_AREAS_FILL, SRC_AREAS).withProperties(
                fillColor(Color.parseColor("#C9A24B")),
                fillOpacity(if (activeBasemap == BasemapMode.VMT_VECTOR) 0.55f else 0.72f)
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
                lineColor(Color.parseColor(roadFallbackColor)),
                lineWidth(1.6f),
                lineOpacity(0.8f)
            )
        )
        style.addLayer(
            LineLayer(LAYER_CANOPY, SRC_CANOPY).withProperties(
                lineColor(Color.parseColor("#22C55E")),
                lineWidth(2.0f)
            )
        )

        style.addSource(GeoJsonSource(SRC_ROUTE, GeoRoute.routeToGeoJson(emptyList())))
        style.addSource(GeoJsonSource(SRC_PINS, GeoRoute.pinsToGeoJson(originCoord, destCoord)))

        val routeColor = if (isDarkTheme) "#38BDF8" else "#0284C7"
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
                        stop("A", color(Color.parseColor("#22C55E"))),
                        stop("B", color(Color.parseColor("#EF4444")))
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
    }
}
