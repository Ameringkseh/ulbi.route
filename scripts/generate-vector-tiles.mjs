import fs from "node:fs";
import path from "node:path";
import geojsonvt from "geojson-vt";
import vtpbf from "vt-pbf";

const GEOJSON_PATH = path.resolve("data/ulbi_lengkap.geojson");
const OUT_DIR = path.resolve("vmt");
const MIN_ZOOM = 0;
const MAX_ZOOM = 21;
const EXTENT = 4096;
const BUFFER = 64;

function lonToTileX(lon, z) {
    return Math.floor(((lon + 180) / 360) * (1 << z));
}

function latToTileY(lat, z) {
    const rad = (lat * Math.PI) / 180;
    return Math.floor(((1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2) * (1 << z));
}

function computeBBox(features) {
    let minLng = 180;
    let maxLng = -180;
    let minLat = 90;
    let maxLat = -90;
    const walk = (c) => {
        if (typeof c[0] === "number") {
            if (c[0] < minLng) minLng = c[0];
            if (c[0] > maxLng) maxLng = c[0];
            if (c[1] < minLat) minLat = c[1];
            if (c[1] > maxLat) maxLat = c[1];
        } else {
            for (const item of c) walk(item);
        }
    };
    for (const f of features) {
        if (f.geometry?.coordinates) walk(f.geometry.coordinates);
    }
    return [minLng, minLat, maxLng, maxLat];
}

function splitLayers(fc) {
    const groups = {
        bangunan: [],
        batas: [],
        jalan: [],
        kanopi: [],
        pintu: [],
    };

    for (const f of fc.features) {
        if (!f.geometry) continue;
        const gType = f.geometry.type;
        const jenis = f.properties?.jenis || "";
        if (gType === "Polygon" || gType === "MultiPolygon") {
            groups.bangunan.push(f);
        } else if (jenis === "jalan" && gType === "LineString") {
            groups.jalan.push(f);
        } else if (jenis === "jalur" && (gType === "LineString" || gType === "MultiLineString")) {
            groups.kanopi.push(f);
        } else if (jenis === "belum_diklasifikasi" && gType === "LineString") {
            groups.batas.push(f);
        } else if (jenis === "pintu" && gType === "Point") {
            groups.pintu.push(f);
        }
    }
    return groups;
}

function main() {
    const fc = JSON.parse(fs.readFileSync(GEOJSON_PATH, "utf8"));
    const bounds = computeBBox(fc.features);
    const groups = splitLayers(fc);

    const vtOptions = {
        maxZoom: MAX_ZOOM,
        indexMaxZoom: MAX_ZOOM,
        indexMaxPoints: 0,
        tolerance: 1,
        extent: EXTENT,
        buffer: BUFFER,
    };

    const indexes = {};
    for (const [name, features] of Object.entries(groups)) {
        if (features.length > 0) {
            indexes[name] = geojsonvt({ type: "FeatureCollection", features }, vtOptions);
        }
    }

    fs.rmSync(OUT_DIR, { recursive: true, force: true });
    fs.mkdirSync(OUT_DIR, { recursive: true });

    let total = 0;
    const summary = [];

    for (let z = MIN_ZOOM; z <= MAX_ZOOM; z++) {
        const x0 = Math.max(0, lonToTileX(bounds[0], z));
        const x1 = Math.min((1 << z) - 1, lonToTileX(bounds[2], z));
        const y0 = Math.max(0, latToTileY(bounds[3], z));
        const y1 = Math.min((1 << z) - 1, latToTileY(bounds[1], z));

        let zoomCount = 0;
        for (let x = x0; x <= x1; x++) {
            for (let y = y0; y <= y1; y++) {
                const tileLayers = {};
                let hasFeatures = false;
                for (const [name, idx] of Object.entries(indexes)) {
                    const tile = idx.getTile(z, x, y);
                    if (tile && tile.features && tile.features.length > 0) {
                        tileLayers[name] = tile;
                        hasFeatures = true;
                    }
                }
                if (!hasFeatures) continue;

                const buf = Buffer.from(vtpbf.fromGeojsonVt(tileLayers, { version: 2 }));
                const dir = path.join(OUT_DIR, String(z), String(x));
                fs.mkdirSync(dir, { recursive: true });
                fs.writeFileSync(path.join(dir, `${y}.pbf`), buf);
                zoomCount++;
                total++;
            }
        }
        summary.push({ z, x0, x1, y0, y1, count: zoomCount });
    }

    const tileJson = {
        tilejson: "2.2.0",
        name: "VMT Kampus ULBI (Vector .pbf)",
        description: "Piramida Vector Map Tile (MVT/.pbf) dari GeoJSON Kampus ULBI",
        scheme: "xyz",
        format: "pbf",
        minzoom: MIN_ZOOM,
        maxzoom: MAX_ZOOM,
        bounds,
        center: [
            (bounds[0] + bounds[2]) / 2,
            (bounds[1] + bounds[3]) / 2,
            17,
        ],
        tiles: ["https://ameringkseh.github.io/ulbi.route/vmt/{z}/{x}/{y}.pbf"],
        vector_layers: [
            {
                id: "bangunan",
                fields: {
                    id: "String",
                    nama: "String",
                    jenis: "String",
                    luas_m2: "Number",
                    fill: "String",
                },
            },
            {
                id: "batas",
                fields: { jenis: "String" },
            },
            {
                id: "jalan",
                fields: { jenis: "String", tipe: "String", panjang_m: "Number" },
            },
            {
                id: "kanopi",
                fields: { jenis: "String" },
            },
            {
                id: "pintu",
                fields: { bangunan_id: "String", nama: "String", jenis: "String" },
            },
        ],
    };

    fs.writeFileSync(path.join(OUT_DIR, "tiles.json"), JSON.stringify(tileJson, null, 2));
    console.log(`Generated ${total} vector tiles (.pbf) across z=${MIN_ZOOM}..${MAX_ZOOM}`);
    console.table(summary);
}

main();
