package za.co.houtenhuiz.taxilive

import android.graphics.Canvas
import android.graphics.Matrix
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
 * Perspective camera looking down at the street. World: x across the road, y up,
 * z along the road (the taxi drives towards negative z). Tilt 90 = straight down.
 */
class Projector {
    var cx = 500f
    var cy = 1000f
    var f = 2400.0
    var camX = 0.0
    var camY = 0.0
    var camZ = 0.0
    private var s = 1.0
    private var co = 0.0

    fun set(targetX: Double, targetZ: Double, tiltDeg: Float, dist: Double, screenCx: Float, screenCy: Float) {
        val th = Math.toRadians(tiltDeg.toDouble())
        s = sin(th)
        co = cos(th)
        f = dist
        cx = screenCx
        cy = screenCy
        camX = targetX
        camY = dist * s
        camZ = targetZ + dist * co
    }

    /** Writes screen x, y and depth into out; false when the point is behind the camera. */
    fun project(x: Double, y: Double, z: Double, out: FloatArray, o: Int = 0): Boolean {
        val dx = x - camX
        val dy = y - camY
        val dz = z - camZ
        val yc = dy * co - dz * s
        val zc = -dy * s - dz * co
        if (zc < 30.0) return false
        out[o] = (cx + f * dx / zc).toFloat()
        out[o + 1] = (cy - f * yc / zc).toFloat()
        out[o + 2] = zc.toFloat()
        return true
    }

    fun depth(x: Double, y: Double, z: Double): Double = -(y - camY) * s - (z - camZ) * co

    /** World z where the ray through screen row [sy] meets the ground, or null above the horizon. */
    fun groundZ(sy: Float): Double? {
        val a = (cy - sy) / f
        val dirY = -s + co * a
        if (dirY > -1e-4) return null
        val t = -camY / dirY
        return camZ + t * (-co - s * a)
    }

    /** Screen row of the horizon (may be off screen). */
    fun horizon(): Float = (cy - f * (s / max(co, 1e-4))).coerceAtLeast(-1e6).toFloat()

    /** Matrix that maps ground-space (x, z - zRef) to the screen. */
    fun groundMatrix(zRef: Double, zNear: Double, zFar: Double, out: Matrix): Boolean {
        val p = FloatArray(12)
        if (!project(0.0, 0.0, zFar, p, 0)) return false
        if (!project(1000.0, 0.0, zFar, p, 3)) return false
        if (!project(1000.0, 0.0, zNear, p, 6)) return false
        if (!project(0.0, 0.0, zNear, p, 9)) return false
        val src = floatArrayOf(0f, (zFar - zRef).toFloat(), 1000f, (zFar - zRef).toFloat(), 1000f, (zNear - zRef).toFloat(), 0f, (zNear - zRef).toFloat())
        val dst = floatArrayOf(p[0], p[1], p[3], p[4], p[6], p[7], p[9], p[10])
        return out.setPolyToPoly(src, 0, dst, 0, 4)
    }
}

/** Smooth/flat shaded, depth-sorted drawing of models placed in the world. */
class WorldRenderer {
    private var cap = 0
    private var px = FloatArray(0)
    private var py = FloatArray(0)
    private var pz = FloatArray(0)
    private var sx = FloatArray(0)
    private var sy = FloatArray(0)
    private var sd = FloatArray(0)
    private var lv = FloatArray(0)
    private var ok = BooleanArray(0)
    private var depth = FloatArray(0)
    private var order = IntArray(0)
    private var verts = FloatArray(0)
    private var colors = IntArray(0)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val out = FloatArray(3)
    var pixelScale = 1f
    var supersample = true
    private val nodes = ArrayList<Any>()
    private var nodeIndex = 0
    private var nodesFailed = false
    private val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // Sun from the upper left, a little behind the camera
    private val lx = -0.45f
    private val ly = 0.80f
    private val lz = 0.40f

    fun beginFrame() {
        nodeIndex = 0
    }

    private fun ensure(m: Model) {
        val n = max(m.vertexCount, m.triCount)
        if (n <= cap) return
        cap = n + 64
        px = FloatArray(cap); py = FloatArray(cap); pz = FloatArray(cap)
        sx = FloatArray(cap); sy = FloatArray(cap); sd = FloatArray(cap); lv = FloatArray(cap); ok = BooleanArray(cap)
        depth = FloatArray(cap); order = IntArray(cap)
        verts = FloatArray(cap * 6); colors = IntArray(cap * 3)
    }

