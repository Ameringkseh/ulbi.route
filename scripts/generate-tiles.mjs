import fs from "node:fs";
import path from "node:path";
import zlib from "node:zlib";

const GEOJSON_PATH = path.resolve("data/ulbi_lengkap.geojson");
const OUT_DIR = path.resolve("tiles");
const MIN_ZOOM = 14;
const MAX_ZOOM = 21;
const TILE_SIZE = 256;
const SS = 2; // 2x supersampling for anti-aliased rendering
const CANVAS_SIZE = TILE_SIZE * SS;
const PADDING_DEG = 0.0018;

// ---------- Web Mercator (EPSG:3857) helpers ----------
function lonToTileX(lon, z) {
    return ((lon + 180) / 360) * (1 << z);
}

function latToTileY(lat, z) {
    const rad = (lat * Math.PI) / 180;
    return ((1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2) * (1 << z);
}

// ---------- Color & PNG helpers ----------
function parseHexColor(hex, alpha = 255) {
    if (!hex || typeof hex !== "string") return [201, 162, 75, alpha];
    const clean = hex.replace("#", "").trim();
    if (clean.length === 3) {
        const r = parseInt(clean[0] + clean[0], 16);
        const g = parseInt(clean[1] + clean[1], 16);
        const b = parseInt(clean[2] + clean[2], 16);
        return [r, g, b, alpha];
    }
    if (clean.length === 6) {
        const r = parseInt(clean.slice(0, 2), 16);
        const g = parseInt(clean.slice(2, 4), 16);
        const b = parseInt(clean.slice(4, 6), 16);
        return [r, g, b, alpha];
    }
    return [201, 162, 75, alpha];
}

const CRC_TABLE = (() => {
    const t = new Uint32Array(256);
    for (let n = 0; n < 256; n++) {
        let c = n;
        for (let k = 0; k < 8; k++) {
            c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
        }
        t[n] = c >>> 0;
    }
    return t;
})();

function crc32(buf) {
    let c = 0xffffffff;
    for (let i = 0; i < buf.length; i++) {
        c = CRC_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
    }
    return (c ^ 0xffffffff) >>> 0;
}

function pngChunk(type, data) {
    const typeBuf = Buffer.from(type, "ascii");
    const lenBuf = Buffer.alloc(4);
    lenBuf.writeUInt32BE(data.length, 0);
    const crcBuf = Buffer.alloc(4);
    crcBuf.writeUInt32BE(crc32(Buffer.concat([typeBuf, data])), 0);
    return Buffer.concat([lenBuf, typeBuf, data, crcBuf]);
}

function encodePNG(width, height, rgba) {
    const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
    const ihdr = Buffer.alloc(13);
    ihdr.writeUInt32BE(width, 0);
    ihdr.writeUInt32BE(height, 4);
    ihdr[8] = 8; // bit depth
    ihdr[9] = 6; // RGBA
    ihdr[10] = 0;
    ihdr[11] = 0;
    ihdr[12] = 0;

    const stride = width * 4;
    const raw = Buffer.alloc((stride + 1) * height);
    for (let y = 0; y < height; y++) {
        const rowStart = y * (stride + 1);
        raw[rowStart] = 0; // filter type 0 (None)
        rgba.copy(raw, rowStart + 1, y * stride, (y + 1) * stride);
    }

    const idat = zlib.deflateSync(raw, { level: 6 });
    return Buffer.concat([
        sig,
        pngChunk("IHDR", ihdr),
        pngChunk("IDAT", idat),
        pngChunk("IEND", Buffer.alloc(0)),
    ]);
}

// ---------- Software 2D Rasterizer ----------
function createBuffer(size, bg) {
    const buf = Buffer.alloc(size * size * 4);
    for (let i = 0; i < buf.length; i += 4) {
        buf[i] = bg[0];
        buf[i + 1] = bg[1];
        buf[i + 2] = bg[2];
        buf[i + 3] = bg[3];
    }
    return buf;
}

function blendPixel(buf, size, x, y, color) {
    if (x < 0 || y < 0 || x >= size || y >= size) return;
    const idx = (y * size + x) * 4;
    const a = color[3] / 255;
    if (a <= 0) return;
    if (a >= 1) {
        buf[idx] = color[0];
        buf[idx + 1] = color[1];
        buf[idx + 2] = color[2];
        buf[idx + 3] = 255;
        return;
    }
    const inv = 1 - a;
    buf[idx] = Math.round(color[0] * a + buf[idx] * inv);
    buf[idx + 1] = Math.round(color[1] * a + buf[idx + 1] * inv);
    buf[idx + 2] = Math.round(color[2] * a + buf[idx + 2] * inv);
    buf[idx + 3] = Math.min(255, Math.round(color[3] + buf[idx + 3] * inv));
}

function fillCircle(buf, size, cx, cy, radius, color) {
    const r2 = radius * radius;
    const minX = Math.max(0, Math.floor(cx - radius));
    const maxX = Math.min(size - 1, Math.ceil(cx + radius));
    const minY = Math.max(0, Math.floor(cy - radius));
    const maxY = Math.min(size - 1, Math.ceil(cy + radius));
    for (let y = minY; y <= maxY; y++) {
        const dy = y - cy;
        for (let x = minX; x <= maxX; x++) {
            const dx = x - cx;
            if (dx * dx + dy * dy <= r2) {
                blendPixel(buf, size, x, y, color);
            }
        }
    }
}

function drawSegment(buf, size, x0, y0, x1, y1, width, color) {
    const half = width / 2;
    const minX = Math.max(0, Math.floor(Math.min(x0, x1) - half - 1));
    const maxX = Math.min(size - 1, Math.ceil(Math.max(x0, x1) + half + 1));
    const minY = Math.max(0, Math.floor(Math.min(y0, y1) - half - 1));
    const maxY = Math.min(size - 1, Math.ceil(Math.max(y0, y1) + half + 1));

    const vx = x1 - x0;
    const vy = y1 - y0;
    const len2 = vx * vx + vy * vy;
    const r2 = half * half;

    for (let y = minY; y <= maxY; y++) {
        for (let x = minX; x <= maxX; x++) {
            let t = 0;
            if (len2 > 0) {
                t = ((x - x0) * vx + (y - y0) * vy) / len2;
                if (t < 0) t = 0;
                else if (t > 1) t = 1;
            }
            const px = x0 + t * vx;
            const py = y0 + t * vy;
            const dx = x - px;
            const dy = y - py;
            if (dx * dx + dy * dy <= r2) {
                blendPixel(buf, size, x, y, color);
            }
        }
    }
}

function fillPolygonRings(buf, size, rings, color) {
    let minY = size;
    let maxY = -1;
    for (const ring of rings) {
        for (const pt of ring) {
            if (pt[1] < minY) minY = pt[1];
            if (pt[1] > maxY) maxY = pt[1];
        }
    }
    const yStart = Math.max(0, Math.floor(minY));
    const yEnd = Math.min(size - 1, Math.ceil(maxY));

    for (let y = yStart; y <= yEnd; y++) {
        const sy = y + 0.5;
        const nodes = [];
        for (const ring of rings) {
            for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
                const yi = ring[i][1];
                const yj = ring[j][1];
                if ((yi < sy && yj >= sy) || (yj < sy && yi >= sy)) {
                    const xi = ring[i][0];
                    const xj = ring[j][0];
                    nodes.push(xi + ((sy - yi) / (yj - yi)) * (xj - xi));
                }
            }
        }
        nodes.sort((a, b) => a - b);
        for (let i = 0; i < nodes.length - 1; i += 2) {
            const x0 = Math.max(0, Math.ceil(nodes[i] - 0.5));
            const x1 = Math.min(size - 1, Math.floor(nodes[i + 1] - 0.5));
            for (let x = x0; x <= x1; x++) {
                blendPixel(buf, size, x, y, color);
            }
        }
    }
}

