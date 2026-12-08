package za.co.houtenhuiz.windvale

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

    fun build(): Model = Model(
        xs.copyOf(nv), ys.copyOf(nv), zs.copyOf(nv), ps.copyOf(nv),
        tris.copyOf(nt * 3), cols.copyOf(nt), parts.toTypedArray()
    )
}

/**
 * Projects, smooth-shades, depth-sorts and draws models. On Android 10+ each model is
 * drawn into a GPU layer at twice the screen resolution and scaled down, which gives
 * clean anti-aliased edges. One instance is shared by all animals.
 */
class Renderer3D {
    private var cap = 0
    private var tx = FloatArray(0)
    private var ty = FloatArray(0)
    private var tz = FloatArray(0)
    private var lv = FloatArray(0)
    private var depth = FloatArray(0)
    private var order = IntArray(0)
    private var verts = FloatArray(0)
    private var colors = IntArray(0)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val r = FloatArray(9)

    /** Screen pixels per canvas unit, set by the scene. */
    var pixelScale = 1f
    var supersample = true
    private val nodes = ArrayList<Any>()
    private var nodeIndex = 0
    private var nodesFailed = false
    private val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // Light from upper left, slightly in front
    private val lx = -0.42f
    private val ly = 0.78f
    private val lz = 0.47f

    fun beginFrame() {
        nodeIndex = 0
    }

    private fun ensure(m: Model) {
        val n = max(m.vertexCount, m.triCount)
        if (n <= cap) return
        cap = n + 64
        tx = FloatArray(cap); ty = FloatArray(cap); tz = FloatArray(cap); lv = FloatArray(cap)
        depth = FloatArray(cap); order = IntArray(cap)
        verts = FloatArray(cap * 6); colors = IntArray(cap * 3)
    }

    private fun computeParts(m: Model) {
        for ((i, p) in m.parts.withIndex()) {
            val out = p.m
            val c = cos(p.angle); val s = sin(p.angle)
            when (p.axis) {
                Model.AXIS_Z -> { r[0] = c; r[1] = -s; r[2] = 0f; r[3] = s; r[4] = c; r[5] = 0f; r[6] = 0f; r[7] = 0f; r[8] = 1f }
                Model.AXIS_X -> { r[0] = 1f; r[1] = 0f; r[2] = 0f; r[3] = 0f; r[4] = c; r[5] = -s; r[6] = 0f; r[7] = s; r[8] = c }
                else -> { r[0] = c; r[1] = 0f; r[2] = s; r[3] = 0f; r[4] = 1f; r[5] = 0f; r[6] = -s; r[7] = 0f; r[8] = c }
            }
            val ltx = p.px - (r[0] * p.px + r[1] * p.py + r[2] * p.pz)
            val lty = p.py - (r[3] * p.px + r[4] * p.py + r[5] * p.pz)
            val ltz = p.pz - (r[6] * p.px + r[7] * p.py + r[8] * p.pz)
            if (i == 0 || p.parent < 0) {
                out[0] = r[0]; out[1] = r[1]; out[2] = r[2]; out[3] = ltx
                out[4] = r[3]; out[5] = r[4]; out[6] = r[5]; out[7] = lty
                out[8] = r[6]; out[9] = r[7]; out[10] = r[8]; out[11] = ltz
            } else {
                val pm = m.parts[p.parent].m
                for (row in 0 until 3) {
                    val a0 = pm[row * 4]; val a1 = pm[row * 4 + 1]; val a2 = pm[row * 4 + 2]; val a3 = pm[row * 4 + 3]
                    out[row * 4] = a0 * r[0] + a1 * r[3] + a2 * r[6]
                    out[row * 4 + 1] = a0 * r[1] + a1 * r[4] + a2 * r[7]
                    out[row * 4 + 2] = a0 * r[2] + a1 * r[5] + a2 * r[8]
                    out[row * 4 + 3] = a0 * ltx + a1 * lty + a2 * ltz + a3
                }
            }
        }
    }