    /**
     * Draws [m] standing at world (x, y, z), turned by [heading] (0 = facing up the road),
     * rolled by [roll] around its own length. Returns false when nothing was visible.
     */
    fun render(
        c: Canvas, proj: Projector, m: Model, x: Double, y: Double, z: Double,
        heading: Float, roll: Float, scale: Float, shade: Float, bounds: RectF? = null
    ): Boolean {
        ensure(m)
        val ch = cos(heading); val shh = sin(heading)
        val cr = cos(roll); val sr = sin(roll)
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var any = false
        for (i in 0 until m.vertexCount) {
            val mx = m.vx[i] * scale; val my = m.vy[i] * scale; val mz = m.vz[i] * scale
            val x1 = mx * cr - my * sr
            val y1 = mx * sr + my * cr
            val wx = x1 * ch - mz * shh
            val wz = x1 * shh + mz * ch
            px[i] = (x + wx - proj.camX).toFloat()
            py[i] = (y + y1 - proj.camY).toFloat()
            pz[i] = (z + wz - proj.camZ).toFloat()
            ok[i] = proj.project(x + wx, y + y1, z + wz, out)
            if (ok[i]) {
                any = true
                sx[i] = out[0]; sy[i] = out[1]; sd[i] = out[2]
                if (out[0] < minX) minX = out[0]
                if (out[0] > maxX) maxX = out[0]
                if (out[1] < minY) minY = out[1]
                if (out[1] > maxY) maxY = out[1]
            }
            val n0 = m.nx[i]; val n1 = m.ny[i]; val n2 = m.nz[i]
            val a1 = n0 * cr - n1 * sr
            val b1 = n0 * sr + n1 * cr
            val na = a1 * ch - n2 * shh
            val nc = a1 * shh + n2 * ch
            val d = na * lx + b1 * ly + nc * lz
            lv[i] = (0.5f + 0.55f * max(0f, d)) * shade
        }
        bounds?.set(minX, minY, maxX, maxY)
        if (!any) return false

        var visible = 0
        val tri = m.tri
        for (t in 0 until m.triCount) {
            val a = tri[t * 3]; val b = tri[t * 3 + 1]; val d = tri[t * 3 + 2]
            if (!ok[a] || !ok[b] || !ok[d]) continue
            val ux = px[b] - px[a]; val uy = py[b] - py[a]; val uz = pz[b] - pz[a]
            val wx = px[d] - px[a]; val wy = py[d] - py[a]; val wz = pz[d] - pz[a]
            val nx = uy * wz - uz * wy
            val ny = uz * wx - ux * wz
            val nz = ux * wy - uy * wx
            // Camera sits at the origin of p-space: keep faces that look towards it
            val cxv = -(px[a] + px[b] + px[d])
            val cyv = -(py[a] + py[b] + py[d])
            val czv = -(pz[a] + pz[b] + pz[d])
            if (nx * cxv + ny * cyv + nz * czv <= 0f) continue
            depth[visible] = -(sd[a] + sd[b] + sd[d])
            order[visible] = t
            visible++
        }
        if (visible == 0) return false
        sort(0, visible - 1)
        var vi = 0
        var ci = 0
        for (k in 0 until visible) {
            val t = order[k]
            val base = m.triColor[t]
            for (j in 0 until 3) {
                val v = tri[t * 3 + j]
                verts[vi++] = sx[v]
                verts[vi++] = sy[v]
                colors[ci++] = shadeColor(base, lv[v])
            }
        }
        val hw = c.isHardwareAccelerated
        if (hw && Build.VERSION.SDK_INT >= 29 && supersample && !nodesFailed && (maxX - minX) < 1400f && (maxY - minY) < 1400f) {
            try {
                drawSupersampled(c, vi, minX, minY, maxX, maxY)
                return true
            } catch (_: Throwable) {
                nodesFailed = true
            }
        }
        if (Build.VERSION.SDK_INT >= 29 || !hw) {
            paint.color = -1
            c.drawVertices(Canvas.VertexMode.TRIANGLES, vi, verts, 0, null, 0, colors, 0, null, 0, 0, paint)
        } else {
            for (k in 0 until visible) {
                path.reset()
                for (j in 0 until 3) {
                    val vx = verts[(k * 3 + j) * 2]
                    val vy = verts[(k * 3 + j) * 2 + 1]
                    if (j == 0) path.moveTo(vx, vy) else path.lineTo(vx, vy)
                }
                path.close()
                paint.color = colors[k * 3]
                c.drawPath(path, paint)
            }
        }
        return true
    }

