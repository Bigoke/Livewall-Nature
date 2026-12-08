package za.co.houtenhuiz.taxilive

import kotlin.math.sin

/** Someone crossing at a zebra crossing. */
class Ped(var x: Float, var wy: Double, var dir: Float, val speed: Float, val look: Int) {
    var phase = 0f        // walk cycle
    var waiting = false
    var targeted = false  // the user picked this one: they freeze in the headlights
    var jump = 0f         // hops out of the way of passing traffic
    var said = false
    val shirt = Street.SHIRTS[look % Street.SHIRTS.size]
    val pants = Street.PANTS[(look / 7) % Street.PANTS.size]
    val skin = Street.SKINS[(look / 31) % Street.SKINS.size]
    val hair = Street.HAIR[(look / 113) % Street.HAIR.size]
}

/** A shop or service sign on a building front. */
class SignDef(val text: String, val bg: Int, val fg: Int, val helipad: Boolean = false)

object Street {
    val SHIRTS = intArrayOf(hex(0xFFD84315), hex(0xFF1565C0), hex(0xFFF9A825), hex(0xFF2E7D32), hex(0xFFEEEEEE), hex(0xFF6A1B9A), hex(0xFF37474F))
    val PANTS = intArrayOf(hex(0xFF263238), hex(0xFF3E4C78), hex(0xFF5D4037), hex(0xFF9E9E9E), hex(0xFF1B1B1B))
    val SKINS = intArrayOf(hex(0xFF5A3825), hex(0xFF8D5524), hex(0xFFC68642), hex(0xFFE0AC69), hex(0xFF3D2314))
    val HAIR = intArrayOf(hex(0xFF1A1A1A), hex(0xFF3B2A1E), hex(0xFF6B4E2E))

    private val board = intArrayOf(hex(0xFFF4F1E8), hex(0xFF22262B), hex(0xFF2D3E50), hex(0xFF7A1F2B), hex(0xFF1F5E46))

    /** Signs are plain lettering on neutral boards; the services use their usual public colours. */
    val SIGNS = listOf(
        SignDef("SANTAM", board[0], hex(0xFF22262B)),
        SignDef("NIKE", board[1], hex(0xFFF4F1E8)),
        SignDef("VODACOM", board[0], hex(0xFF22262B)),
        SignDef("POLICE", hex(0xFF1A3F8F), hex(0xFFFFFFFF)),
        SignDef("PEP", board[2], hex(0xFFF4F1E8)),
        SignDef("HOSPITAL", hex(0xFFFFFFFF), hex(0xFFC62828), helipad = true),
        SignDef("CHECKERS", board[1], hex(0xFFF4F1E8)),
        SignDef("PnP", board[0], hex(0xFF22262B)),
        SignDef("WOOLWORTHS", board[1], hex(0xFFF4F1E8)),
        SignDef("PHARMACY", hex(0xFF1F7A3E), hex(0xFFFFFFFF)),
        SignDef("BUTCHERY", board[3], hex(0xFFF4F1E8)),
        SignDef("HAIR SALON", board[4], hex(0xFFF4F1E8)),
        SignDef("TAVERN", board[3], hex(0xFFFFD54F)),
        SignDef("SPAZA SHOP", board[2], hex(0xFFFFD54F)),
        SignDef("TAXI RANK", hex(0xFFFFC21A), hex(0xFF1A1A1A))
    )

    private val cache = HashMap<String, Model>()

    /** Walking figure; [frame] 0..7 swings the arms and legs. */
    fun person(shirt: Int, pants: Int, skin: Int, hair: Int, frame: Int, run: Boolean = false): Model =
        cache.getOrPut("p$shirt/$pants/$skin/$hair/$frame/$run") {
            val b = ModelBuilder()
            addPerson(b, 0f, 0f, shirt, pants, skin, hair, frame, run, false)
            b.build()
        }

    private fun addPerson(b: ModelBuilder, ox: Float, oz: Float, shirt: Int, pants: Int, skin: Int, hair: Int,
                          frame: Int, run: Boolean, armsForward: Boolean) {
        val a = sin(frame / 8f * 6.2832f) * (if (run) 0.75f else 0.45f)
        val stride = if (run) 26f else 18f
        val lean = if (run) -6f else 0f
        for (side in floatArrayOf(-1f, 1f)) {
            val sw = a * side
            b.tube(ox + side * 6f, 40f, oz, ox + side * 6f, 3f, oz - sw * stride, 5f, 4f, pants, 6)
            b.box(ox + side * 6f, 2.5f, oz - sw * stride - 3f, 9f, 5f, 14f, hex(0xFF202020))
            if (armsForward) {
                b.tube(ox + side * 13f, 64f, oz + lean, ox + side * 15f, 46f, oz - 22f, 4f, 3.4f, shirt, 6)
            } else {
                b.tube(ox + side * 13f, 64f, oz + lean, ox + side * 16f, 44f, oz + sw * stride * 0.8f, 4f, 3.4f, shirt, 6)
                b.ellipsoid(ox + side * 16f, 42f, oz + sw * stride * 0.8f, 3.5f, 3.5f, 3.5f, skin, 6, 4)
            }
        }
        b.ellipsoid(ox, 54f, oz + lean * 0.5f, 13f, 15f, 9f, shirt, 9, 6)
        b.ellipsoid(ox, 75f, oz + lean, 7.5f, 8.5f, 7.5f, skin, 8, 5)
        b.ellipsoid(ox, 79.5f, oz + lean + 1.5f, 7.8f, 5f, 7.8f, hair, 8, 4)
    }

