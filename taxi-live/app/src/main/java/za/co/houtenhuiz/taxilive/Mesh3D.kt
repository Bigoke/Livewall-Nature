package za.co.houtenhuiz.taxilive

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A tiny flat-shaded 3D engine for the animals. Models are built from ellipsoids and
 * tapered tubes, posed with hinged parts, rotated in 3D and drawn on a 2D Canvas.
 * Coordinates: x forward, y up, z toward the viewer.
 */
class Model(
    val vx: FloatArray, val vy: FloatArray, val vz: FloatArray,
    val vPart: IntArray,
    val tri: IntArray,
    val triColor: IntArray,
    val parts: Array<Part>
) {
    class Part(val parent: Int, val px: Float, val py: Float, val pz: Float, val axis: Int) {
        var angle = 0f
        val m = FloatArray(12)
    }

    val vertexCount get() = vx.size
    val triCount get() = tri.size / 3

    // Smooth vertex normals (averaged over each primitive's faces)
    val nx = FloatArray(vx.size)
    val ny = FloatArray(vx.size)
    val nz = FloatArray(vx.size)

    init {
        for (t in 0 until tri.size / 3) {
            val a = tri[t * 3]; val b = tri[t * 3 + 1]; val c = tri[t * 3 + 2]
            val ux = vx[b] - vx[a]; val uy = vy[b] - vy[a]; val uz = vz[b] - vz[a]
            val wx = vx[c] - vx[a]; val wy = vy[c] - vy[a]; val wz = vz[c] - vz[a]
            val fx = uy * wz - uz * wy
            val fy = uz * wx - ux * wz
            val fz = ux * wy - uy * wx
            for (v in intArrayOf(a, b, c)) {
                nx[v] += fx; ny[v] += fy; nz[v] += fz
            }
        }
        for (i in vx.indices) {
            val l = sqrt(nx[i] * nx[i] + ny[i] * ny[i] + nz[i] * nz[i])
            if (l > 1e-6f) {
                nx[i] /= l; ny[i] /= l; nz[i] /= l
            }
        }
    }

    fun reset() {
        for (p in parts) p.angle = 0f
    }

    companion object {
        const val AXIS_Z = 0 // swing forward/back (legs, neck)
        const val AXIS_X = 1 // flap sideways (wings)
        const val AXIS_Y = 2 // turn left/right (tails, heads)
    }
}

class ModelBuilder {
    private var xs = FloatArray(1024)
    private var ys = FloatArray(1024)
    private var zs = FloatArray(1024)
    private var ps = IntArray(1024)
    private var nv = 0
    private var tris = IntArray(3072)
    private var cols = IntArray(1024)
    private var nt = 0
    private val parts = ArrayList<Model.Part>()
    var current = 0

    init {
        parts += Model.Part(-1, 0f, 0f, 0f, Model.AXIS_Z)
    }

    /** Adds a hinged part and makes it current. */
    fun part(parent: Int, px: Float, py: Float, pz: Float, axis: Int = Model.AXIS_Z): Int {
        parts += Model.Part(parent, px, py, pz, axis)
        current = parts.size - 1
        return current
    }

    fun use(part: Int): ModelBuilder {
        current = part
        return this
    }

    private fun vert(x: Float, y: Float, z: Float): Int {
        if (nv == xs.size) {
            xs = xs.copyOf(nv * 2); ys = ys.copyOf(nv * 2); zs = zs.copyOf(nv * 2); ps = ps.copyOf(nv * 2)
        }
        xs[nv] = x; ys[nv] = y; zs[nv] = z; ps[nv] = current
        return nv++
    }

    private fun addTri(a: Int, b: Int, c: Int, color: Int, cx: Float, cy: Float, cz: Float) {
        if (nt * 3 + 3 > tris.size) tris = tris.copyOf(tris.size * 2)
        if (nt == cols.size) cols = cols.copyOf(nt * 2)
        // Orient the face outward from the primitive's centre.
        val ux = xs[b] - xs[a]; val uy = ys[b] - ys[a]; val uz = zs[b] - zs[a]
        val wx = xs[c] - xs[a]; val wy = ys[c] - ys[a]; val wz = zs[c] - zs[a]
        val nx = uy * wz - uz * wy
        val ny = uz * wx - ux * wz
        val nz = ux * wy - uy * wx
        val mx = (xs[a] + xs[b] + xs[c]) / 3f - cx
        val my = (ys[a] + ys[b] + ys[c]) / 3f - cy
        val mz = (zs[a] + zs[b] + zs[c]) / 3f - cz
        val i = nt * 3
        if (nx * mx + ny * my + nz * mz >= 0f) {
            tris[i] = a; tris[i + 1] = b; tris[i + 2] = c
        } else {
            tris[i] = a; tris[i + 1] = c; tris[i + 2] = b
        }
        cols[nt] = color
        nt++
    }

