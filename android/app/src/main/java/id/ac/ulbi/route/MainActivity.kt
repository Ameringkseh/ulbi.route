package id.ac.ulbi.route

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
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

    private enum class BasemapMode { OSM, SATELIT, VMT_VECTOR, VMT_RASTER }
    private var activeBasemap = BasemapMode.OSM

    companion object {
        private const val ULBI_LAT = -6.8733285
        private const val ULBI_LNG = 107.5759695
        private const val DEFAULT_ZOOM = 17.0
        private const val WALK_SPEED_MPS = 1.4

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

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val rawGeoJson = assets.open("ulbi_lengkap.geojson").bufferedReader().use { it.readText() }
        campusData = GeoRoute.parseGeoJson(rawGeoJson)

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
                        .build()
                ),
                600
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

        layers.append("""{"id":"bg","type":"background","paint":{"background-color":"#07131a"}}""")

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
                      "maxzoom": 21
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
                      "maxzoom": 21
                    }
                    """.trimIndent()
                )
                layers.append(
                    """,
                    {"id":"vmt-bangunan","type":"fill","source":"ulbi_vector","source-layer":"bangunan","paint":{"fill-color":"#c9a24b","fill-opacity":0.85}},
                    {"id":"vmt-jalan","type":"line","source":"ulbi_vector","source-layer":"jalan","paint":{"line-color":"#38bdf8","line-width":2.0}},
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
        if (activeBasemap != BasemapMode.VMT_VECTOR) {
            style.addSource(GeoJsonSource(SRC_AREAS, campusData.areasGeoJson))
            style.addSource(GeoJsonSource(SRC_ROADS, campusData.roadsGeoJson))
            style.addSource(GeoJsonSource(SRC_CANOPY, campusData.canopyGeoJson))

            style.addLayer(
                FillLayer(LAYER_AREAS_FILL, SRC_AREAS).withProperties(
                    fillColor(Color.parseColor("#C9A24B")),
                    fillOpacity(0.72f)
                )
            )
            style.addLayer(
                LineLayer(LAYER_AREAS_LINE, SRC_AREAS).withProperties(
                    lineColor(Color.WHITE),
                    lineWidth(1.0f),
                    lineOpacity(0.85f)
                )
            )
            style.addLayer(
                LineLayer(LAYER_ROADS, SRC_ROADS).withProperties(
                    lineColor(Color.parseColor("#64748B")),
                    lineWidth(1.5f),
                    lineOpacity(0.75f)
                )
            )
            style.addLayer(
                LineLayer(LAYER_CANOPY, SRC_CANOPY).withProperties(
                    lineColor(Color.parseColor("#22C55E")),
                    lineWidth(2.0f)
                )
            )
        }

        style.addSource(GeoJsonSource(SRC_ROUTE, GeoRoute.routeToGeoJson(emptyList())))
        style.addSource(GeoJsonSource(SRC_PINS, GeoRoute.pinsToGeoJson(originCoord, destCoord)))

        style.addLayer(
            LineLayer(LAYER_ROUTE, SRC_ROUTE).withProperties(
                lineColor(Color.parseColor("#38BDF8")),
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
                        color(Color.parseColor("#38BDF8")),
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