    private val tyre = hex(0xFF161616)
    private val glass = hex(0xFF2B3640)

    /** The player's cab. Forward is -z. */
    fun cab(kind: String, frame: Int): Model = cache.getOrPut("cab-$kind-${if (kind == "rickshaw") frame else 0}") {
        when (kind) {
            "minibus" -> Models3D.vehicle(VType.MINIBUS, hex(0xFFB71C1C))
            "tuktuk" -> tuktuk()
            "rickshaw" -> rickshaw(frame)
            "london" -> londonCab()
            else -> Models3D.vehicle(VType.TAXI, 0)
        }
    }

    /** Footprint (width, length) of each cab for the driving and collision code. */
    fun cabSize(kind: String): Pair<Float, Float> = when (kind) {
        "minibus" -> VType.MINIBUS.w to VType.MINIBUS.l
        "tuktuk" -> 92f to 178f
        "rickshaw" -> 84f to 250f
        "london" -> 114f to 236f
        else -> VType.TAXI.w to VType.TAXI.l
    }

    private fun tuktuk(): Model {
        val b = ModelBuilder()
        val body = hex(0xFF2E8B57)
        val roof = hex(0xFFF2C230)
        val l = 178f
        // Three wheels: one in front, two behind
        b.tube(-5f, 15f, -l * 0.36f, 5f, 15f, -l * 0.36f, 15f, 15f, tyre, 10)
        for (side in floatArrayOf(-1f, 1f)) b.tube(side * 38f, 16f, l * 0.3f, side * 48f, 16f, l * 0.3f, 16f, 16f, tyre, 10)
        // Nose, floor and rear bench
        b.frustum(0f, 14f, -l * 0.3f, 34f, 40f, 70f, 24f, 18f, 4f, body, body)
        b.box(0f, 24f, l * 0.12f, 88f, 18f, l * 0.6f, lerpColor(body, hex(0xFF000000), 0.2f), body)
        b.box(0f, 44f, l * 0.3f, 80f, 22f, 34f, hex(0xFF3B2F2A))
        b.box(0f, 58f, l * 0.42f, 84f, 40f, 10f, body)
        b.box(0f, 62f, -l * 0.26f, 60f, 30f, 3f, glass)
        // Pillars and canopy
        for (sx in floatArrayOf(-1f, 1f)) for (sz in floatArrayOf(-0.26f, 0.44f)) b.tube(sx * 38f, 30f, l * sz, sx * 38f, 102f, l * sz, 2.5f, 2.5f, hex(0xFF1E1E1E), 6)
        b.frustum(0f, 100f, l * 0.09f, 90f, l * 0.76f, 112f, 84f, l * 0.68f, 0f, lerpColor(roof, hex(0xFF000000), 0.15f), roof)
        // Driver
        b.ellipsoid(0f, 62f, -l * 0.06f, 12f, 14f, 9f, hex(0xFF1565C0), 8, 5)
        b.ellipsoid(0f, 82f, -l * 0.07f, 7f, 8f, 7f, hex(0xFF8D5524), 8, 5)
        b.box(0f, 70f, -l * 0.2f, 40f, 3f, 4f, hex(0xFF222222))
        b.box(-24f, 30f, -l * 0.42f, 14f, 8f, 4f, hex(0xFFFFF4C2))
        b.box(24f, 30f, -l * 0.42f, 14f, 8f, 4f, hex(0xFFFFF4C2))
        b.box(-34f, 34f, l / 2f, 12f, 8f, 4f, hex(0xFFB3141B))
        b.box(34f, 34f, l / 2f, 12f, 8f, 4f, hex(0xFFB3141B))
        return b.build()
    }