    fun ellipsoid(cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float, color: Int, segU: Int = 14, segV: Int = 9): ModelBuilder {
        val top = vert(cx, cy + ry, cz)
        val rings = ArrayList<IntArray>()
        for (v in 1 until segV) {
            val phi = PI_F * v / segV
            val ring = IntArray(segU)
            for (u in 0 until segU) {
                val th = 2f * PI_F * u / segU
                ring[u] = vert(cx + rx * sin(phi) * cos(th), cy + ry * cos(phi), cz + rz * sin(phi) * sin(th))
            }
            rings += ring
        }
        val bottom = vert(cx, cy - ry, cz)
        val first = rings.first()
        for (u in 0 until segU) addTri(top, first[u], first[(u + 1) % segU], color, cx, cy, cz)
        for (r in 0 until rings.size - 1) {
            val a = rings[r]; val b = rings[r + 1]
            for (u in 0 until segU) {
                val u2 = (u + 1) % segU
                addTri(a[u], b[u], b[u2], color, cx, cy, cz)
                addTri(a[u], b[u2], a[u2], color, cx, cy, cz)
            }
        }
        val last = rings.last()
        for (u in 0 until segU) addTri(bottom, last[u], last[(u + 1) % segU], color, cx, cy, cz)
        return this
    }