function downsample2x(hiBuf, outSize) {
    const lo = Buffer.alloc(outSize * outSize * 4);
    const hiSize = outSize * 2;
    for (let y = 0; y < outSize; y++) {
        const sy = y * 2;
        for (let x = 0; x < outSize; x++) {
            const sx = x * 2;
            const i00 = (sy * hiSize + sx) * 4;
            const i10 = (sy * hiSize + sx + 1) * 4;
            const i01 = ((sy + 1) * hiSize + sx) * 4;
            const i11 = ((sy + 1) * hiSize + sx + 1) * 4;
            const o = (y * outSize + x) * 4;
            lo[o] = (hiBuf[i00] + hiBuf[i10] + hiBuf[i01] + hiBuf[i11]) >> 2;
            lo[o + 1] = (hiBuf[i00 + 1] + hiBuf[i10 + 1] + hiBuf[i01 + 1] + hiBuf[i11 + 1]) >> 2;
            lo[o + 2] = (hiBuf[i00 + 2] + hiBuf[i10 + 2] + hiBuf[i01 + 2] + hiBuf[i11 + 2]) >> 2;
            lo[o + 3] = (hiBuf[i00 + 3] + hiBuf[i10 + 3] + hiBuf[i01 + 3] + hiBuf[i11 + 3]) >> 2;
        }
    }
    return lo;
}