    private fun rickshaw(frame: Int): Model {
        val b = ModelBuilder()
        val wood = hex(0xFF7A3E1D)
        val hood = hex(0xFF8E1F2B)
        val cz = 50f
        // Two big spoked wheels
        for (side in floatArrayOf(-1f, 1f)) {
            b.tube(side * 36f, 34f, cz + 16f, side * 42f, 34f, cz + 16f, 34f, 34f, hex(0xFF2A1A10), 12)
            b.tube(side * 35f, 34f, cz + 16f, side * 43f, 34f, cz + 16f, 6f, 6f, hex(0xFF9E9E9E), 8)
        }
        // Seat, footrest, folding hood
        b.box(0f, 52f, cz + 10f, 66f, 14f, 46f, wood)
        b.box(0f, 70f, cz + 10f, 62f, 8f, 40f, hex(0xFFC9A227))
        b.box(0f, 28f, cz - 34f, 54f, 5f, 34f, wood)
        b.frustum(0f, 70f, cz + 30f, 70f, 26f, 128f, 64f, 40f, -10f, hood, hood)
        // Passenger
        b.ellipsoid(0f, 92f, cz + 12f, 14f, 17f, 11f, hex(0xFF5C6BC0), 8, 5)
        b.ellipsoid(0f, 116f, cz + 8f, 8f, 9f, 8f, hex(0xFFE0AC69), 8, 5)
        b.ellipsoid(0f, 121f, cz + 9.5f, 8.3f, 5f, 8.3f, hex(0xFF3B2A1E), 8, 4)
        // Shafts down to the puller's hands
        for (side in floatArrayOf(-1f, 1f)) b.tube(side * 30f, 52f, cz - 10f, side * 20f, 46f, -96f, 3f, 2.5f, wood, 6)
        // The puller, running
        addPerson(b, 0f, -96f, hex(0xFFF2F2F2), hex(0xFF3E4C78), hex(0xFF8D5524), hex(0xFF1A1A1A), frame, true, true)
        return b.build()
    }

    private fun londonCab(): Model {
        val b = ModelBuilder()
        val black = hex(0xFF15171A)
        val l = 236f
        val w = 114f
        val hw = w / 2f
        val hl = l / 2f
        for (z in floatArrayOf(-l * 0.32f, l * 0.33f)) for (side in floatArrayOf(-1f, 1f)) {
            val x0 = side * (hw - 18f)
            b.tube(x0, 18f, z, x0 + side * 12f, 18f, z, 18f, 18f, tyre, 10)
            b.tube(x0 + side * 11f, 18f, z, x0 + side * 12.5f, 18f, z, 10f, 10f, hex(0xFFC0C6CC), 8)
        }
        fun st(z: Float, y0: Float, y1: Float, wb: Float, wt: Float) = ModelBuilder.Station(z, y0, y1, wb, wt)
        // Rounded bonnet and body
        b.loft(listOf(
            st(-hl, 18f, 40f, hw - 16f, hw - 20f),
            st(-hl + 6f, 13f, 46f, hw - 5f, hw - 10f),
            st(-hl + 30f, 12f, 52f, hw - 1f, hw - 5f),
            st(-hl * 0.3f, 12f, 54f, hw, hw - 3f),
            st(hl - 24f, 12f, 54f, hw, hw - 3f),
            st(hl - 5f, 14f, 50f, hw - 5f, hw - 10f),
            st(hl, 18f, 44f, hw - 14f, hw - 18f)
        ), 3.6f, 24) { _, y, _ -> if (y < 17f) hex(0xFF0B0C0D) else black }
        // Tall, rounded passenger cabin
        b.loft(listOf(
            st(-l * 0.24f, 50f, 54f, hw - 4f, hw - 6f),
            st(-l * 0.13f, 50f, 98f, hw - 4f, hw - 14f),
            st(-l * 0.05f, 50f, 104f, hw - 4f, hw - 15f),
            st(l * 0.28f, 50f, 104f, hw - 4f, hw - 15f),
            st(l * 0.38f, 50f, 94f, hw - 4f, hw - 16f),
            st(l * 0.43f, 50f, 56f, hw - 5f, hw - 8f)
        ), 3.6f, 24) { _, y, _ -> if (y > 100f || y < 60f) black else glass }
        // Chrome grille, roof light
        b.loft(listOf(
            st(-hl - 1f, 24f, 46f, 20f, 18f),
            st(-hl + 3f, 24f, 46f, 20f, 18f)
        ), 4f, 12) { _, _, _ -> hex(0xFFBFC5CC) }
        b.loft(listOf(
            st(-l * 0.1f, 103f, 105f, 20f, 20f),
            st(-l * 0.1f + 3f, 103f, 115f, 22f, 18f),
            st(-l * 0.1f + 15f, 103f, 115f, 22f, 18f),
            st(-l * 0.1f + 18f, 103f, 105f, 20f, 20f)
        ), 4f, 14) { _, y, _ -> if (y > 110f) hex(0xFFFFB300) else hex(0xFF1A1A1A) }
        for (side in floatArrayOf(-1f, 1f)) {
            b.ellipsoid(side * hw * 0.62f, 40f, -hl + 6f, 11f, 11f, 6f, hex(0xFFFFF4C2), 8, 5)
            b.box(side * hw * 0.62f, 40f, hl - 2f, 18f, 10f, 4f, hex(0xFFB3141B))
            b.ellipsoid(side * (hw + 4f), 62f, -l * 0.2f, 5f, 4f, 7f, black, 6, 4)
        }
        return b.build()
    }
}
