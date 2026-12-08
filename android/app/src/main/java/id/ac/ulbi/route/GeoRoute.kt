package id.ac.ulbi.route

import org.json.JSONArray
import org.json.JSONObject
import java.util.PriorityQueue
import kotlin.math.*

data class Coord(val lng: Double, val lat: Double) {
    fun key(): String = "${"%.7f".format(java.util.Locale.US, lng)},${"%.7f".format(java.util.Locale.US, lat)}"
}

data class Door(
    val buildingId: String,
    val name: String,
    val coord: Coord
)

data class RouteResult(
    val points: List<Coord>,
    val totalMeters: Double,
    val roadMeters: Double,
    val straightMeters: Double
)

class CampusData(
    val rawGeoJson: String,
    val areasGeoJson: String,
    val roadsGeoJson: String,
    val canopyGeoJson: String,
    val doors: List<Door>,
    private val roadSegments: List<List<Coord>>
) {
    private val adjacency: Map<String, MutableList<Pair<String, Double>>>
    private val nodes: Map<String, Coord>

    init {
        val adj = HashMap<String, MutableList<Pair<String, Double>>>()
        val nodeMap = HashMap<String, Coord>()

        for (seg in roadSegments) {
            for (i in 0 until seg.size - 1) {
                val a = seg[i]
                val b = seg[i + 1]
                val ka = a.key()
                val kb = b.key()
                nodeMap[ka] = a
                nodeMap[kb] = b
                val dist = GeoRoute.haversineMeters(a, b)
                adj.getOrPut(ka) { mutableListOf() }.add(kb to dist)
                adj.getOrPut(kb) { mutableListOf() }.add(ka to dist)
            }
        }
        adjacency = adj
        nodes = nodeMap
    }

    fun findRoute(origin: Coord, destination: Coord): RouteResult? {
        if (nodes.isEmpty()) return null

        val startKey = nearestNodeKey(origin) ?: return null
        val endKey = nearestNodeKey(destination) ?: return null
        val startNode = nodes[startKey] ?: return null
        val endNode = nodes[endKey] ?: return null

        val dist = HashMap<String, Double>()
        val prev = HashMap<String, String>()
        val pq = PriorityQueue<Pair<String, Double>>(compareBy { it.second })

        dist[startKey] = 0.0
        pq.add(startKey to 0.0)

        while (pq.isNotEmpty()) {
            val (u, d) = pq.poll() ?: break
            if (d > (dist[u] ?: Double.MAX_VALUE)) continue
            if (u == endKey) break

            for ((v, w) in adjacency[u].orEmpty()) {
                val nd = d + w
                if (nd < (dist[v] ?: Double.MAX_VALUE)) {
                    dist[v] = nd
                    prev[v] = u
                    pq.add(v to nd)
                }
            }
        }

        val roadMeters = dist[endKey] ?: return null
        val path = ArrayList<Coord>()
        var cur: String? = endKey
        while (cur != null) {
            nodes[cur]?.let { path.add(it) }
            cur = prev[cur]
        }
        path.reverse()

        val fullPath = ArrayList<Coord>(path.size + 2)
        val snapStart = GeoRoute.haversineMeters(origin, startNode)
        val snapEnd = GeoRoute.haversineMeters(endNode, destination)
        if (snapStart > 0.5) fullPath.add(origin)
        fullPath.addAll(path)
        if (snapEnd > 0.5) fullPath.add(destination)

        val totalMeters = roadMeters + snapStart + snapEnd
        val straightMeters = GeoRoute.haversineMeters(origin, destination)

        return RouteResult(
            points = fullPath,
            totalMeters = totalMeters,
            roadMeters = roadMeters,
            straightMeters = straightMeters
        )
    }

    private fun nearestNodeKey(target: Coord): String? {
        var bestKey: String? = null
        var bestDist = Double.MAX_VALUE
        for ((k, c) in nodes) {
            val d = GeoRoute.haversineMeters(target, c)
            if (d < bestDist) {
                bestDist = d
                bestKey = k
            }
        }
        return bestKey
    }
}