    /** Tapered tube from A to B with closed ends. */
    fun tube(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, ra: Float, rb: Float, color: Int, sides0: Int = 8): ModelBuilder {
        val sides = max(sides0, 7)
        var dx = bx - ax; var dy = by - ay; var dz = bz - az
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.0001f)
        dx /= len; dy /= len; dz /= len
        // A vector not parallel to d
        var hx = 0f; var hy = 0f; var hz = 1f
        if (kotlin.math.abs(dz) > 0.9f) { hx = 1f; hz = 0f }
        // u = normalize(h x d), w = d x u
        var ux = hy * dz - hz * dy; var uy = hz * dx - hx * dz; var uz = hx * dy - hy * dx
        val ul = sqrt(ux * ux + uy * uy + uz * uz)
        ux /= ul; uy /= ul; uz /= ul
        val wx = dy * uz - dz * uy; val wy = dz * ux - dx * uz; val wz = dx * uy - dy * ux
        val ringA = IntArray(sides); val ringB = IntArray(sides)
        for (i in 0 until sides) {
            val th = 2f * PI_F * i / sides
            val cs = cos(th); val sn = sin(th)
            ringA[i] = vert(ax + (ux * cs + wx * sn) * ra, ay + (uy * cs + wy * sn) * ra, az + (uz * cs + wz * sn) * ra)
            ringB[i] = vert(bx + (ux * cs + wx * sn) * rb, by + (uy * cs + wy * sn) * rb, bz + (uz * cs + wz * sn) * rb)
        }
        val mx = (ax + bx) / 2f; val my = (ay + by) / 2f; val mz = (az + bz) / 2f
        for (i in 0 until sides) {
            val j = (i + 1) % sides
            addTri(ringA[i], ringB[i], ringB[j], color, mx, my, mz)
            addTri(ringA[i], ringB[j], ringA[j], color, mx, my, mz)
        }
        val ca = vert(ax, ay, az); val cb = vert(bx, by, bz)
        for (i in 0 until sides) {
            val j = (i + 1) % sides
            if (ra > 0.01f) addTri(ca, ringA[i], ringA[j], color, mx, my, mz)
            if (rb > 0.01f) addTri(cb, ringB[i], ringB[j], color, mx, my, mz)
        }
        return this
    }

    /** One cross-section of a lofted body: at [z], spanning y0..y1, half-width wBot at the bottom and wTop at the top. */
    class Station(val z: Float, val y0: Float, val y1: Float, val wBot: Float, val wTop: Float)

    /**
     * Smooth body swept through [st] (ordered by z). Each cross-section is a rounded rectangle
     * (superellipse with exponent [exp]); the ends are capped. [color] picks a colour from a face's centre.
     */
    fun loft(st: List<Station>, exp: Float, ring: Int, cx: Float = 0f, color: (Float, Float, Float) -> Int): ModelBuilder {
        val e = 2f / exp
        val ux = FloatArray(ring)
        val uy = FloatArray(ring)
        for (i in 0 until ring) {
            val a = i / ring.toFloat() * 6.2832f
            val c = cos(a); val s = sin(a)
            ux[i] = Math.copySign(Math.pow(kotlin.math.abs(c).toDouble(), e.toDouble()).toFloat(), c)
            uy[i] = Math.copySign(Math.pow(kotlin.math.abs(s).toDouble(), e.toDouble()).toFloat(), s)
        }
        val rings = Array(st.size) { IntArray(ring) }
        for ((k, s0) in st.withIndex()) for (i in 0 until ring) {
            val f = (uy[i] + 1f) / 2f
            val w = s0.wBot + (s0.wTop - s0.wBot) * f
            rings[k][i] = vert(cx + ux[i] * w, s0.y0 + (s0.y1 - s0.y0) * f, s0.z)
        }
        for (k in 0 until st.size - 1) {
            val a0 = st[k]; val a1 = st[k + 1]
            val mz = (a0.z + a1.z) / 2f
            val my = (a0.y0 + a0.y1 + a1.y0 + a1.y1) / 4f
            for (i in 0 until ring) {
                val j = (i + 1) % ring
                val p0 = rings[k][i]; val p1 = rings[k][j]; val p2 = rings[k + 1][j]; val p3 = rings[k + 1][i]
                val col = color((xs[p0] + xs[p2]) / 2f, (ys[p0] + ys[p1] + ys[p2] + ys[p3]) / 4f, mz)
                addTri(p0, p1, p2, col, cx, my, mz)
                addTri(p0, p2, p3, col, cx, my, mz)
            }
        }
        // End caps, fanned from the middle of the first and last sections
        for ((k, dir) in listOf(0 to -1f, st.size - 1 to 1f)) {
            val s0 = st[k]
            val my = (s0.y0 + s0.y1) / 2f
            val centre = vert(cx, my, s0.z + dir * 0.5f)
            val col = color(cx, my, s0.z)
            for (i in 0 until ring) addTri(rings[k][i], rings[k][(i + 1) % ring], centre, col, cx, my, s0.z - dir * 5f)
        }
        return this
    }

    /** Axis-aligned box with flat faces. */
    fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, color: Int, topColor: Int = color): ModelBuilder =
        frustum(cx, cy - sy / 2f, cz, sx, sz, cy + sy / 2f, sx, sz, 0f, color, topColor)

    /**
     * A box that can taper towards the top: bottom (bw x bl) at y0, top (tw x tl) at y1,
     * top shifted by dz. Every face has its own vertices so shading stays flat.
     */
    fun frustum(cx: Float, y0: Float, cz: Float, bw: Float, bl: Float, y1: Float, tw: Float, tl: Float, dz: Float,
                sideColor: Int, topColor: Int): ModelBuilder {
        val b = arrayOf(
            floatArrayOf(cx - bw / 2f, y0, cz - bl / 2f), floatArrayOf(cx + bw / 2f, y0, cz - bl / 2f),
            floatArrayOf(cx + bw / 2f, y0, cz + bl / 2f), floatArrayOf(cx - bw / 2f, y0, cz + bl / 2f)
        )
        val t = arrayOf(
            floatArrayOf(cx - tw / 2f, y1, cz + dz - tl / 2f), floatArrayOf(cx + tw / 2f, y1, cz + dz - tl / 2f),
            floatArrayOf(cx + tw / 2f, y1, cz + dz + tl / 2f), floatArrayOf(cx - tw / 2f, y1, cz + dz + tl / 2f)
        )
        val mx = cx; val my = (y0 + y1) / 2f; val mz = cz + dz / 2f
        fun quad(p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray, col: Int) {
            val a = vert(p0[0], p0[1], p0[2]); val bb = vert(p1[0], p1[1], p1[2])
            val c = vert(p2[0], p2[1], p2[2]); val d = vert(p3[0], p3[1], p3[2])
            addTri(a, bb, c, col, mx, my, mz)
            addTri(a, c, d, col, mx, my, mz)
        }
        quad(t[0], t[1], t[2], t[3], topColor)
        quad(b[0], b[1], b[2], b[3], sideColor)
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            quad(b[i], b[j], t[j], t[i], sideColor)
        }
        return this
    }

    fun build(): Model = Model(
        xs.copyOf(nv), ys.copyOf(nv), zs.copyOf(nv), ps.copyOf(nv),
        tris.copyOf(nt * 3), cols.copyOf(nt), parts.toTypedArray()
    )
}