// ---------- GeoJSON preprocessing ----------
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
    return {
        minLng: minLng - PADDING_DEG,
        maxLng: maxLng + PADDING_DEG,
        minLat: minLat - PADDING_DEG,
        maxLat: maxLat + PADDING_DEG,
    };
}

function projectRing(ring, z, tx, ty) {
    return ring.map(([lon, lat]) => [
        (lonToTileX(lon, z) - tx) * CANVAS_SIZE,
        (latToTileY(lat, z) - ty) * CANVAS_SIZE,
    ]);
}

function getFeatureBBox(coords) {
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
    walk(coords);
    return { minLng, maxLng, minLat, maxLat };
}

function renderTile(layers, z, tx, ty) {
    const hiBuf = createBuffer(CANVAS_SIZE, [244, 246, 249, 255]);
    const scaleFactor = Math.max(0.6, (z - 13) * 0.45);

    // Subtle tile grid lines on low/mid zoom or subtle campus ground
    // 1. Polygons (belum_diklasifikasi first, then gedung & fasilitas)
    for (const item of layers.polygons) {
        const ringsList = item.type === "Polygon" ? [item.coords] : item.coords;
        for (const poly of ringsList) {
            const proj = poly.map((r) => projectRing(r, z, tx, ty));
            fillPolygonRings(hiBuf, CANVAS_SIZE, proj, item.fill);
            for (const r of proj) {
                for (let i = 0; i < r.length - 1; i++) {
                    drawSegment(
                        hiBuf,
                        CANVAS_SIZE,
                        r[i][0],
                        r[i][1],
                        r[i + 1][0],
                        r[i + 1][1],
                        Math.max(1.5, 1.2 * scaleFactor),
                        item.stroke
                    );
                }
            }
        }
    }

    // 2. Boundary / belum_diklasifikasi lines
    for (const item of layers.batas) {
        const proj = projectRing(item.coords, z, tx, ty);
        for (let i = 0; i < proj.length - 1; i++) {
            drawSegment(
                hiBuf,
                CANVAS_SIZE,
                proj[i][0],
                proj[i][1],
                proj[i + 1][0],
                proj[i + 1][1],
                Math.max(2, 1.6 * scaleFactor),
                [154, 165, 175, 220]
            );
        }
    }

    // 3. Roads (jalan) with white casing + coral core
    const roadWidth = Math.max(2.2, 2.2 * scaleFactor);
    for (const item of layers.jalan) {
        const proj = projectRing(item.coords, z, tx, ty);
        for (let i = 0; i < proj.length - 1; i++) {
            drawSegment(
                hiBuf,
                CANVAS_SIZE,
                proj[i][0],
                proj[i][1],
                proj[i + 1][0],
                proj[i + 1][1],
                roadWidth + 2,
                [255, 255, 255, 230]
            );
        }
    }
    for (const item of layers.jalan) {
        const proj = projectRing(item.coords, z, tx, ty);
        for (let i = 0; i < proj.length - 1; i++) {
            drawSegment(
                hiBuf,
                CANVAS_SIZE,
                proj[i][0],
                proj[i][1],
                proj[i + 1][0],
                proj[i + 1][1],
                roadWidth,
                [231, 111, 81, 235]
            );
        }
    }

    // 4. Canopy paths (jalur)
    for (const item of layers.kanopi) {
        const lines = item.type === "MultiLineString" ? item.coords : [item.coords];
        for (const line of lines) {
            const proj = projectRing(line, z, tx, ty);
            for (let i = 0; i < proj.length - 1; i++) {
                drawSegment(
                    hiBuf,
                    CANVAS_SIZE,
                    proj[i][0],
                    proj[i][1],
                    proj[i + 1][0],
                    proj[i + 1][1],
                    Math.max(2.5, 2.8 * scaleFactor),
                    [63, 184, 175, 245]
                );
            }
        }
    }

    // 5. Doors (pintu) visible at detailed zoom levels (z >= 18)
    if (z >= 18) {
        const r = Math.max(3, 1.8 * scaleFactor);
        for (const pt of layers.pintu) {
            const px = (lonToTileX(pt.coords[0], z) - tx) * CANVAS_SIZE;
            const py = (latToTileY(pt.coords[1], z) - ty) * CANVAS_SIZE;
            if (px < -r || py < -r || px > CANVAS_SIZE + r || py > CANVAS_SIZE + r) continue;
            fillCircle(hiBuf, CANVAS_SIZE, px, py, r + 1.5, [255, 255, 255, 255]);
            fillCircle(hiBuf, CANVAS_SIZE, px, py, r, [30, 41, 59, 255]);
        }
    }

    const loBuf = downsample2x(hiBuf, TILE_SIZE);
    return encodePNG(TILE_SIZE, TILE_SIZE, loBuf);
}