    @android.annotation.TargetApi(29)
    private fun drawSupersampled(c: Canvas, count: Int, l: Float, t: Float, r: Float, b: Float) {
        val k = pixelScale * 2f
        val pad = 3f
        val w = ((r - l + pad * 2f) * k).toInt().coerceIn(1, 4096)
        val h = ((b - t + pad * 2f) * k).toInt().coerceIn(1, 4096)
        if (nodeIndex >= nodes.size) nodes += android.graphics.RenderNode("taxi-3d-${nodes.size}")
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
        c.translate(l - pad, t - pad)
        c.scale(1f / k, 1f / k)
        c.drawRenderNode(node)
        c.restore()
    }

    private fun shadeColor(base: Int, light: Float): Int {
        val r = min(255f, ((base shr 16) and 0xFF) * light).toInt()
        val g = min(255f, ((base shr 8) and 0xFF) * light).toInt()
        val b = min(255f, (base and 0xFF) * light).toInt()
        return (base and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
    }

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

/** Low-poly vehicle and street furniture models. Forward is -z, up is +y, feet at y = 0. */
object Models3D {
    private val cache = HashMap<String, Model>()
    private val glass = hex(0xFF2B3640)
    private val tyre = hex(0xFF161616)

    fun vehicle(type: VType, color: Int, helmet: Int = 0, shirt: Int = 0): Model =
        cache.getOrPut("${type.name}-$color-$helmet-$shirt") {
            when (type) {
                VType.TAXI -> taxi()
                VType.CAR -> car(color)
                VType.MINIBUS -> minibus(color)
                VType.TRUCK -> truck(color)
                VType.MOTORBIKE -> bike(color, true, helmet, shirt)
                VType.BICYCLE -> bike(color, false, helmet, shirt)
            }
        }

    val tree: Model by lazy {
        val b = ModelBuilder()
        b.tube(0f, 0f, 0f, 0f, 80f, 0f, 9f, 6f, hex(0xFF5A4030), 7)
            .ellipsoid(0f, 128f, 0f, 62f, 50f, 62f, hex(0xFF2E5A2E), 10, 6)
            .ellipsoid(-16f, 150f, -12f, 36f, 30f, 36f, hex(0xFF3E7438), 8, 5)
        b.build()
    }

    fun lamp(dir: Float): Model = cache.getOrPut("lamp$dir") {
        val b = ModelBuilder()
        b.tube(0f, 0f, 0f, 0f, 230f, 0f, 5f, 4f, hex(0xFF3A3D42), 7)
            .tube(0f, 228f, 0f, dir * 56f, 236f, 0f, 3f, 3f, hex(0xFF3A3D42), 7)
            .box(dir * 54f, 230f, 0f, 26f, 8f, 14f, hex(0xFF2A2C30), hex(0xFFE9E4CF))
        b.build()
    }

    private fun wheels(b: ModelBuilder, w: Float, zs: FloatArray, r: Float = 17f) {
        for (z in zs) for (side in floatArrayOf(-1f, 1f)) {
            val x0 = side * (w / 2f - 6f)
            b.tube(x0, r, z, x0 + side * 12f, r, z, r, r, tyre, 8)
        }
    }

    private fun lights(b: ModelBuilder, w: Float, l: Float, y: Float) {
        for (side in floatArrayOf(-1f, 1f)) {
            b.box(side * w * 0.32f, y, -l / 2f - 1f, 22f, 9f, 4f, hex(0xFFFFF4C2))
            b.box(side * w * 0.32f, y + 2f, l / 2f + 1f, 22f, 9f, 4f, hex(0xFFB3141B))
        }
    }

    private fun car(color: Int): Model {
        val w = VType.CAR.w; val l = VType.CAR.l
        val b = ModelBuilder()
        wheels(b, w, floatArrayOf(-l * 0.3f, l * 0.3f))
        b.box(0f, 27f, 0f, w, 30f, l, lerpColor(color, hex(0xFF000000), 0.15f), color)
        b.box(0f, 45f, -l * 0.3f, w - 6f, 8f, l * 0.36f, color)
        b.box(0f, 45f, l * 0.36f, w - 6f, 8f, l * 0.24f, color)
        b.frustum(0f, 41f, l * 0.04f, w - 8f, l * 0.46f, 76f, w - 26f, l * 0.28f, l * 0.03f, glass, color)
        for (side in floatArrayOf(-1f, 1f)) b.box(side * (w / 2f + 5f), 50f, -l * 0.1f, 10f, 6f, 9f, lerpColor(color, hex(0xFF000000), 0.3f))
        lights(b, w, l, 30f)
        return b.build()
    }

    private fun taxi(): Model {
        val yellow = hex(0xFFFFC21A)
        val w = VType.TAXI.w; val l = VType.TAXI.l
        val b = ModelBuilder()
        wheels(b, w, floatArrayOf(-l * 0.3f, l * 0.3f))
        b.box(0f, 27f, 0f, w, 30f, l, hex(0xFFE0A800), yellow)
        b.box(0f, 45f, -l * 0.3f, w - 6f, 8f, l * 0.36f, yellow)
        b.box(0f, 45f, l * 0.36f, w - 6f, 8f, l * 0.24f, yellow)
        b.frustum(0f, 41f, l * 0.04f, w - 8f, l * 0.46f, 76f, w - 26f, l * 0.28f, l * 0.03f, glass, yellow)
        // Checker band on the doors
        for (side in floatArrayOf(-1f, 1f)) {
            var z = -l * 0.16f
            var k = 0
            while (z < l * 0.24f) {
                b.box(side * (w / 2f + 0.8f), 32f, z + 5f, 2f, 9f, 10f, if (k % 2 == 0) hex(0xFF111111) else hex(0xFFF8F8F2))
                b.box(side * (w / 2f + 0.8f), 23f, z + 5f, 2f, 9f, 10f, if (k % 2 == 0) hex(0xFFF8F8F2) else hex(0xFF111111))
                z += 10f
                k++
            }
            b.box(side * (w / 2f + 5f), 50f, -l * 0.1f, 10f, 6f, 9f, hex(0xFFB88A00))
        }
        // Roof sign
        b.frustum(0f, 76f, l * 0.07f, 50f, 24f, 92f, 44f, 20f, 0f, hex(0xFF1A1A1A), hex(0xFFFFE066))
        lights(b, w, l, 30f)
        return b.build()
    }

    private fun minibus(stripe: Int): Model {
        val w = VType.MINIBUS.w; val l = VType.MINIBUS.l
        val white = hex(0xFFF2F2EE)
        val b = ModelBuilder()
        wheels(b, w, floatArrayOf(-l * 0.32f, l * 0.32f), 18f)
        b.box(0f, 62f, 0f, w, 96f, l, hex(0xFFD8D8D2), white)
        b.box(0f, 80f, l * 0.05f, w + 2f, 26f, l * 0.72f, glass)
        b.box(0f, 78f, -l / 2f - 1f, w - 16f, 30f, 3f, glass)
        b.box(0f, 34f, l * 0.05f, w + 2f, 8f, l * 0.8f, stripe)
        // Roof rack with luggage
        b.box(0f, 112f, l * 0.05f, w * 0.75f, 3f, l * 0.6f, hex(0xFF8A8A8A))
        b.box(-w * 0.12f, 122f, -l * 0.04f, w * 0.34f, 18f, l * 0.16f, stripe)
        b.box(w * 0.15f, 120f, l * 0.18f, w * 0.3f, 14f, l * 0.14f, hex(0xFF5D4037))
        lights(b, w, l, 30f)
        return b.build()
    }

    private fun truck(color: Int): Model {
        val w = VType.TRUCK.w; val l = VType.TRUCK.l
        val b = ModelBuilder()
        wheels(b, w, floatArrayOf(-l * 0.38f, l * 0.18f, l * 0.3f, l * 0.42f), 20f)
        b.box(0f, 66f, -l / 2f + 55f, w - 6f, 104f, 110f, lerpColor(color, hex(0xFF000000), 0.15f), color)
        b.box(0f, 92f, -l / 2f - 1f, w - 22f, 34f, 4f, glass)
        b.box(0f, 96f, 60f, w + 4f, 150f, l - 128f, hex(0xFFC5C8CC), hex(0xFFD6D9DC))
        b.box(0f, 20f, 60f, w - 20f, 10f, l - 140f, hex(0xFF333333))
        lights(b, w, l, 30f)
        return b.build()
    }

    private fun bike(color: Int, motor: Boolean, helmet: Int, shirt: Int): Model {
        val l = if (motor) VType.MOTORBIKE.l else VType.BICYCLE.l
        val b = ModelBuilder()
        val r = if (motor) 19f else 24f
        b.tube(-4f, r, -l / 2f + r, 4f, r, -l / 2f + r, r, r, tyre, 10)
        b.tube(-4f, r, l / 2f - r, 4f, r, l / 2f - r, r, r, tyre, 10)
        if (motor) {
            b.box(0f, 40f, 0f, 22f, 26f, l * 0.6f, color)
            b.box(0f, 56f, 8f, 18f, 8f, l * 0.3f, hex(0xFF2A2A2A))
        } else {
            b.tube(0f, r, -l / 2f + r, 0f, 52f, 0f, 3f, 3f, color, 7)
            b.tube(0f, 52f, 0f, 0f, r, l / 2f - r, 3f, 3f, color, 7)
        }
        b.tube(-22f, 64f, -l * 0.32f, 22f, 64f, -l * 0.32f, 3f, 3f, hex(0xFF2A2A2A), 7)
        // Rider (helmet 0 = thrown off already)
        if (helmet == 0) return b.build()
        b.ellipsoid(0f, 86f, 6f, 15f, 24f, 12f, shirt, 8, 5)
        b.ellipsoid(0f, 116f, -2f, 11f, 11f, 11f, helmet, 8, 5)
        b.tube(-12f, 96f, 2f, -20f, 70f, -l * 0.3f, 5f, 4f, shirt, 7)
        b.tube(12f, 96f, 2f, 20f, 70f, -l * 0.3f, 5f, 4f, shirt, 7)
        b.tube(-8f, 64f, 14f, -10f, 34f, 0f, 6f, 5f, hex(0xFF2E3440), 7)
        b.tube(8f, 64f, 14f, 10f, 34f, 0f, 6f, 5f, hex(0xFF2E3440), 7)
        return b.build()
    }
}

/** Draws simple box buildings with window grids straight from projected corners. */
class BuildingPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val p = FloatArray(24)
    private val q = FloatArray(12)

    /**
     * Box from (x0..x1, z0..z1), height h. [roadSide] is the x of the face that looks at the street.
     * Lit windows are appended to [litOut] as quads (8 floats each) for drawing after the night overlay.
     */
    fun draw(c: Canvas, proj: Projector, x0: Double, x1: Double, z0: Double, z1: Double, h: Double,
             wall: Int, roof: Int, seed: Int, litOut: FloatArray?, litCount: IntArray?) {
        val xs = doubleArrayOf(x0, x1, x1, x0)
        val zs = doubleArrayOf(z0, z0, z1, z1)
        for (i in 0 until 4) {
            if (!proj.project(xs[i], 0.0, zs[i], p, i * 3)) return
            if (!proj.project(xs[i], h, zs[i], p, 12 + i * 3)) return
        }
        // Side faces: draw those facing the camera (back faces are hidden by the roof/front)
        val faces = arrayOf(intArrayOf(0, 1), intArrayOf(1, 2), intArrayOf(2, 3), intArrayOf(3, 0))
        val shades = floatArrayOf(0.78f, 0.62f, 0.9f, 0.7f)
        for ((fi, fc) in faces.withIndex()) {
            val a = fc[0]; val b = fc[1]
            // Only faces turned towards the camera
            val nx = intArrayOf(0, 1, 0, -1)[fi]
            val nz = intArrayOf(-1, 0, 1, 0)[fi]
            val mx = (xs[a] + xs[b]) / 2.0
            val mz = (zs[a] + zs[b]) / 2.0
            if (nx * (proj.camX - mx) + nz * (proj.camZ - mz) <= 0.0) continue
            val ax = p[a * 3]; val ay = p[a * 3 + 1]; val bx = p[b * 3]; val by = p[b * 3 + 1]
            val tx = p[12 + b * 3]; val ty = p[12 + b * 3 + 1]
            path.reset()
            path.moveTo(ax, ay); path.lineTo(bx, by); path.lineTo(tx, ty); path.lineTo(p[12 + a * 3], p[12 + a * 3 + 1]); path.close()
            fill.color = scale(wall, shades[fi])
            c.drawPath(path, fill)
            windows(c, proj, xs[a], zs[a], xs[b], zs[b], h, seed + fi, scale(wall, shades[fi] * 0.55f), litOut, litCount)
        }
        path.reset()
        path.moveTo(p[12], p[13]); path.lineTo(p[15], p[16]); path.lineTo(p[18], p[19]); path.lineTo(p[21], p[22]); path.close()
        fill.color = roof
        c.drawPath(path, fill)
        // Roof detail: an AC box or water tank
        if (seed % 3 == 0) {
            val cxw = (x0 + x1) / 2.0; val czw = (z0 + z1) / 2.0
            if (proj.project(cxw - 20, h + 26, czw - 20, q, 0) && proj.project(cxw + 20, h + 26, czw - 20, q, 3) &&
                proj.project(cxw + 20, h + 26, czw + 20, q, 6) && proj.project(cxw - 20, h + 26, czw + 20, q, 9)) {
                path.reset()
                path.moveTo(q[0], q[1]); path.lineTo(q[3], q[4]); path.lineTo(q[6], q[7]); path.lineTo(q[9], q[10]); path.close()
                fill.color = hex(0xFFB5BABF)
                c.drawPath(path, fill)
            }
        }
    }

    private fun windows(c: Canvas, proj: Projector, ax: Double, az: Double, bx: Double, bz: Double, h: Double,
                        seed: Int, color: Int, litOut: FloatArray?, litCount: IntArray?) {
        val len = kotlin.math.hypot(bx - ax, bz - az)
        val cols = (len / 46.0).toInt()
        val rows = ((h - 30.0) / 52.0).toInt()
        if (cols < 1 || rows < 1) return
        var r = seed
        for (i in 0 until cols) for (j in 0 until rows) {
            val u0 = (i + 0.25) / cols; val u1 = (i + 0.75) / cols
            val y0 = 24.0 + j * 52.0; val y1 = y0 + 30.0
            val x0 = ax + (bx - ax) * u0; val z0 = az + (bz - az) * u0
            val x1 = ax + (bx - ax) * u1; val z1 = az + (bz - az) * u1
            if (!proj.project(x0, y0, z0, q, 0) || !proj.project(x1, y0, z1, q, 3) ||
                !proj.project(x1, y1, z1, q, 6) || !proj.project(x0, y1, z0, q, 9)) continue
            path.reset()
            path.moveTo(q[0], q[1]); path.lineTo(q[3], q[4]); path.lineTo(q[6], q[7]); path.lineTo(q[9], q[10]); path.close()
            fill.color = color
            c.drawPath(path, fill)
            r = r * 1103515245 + 12345
            if (litOut != null && litCount != null && ((r ushr 16) and 3) != 0 && litCount[0] < litOut.size / 8) {
                val o = litCount[0] * 8
                litOut[o] = q[0]; litOut[o + 1] = q[1]; litOut[o + 2] = q[3]; litOut[o + 3] = q[4]
                litOut[o + 4] = q[6]; litOut[o + 5] = q[7]; litOut[o + 6] = q[9]; litOut[o + 7] = q[10]
                litCount[0]++
            }
        }
    }

    private fun scale(c: Int, k: Float): Int {
        val r = min(255f, ((c shr 16) and 0xFF) * k).toInt()
        val g = min(255f, ((c shr 8) and 0xFF) * k).toInt()
        val b = min(255f, (c and 0xFF) * k).toInt()
        return (c and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
    }
}