object GeoRoute {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun haversineMeters(a: Coord, b: Coord): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val sinLat = sin(dLat / 2.0)
        val sinLng = sin(dLng / 2.0)
        val h = sinLat * sinLat + cos(lat1) * cos(lat2) * sinLng * sinLng
        return 2.0 * EARTH_RADIUS_M * atan2(sqrt(h), sqrt(1.0 - h))
    }

    fun parseGeoJson(raw: String): CampusData {
        val root = JSONObject(raw)
        val features = root.optJSONArray("features") ?: JSONArray()

        val areaFeatures = JSONArray()
        val roadFeatures = JSONArray()
        val canopyFeatures = JSONArray()
        val doors = ArrayList<Door>()
        val roadSegments = ArrayList<List<Coord>>()

        for (i in 0 until features.length()) {
            val f = features.getJSONObject(i)
            val props = f.optJSONObject("properties") ?: JSONObject()
            val geom = f.optJSONObject("geometry") ?: continue
            val geomType = geom.optString("type")
            val jenis = props.optString("jenis")

            when {
                geomType.contains("Polygon") -> areaFeatures.put(f)
                jenis == "jalur" -> canopyFeatures.put(f)
                jenis == "jalan" -> {
                    roadFeatures.put(f)
                    if (geomType == "LineString") {
                        extractLine(geom.getJSONArray("coordinates"))?.let { roadSegments.add(it) }
                    } else if (geomType == "MultiLineString") {
                        val lines = geom.getJSONArray("coordinates")
                        for (j in 0 until lines.length()) {
                            extractLine(lines.getJSONArray(j))?.let { roadSegments.add(it) }
                        }
                    }
                }
                jenis == "pintu" && geomType == "Point" -> {
                    val coords = geom.getJSONArray("coordinates")
                    val bid = props.optString("bangunan_id")
                    val name = props.optString("nama")
                    if (bid.isNotEmpty() && name.isNotEmpty()) {
                        doors.add(Door(bid, name, Coord(coords.getDouble(0), coords.getDouble(1))))
                    }
                }
            }
        }

        doors.sortBy { it.name }

        return CampusData(
            rawGeoJson = raw,
            areasGeoJson = wrapFeatureCollection(areaFeatures),
            roadsGeoJson = wrapFeatureCollection(roadFeatures),
            canopyGeoJson = wrapFeatureCollection(canopyFeatures),
            doors = doors,
            roadSegments = roadSegments
        )
    }

    fun routeToGeoJson(points: List<Coord>): String {
        val coords = JSONArray()
        for (p in points) {
            coords.put(JSONArray().put(p.lng).put(p.lat))
        }
        val feature = JSONObject().apply {
            put("type", "Feature")
            put("properties", JSONObject())
            put("geometry", JSONObject().apply {
                put("type", "LineString")
                put("coordinates", coords)
            })
        }
        return wrapFeatureCollection(JSONArray().put(feature))
    }

    fun pinsToGeoJson(origin: Coord?, destination: Coord?): String {
        val arr = JSONArray()
        origin?.let { arr.put(pointFeature(it, "A")) }
        destination?.let { arr.put(pointFeature(it, "B")) }
        return wrapFeatureCollection(arr)
    }

    private fun pointFeature(coord: Coord, label: String): JSONObject {
        return JSONObject().apply {
            put("type", "Feature")
            put("properties", JSONObject().put("pin", label))
            put("geometry", JSONObject().apply {
                put("type", "Point")
                put("coordinates", JSONArray().put(coord.lng).put(coord.lat))
            })
        }
    }

    private fun extractLine(arr: JSONArray): List<Coord>? {
        if (arr.length() < 2) return null
        val list = ArrayList<Coord>(arr.length())
        for (i in 0 until arr.length()) {
            val pt = arr.getJSONArray(i)
            list.add(Coord(pt.getDouble(0), pt.getDouble(1)))
        }
        return list
    }

    private fun wrapFeatureCollection(features: JSONArray): String {
        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
    }
}