// ---------- Main ----------
function main() {
    const fc = JSON.parse(fs.readFileSync(GEOJSON_PATH, "utf8"));
    const bbox = computeBBox(fc.features);

    const layers = {
        polygons: [],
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
            const isUnknown = jenis === "belum_diklasifikasi";
            const fill = isUnknown
                ? [203, 213, 225, 190]
                : parseHexColor(f.properties?.fill || "#c9a24b", 210);
            const stroke = isUnknown ? [148, 163, 184, 240] : [255, 255, 255, 245];
            layers.polygons.push({
                type: gType,
                coords: f.geometry.coordinates,
                fill,
                stroke,
                order: isUnknown ? 0 : 1,
                bbox: getFeatureBBox(f.geometry.coordinates),
            });
        } else if (jenis === "jalan" && gType === "LineString") {
            layers.jalan.push({ coords: f.geometry.coordinates });
        } else if (jenis === "jalur" && (gType === "LineString" || gType === "MultiLineString")) {
            layers.kanopi.push({ type: gType, coords: f.geometry.coordinates });
        } else if (jenis === "belum_diklasifikasi" && gType === "LineString") {
            layers.batas.push({ coords: f.geometry.coordinates });
        } else if (jenis === "pintu" && gType === "Point") {
            layers.pintu.push({ coords: f.geometry.coordinates });
        }
    }
    layers.polygons.sort((a, b) => a.order - b.order);

    fs.rmSync(OUT_DIR, { recursive: true, force: true });
    fs.mkdirSync(OUT_DIR, { recursive: true });

    const summary = [];
    let totalTiles = 0;
    const samples = [];

    for (let z = MIN_ZOOM; z <= MAX_ZOOM; z++) {
        const x0 = Math.floor(lonToTileX(bbox.minLng, z));
        const x1 = Math.floor(lonToTileX(bbox.maxLng, z));
        const y0 = Math.floor(latToTileY(bbox.maxLat, z));
        const y1 = Math.floor(latToTileY(bbox.minLat, z));

        let zoomCount = 0;
        for (let x = x0; x <= x1; x++) {
            const dir = path.join(OUT_DIR, String(z), String(x));
            fs.mkdirSync(dir, { recursive: true });
            for (let y = y0; y <= y1; y++) {
                const png = renderTile(layers, z, x, y);
                fs.writeFileSync(path.join(dir, `${y}.png`), png);
                zoomCount++;
                totalTiles++;
            }
        }
        const midX = Math.floor((x0 + x1) / 2);
        const midY = Math.floor((y0 + y1) / 2);
        samples.push({ z, x: midX, y: midY, path: `tiles/${z}/${midX}/${midY}.png` });
        summary.push({ z, x0, x1, y0, y1, count: zoomCount });
    }

    const tileJson = {
        tilejson: "3.0.0",
        name: "VMT Kampus ULBI",
        description: "Piramida Raster Map Tile (XYZ) dari data GeoJSON Kampus ULBI",
        scheme: "xyz",
        format: "png",
        tileSize: TILE_SIZE,
        minzoom: MIN_ZOOM,
        maxzoom: MAX_ZOOM,
        bounds: [bbox.minLng, bbox.minLat, bbox.maxLng, bbox.maxLat],
        center: [
            (bbox.minLng + bbox.maxLng) / 2,
            (bbox.minLat + bbox.maxLat) / 2,
            18,
        ],
        tiles: ["tiles/{z}/{x}/{y}.png"],
        totalTiles,
        zoomSummary: summary,
        sampleTiles: samples,
    };
    fs.writeFileSync(path.join(OUT_DIR, "tilejson.json"), JSON.stringify(tileJson, null, 2));

    console.log(`Generated ${totalTiles} tiles across z=${MIN_ZOOM}..${MAX_ZOOM}`);
    console.table(summary);
}

main();