    /**
     * Draws [m] with its origin (feet) at (ox, oy) in canvas units.
     * yaw: 0 faces right, PI faces left, PI/2 faces the viewer.
     */
    fun render(
        c: Canvas, m: Model, yaw: Float, tilt: Float, scale: Float, ox: Float, oy: Float,
        alpha: Float, mirror: Boolean, bounds: RectF?, tint: Int = 0, tintAmount: Float = 0f
    ) {
        ensure(m)
        computeParts(m)
        val cy = cos(yaw); val sy = sin(yaw)
        val ct = cos(tilt); val st = sin(tilt)
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        val ySign = if (mirror) 1f else -1f
        val ys = if (mirror) 0.82f else 1f
        for (i in 0 until m.vertexCount) {
            val pm = m.parts[m.vPart[i]].m
            val x0 = m.vx[i]; val y0 = m.vy[i]; val z0 = m.vz[i]
            val x1 = pm[0] * x0 + pm[1] * y0 + pm[2] * z0 + pm[3]
            val y1 = pm[4] * x0 + pm[5] * y0 + pm[6] * z0 + pm[7]
            val z1 = pm[8] * x0 + pm[9] * y0 + pm[10] * z0 + pm[11]
            val x2 = x1 * cy - z1 * sy
            val z2 = x1 * sy + z1 * cy
            val y3 = y1 * ct - z2 * st
            val z3 = z2 * ct + y1 * st
            tx[i] = x2 * scale
            ty[i] = ySign * y3 * scale * ys
            tz[i] = z3
            // Smooth lighting from the rotated vertex normal
            val n0 = m.nx[i]; val n1 = m.ny[i]; val n2 = m.nz[i]
            val a1 = pm[0] * n0 + pm[1] * n1 + pm[2] * n2
            val b1 = pm[4] * n0 + pm[5] * n1 + pm[6] * n2
            val c1 = pm[8] * n0 + pm[9] * n1 + pm[10] * n2
            val a2 = a1 * cy - c1 * sy
            val c2 = a1 * sy + c1 * cy
            val b3 = b1 * ct - c2 * st
            val c3 = c2 * ct + b1 * st
            val d = a2 * lx + b3 * ly + c3 * lz
            lv[i] = 0.56f + 0.5f * max(0f, d) + 0.08f * max(0f, c3)
            val sx = ox + tx[i]
            val syy = oy + ty[i]
            if (sx < minX) minX = sx
            if (sx > maxX) maxX = sx
            if (syy < minY) minY = syy
            if (syy > maxY) maxY = syy
        }
        bounds?.set(minX, minY, maxX, maxY)

        var visible = 0
        val tri = m.tri
        val flip = if (mirror) -1f else 1f
        for (t in 0 until m.triCount) {
            val a = tri[t * 3]; val b = tri[t * 3 + 1]; val d = tri[t * 3 + 2]
            // Facing test in screen space (y down), flipped for reflections
            val cross = (tx[b] - tx[a]) * (ty[d] - ty[a]) - (ty[b] - ty[a]) * (tx[d] - tx[a])
            if (cross * flip >= 0f) continue
            depth[visible] = tz[a] + tz[b] + tz[d]
            order[visible] = t
            visible++
        }
        if (visible == 0) return
        sort(0, visible - 1)

        var vi = 0
        var ci = 0
        for (k in 0 until visible) {
            val t = order[k]
            val base = m.triColor[t]
            for (j in 0 until 3) {
                val v = tri[t * 3 + j]
                verts[vi++] = tx[v]
                verts[vi++] = ty[v]
                colors[ci++] = shadeColor(base, lv[v], alpha, tint, tintAmount)
            }
        }

        val hw = c.isHardwareAccelerated
        if (hw && Build.VERSION.SDK_INT >= 29 && supersample && !nodesFailed) {
            try {
                drawSupersampled(c, vi, ox, oy, minX - ox, minY - oy, maxX - ox, maxY - oy)
                return
            } catch (_: Throwable) {
                nodesFailed = true
            }
        }
        if (Build.VERSION.SDK_INT >= 29 || !hw) {
            c.save()
            c.translate(ox, oy)
            paint.color = -1
            c.drawVertices(Canvas.VertexMode.TRIANGLES, vi, verts, 0, null, 0, colors, 0, null, 0, 0, paint)
            c.restore()
        } else {
            for (k in 0 until visible) {
                path.reset()
                for (j in 0 until 3) {
                    val px = ox + verts[(k * 3 + j) * 2]
                    val py = oy + verts[(k * 3 + j) * 2 + 1]
                    if (j == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                paint.color = colors[k * 3]
                c.drawPath(path, paint)
            }
        }
    }

    @android.annotation.TargetApi(29)
    private fun drawSupersampled(c: Canvas, count: Int, ox: Float, oy: Float, l: Float, t: Float, rr: Float, b: Float) {
        val k = pixelScale * 2f
        val pad = 3f
        val w = ((rr - l + pad * 2f) * k).toInt().coerceIn(1, 4096)
        val h = ((b - t + pad * 2f) * k).toInt().coerceIn(1, 4096)
        if (nodeIndex >= nodes.size) nodes += android.graphics.RenderNode("windvale-3d-${nodes.size}")
        val node = nodes[nodeIndex++] as android.graphics.RenderNode
        node.setPosition(0, 0, w, h)
        node.setUseCompositingLayer(true, layerPaint)
        val rc = node.beginRecording(w, h)
        try {
            rc.scale(k, k)
            rc.translate(-l + pad, -t + pad)
            paint.color = -1
            rc.drawVertices(Canvas.VertexMode.TRIANGLES, count, verts, 0, null, 0, colors, 0, null, 0, 0, paint)
        } finally {
            node.endRecording()
        }
        c.save()
        c.translate(ox + l - pad, oy + t - pad)
        c.scale(1f / k, 1f / k)
        c.drawRenderNode(node)
        c.restore()
    }

    private fun shadeColor(base: Int, light: Float, alpha: Float, tint: Int, tintAmount: Float): Int {
        var rr = ((base shr 16) and 0xFF) * light
        var g = ((base shr 8) and 0xFF) * light
        var b = (base and 0xFF) * light
        if (tintAmount > 0f) {
            rr = lerp(rr, ((tint shr 16) and 0xFF).toFloat(), tintAmount)
            g = lerp(g, ((tint shr 8) and 0xFF).toFloat(), tintAmount)
            b = lerp(b, (tint and 0xFF).toFloat(), tintAmount)
        }
        val a = (((base ushr 24) and 0xFF) * alpha).toInt().coerceIn(0, 255)
        return (a shl 24) or (min(255f, rr).toInt() shl 16) or (min(255f, g).toInt() shl 8) or min(255f, b).toInt()
    }

    /** Sorts visible triangles far to near (ascending depth). */
    private fun sort(lo0: Int, hi0: Int) {
        var lo = lo0
        var hi = hi0
        while (lo < hi) {
            val pivot = depth[(lo + hi) ushr 1]
            var i = lo
            var j = hi
            while (i <= j) {
                while (depth[i] < pivot) i++
                while (depth[j] > pivot) j--
                if (i <= j) {
                    val d = depth[i]; depth[i] = depth[j]; depth[j] = d
                    val o = order[i]; order[i] = order[j]; order[j] = o
                    i++; j--
                }
            }
            if (j - lo < hi - i) {
                if (lo < j) sort(lo, j)
                lo = i
            } else {
                if (i < hi) sort(i, hi)
                hi = j
            }
        }
    }
}
