package id.ac.ulbi.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoRouteTest {
    @Test
    fun haversine_returnsZeroForIdenticalPoints() {
        val p = Coord(107.5759, -6.8733)
        assertEquals(0.0, GeoRoute.haversineMeters(p, p), 0.001)
    }

    @Test
    fun findRoute_findsShortestPathAcrossConnectedSegments() {
        val geoJson = """
        {
          "type": "FeatureCollection",
          "features": [
            {
              "type": "Feature",
              "properties": { "jenis": "jalan" },
              "geometry": {
                "type": "LineString",
                "coordinates": [
                  [107.5750, -6.8730],
                  [107.5755, -6.8730],
                  [107.5760, -6.8730]
                ]
              }
            },
            {
              "type": "Feature",
              "properties": { "jenis": "pintu", "bangunan_id": "g1", "nama": "Gedung A" },
              "geometry": { "type": "Point", "coordinates": [107.5750, -6.8730] }
            },
            {
              "type": "Feature",
              "properties": { "jenis": "pintu", "bangunan_id": "g2", "nama": "Gedung B" },
              "geometry": { "type": "Point", "coordinates": [107.5760, -6.8730] }
            }
          ]
        }
        """.trimIndent()

        val data = GeoRoute.parseGeoJson(geoJson)
        assertEquals(2, data.doors.size)
        val route = data.findRoute(data.doors[0].coord, data.doors[1].coord)
        assertNotNull(route)
        assertTrue(route!!.totalMeters > 50.0)
        assertTrue(route.points.size >= 3)
    }
}
