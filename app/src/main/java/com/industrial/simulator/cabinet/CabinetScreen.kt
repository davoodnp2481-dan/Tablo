package com.industrial.simulator.cabinet

import android.content.Context
import android.widget.Toast
import com.industrial.simulator.R
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import com.industrial.simulator.components.ComponentRegistry
import com.industrial.simulator.editor.RealisticAssets
import com.industrial.simulator.editor.drawRealistic
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

@Composable
fun CabinetScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("cabinet", Context.MODE_PRIVATE)
    var cab by remember {
        mutableStateOf(runCatching { Json.decodeFromString<Cabinet>(prefs.getString("c2", "")!!) }.getOrDefault(Cabinet()))
    }
    var sel by remember { mutableStateOf<Int?>(null) }
    var wireFrom by remember { mutableStateOf<Int?>(null) }
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var view by remember { mutableStateOf(IntSize.Zero) }
    var settings by remember { mutableStateOf(false) }
    LaunchedEffect(cab) { prefs.edit().putString("c2", Json.encodeToString(cab)).apply() }
    val box = ImageBitmap.imageResource(R.drawable.cab_box)
    val railImg = ImageBitmap.imageResource(R.drawable.cab_rail)
    val ductImg = ImageBitmap.imageResource(R.drawable.cab_duct)
    val measurer = rememberTextMeasurer()

    // the mounting plate inside the enclosure picture spans x 195..1043, y 156..1087 px
    fun pxPerMm() = minOf(view.width / (cab.width * box.width / 848f), view.height / (cab.height * box.height / 931f)) * zoom
    fun origin(): Offset {
        val s = pxPerMm()
        return Offset((view.width - cab.width * s) / 2, (view.height - cab.height * s) / 2) + pan
    }
    fun toMm(p: Offset) = (p - origin()) / pxPerMm()
    fun hit(p: Offset): Item? {
        val m = toMm(p)
        return cab.items.filter { m.x >= it.x && m.x <= it.x + it.w && m.y >= it.y && m.y <= it.y + it.h }
            .maxByOrNull { if (it.kind.isDevice) 2 else if (it.kind == Kind.RAIL) 1 else 0 }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFFF2F5F8))) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onBack) { Text("بازگشت") }
            TextButton({ settings = true }) { Text("تنظیمات") }
            TextButton({ zoom = 1f; pan = Offset.Zero }) { Text("نمای کامل") }
            Kind.values().forEach { k ->
                OutlinedButton({
                    val next = cab.add(k, cab.item(sel)?.let { it.rail ?: it.id })
                    if (next == cab) Toast.makeText(context, "ابتدا ریلی با جای خالی اضافه کنید", Toast.LENGTH_SHORT).show()
                    else { cab = next; sel = next.items.last().id }
                }, Modifier.padding(end = 6.dp)) { Text(k.title) }
            }
        }
        val paths = remember(cab) { cab.layout() }
        val missing = paths.count { it == null }
        Text(
            if (wireFrom != null) "قطعهٔ دوم را لمس کنید"
            else "اشغال ${cab.occupancy()}٪ ، تداخل ${cab.conflicts().size} ، بیرون ${cab.outside().size} ، سیم بدون مسیر داکت $missing",
            Modifier.padding(horizontal = 12.dp), fontSize = 13.sp,
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { view = it }) {
                Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val target = hit(down.position)
                        var travel = Offset.Zero
                        var multi = false
                        while (true) {
                            val e = awaitPointerEvent()
                            if (e.changes.none { it.pressed }) break
                            if (e.changes.count { it.pressed } > 1) {
                                multi = true
                                val c = e.calculateCentroid(useCurrent = false)
                                val before = toMm(c)
                                zoom = (zoom * e.calculateZoom()).coerceIn(0.5f, 8f)
                                pan += c - (origin() + before * pxPerMm()) + e.calculatePan()
                            } else if (!multi) {
                                val d = e.calculatePan()
                                travel += d
                                if (travel.getDistance() > viewConfiguration.touchSlop) {
                                    if (target != null && target.id == sel) {
                                        val m = travel / pxPerMm()
                                        cab = cab.move(target.id, ((target.x + m.x) / 5).roundToInt() * 5, ((target.y + m.y) / 5).roundToInt() * 5)
                                    } else pan += d
                                }
                            }
                            e.changes.forEach { it.consume() }
                        }
                        if (!multi && travel.getDistance() <= viewConfiguration.touchSlop) {
                            val from = wireFrom
                            if (from != null && target != null && target.kind.isDevice && target.id != from) {
                                cab = cab.copy(wires = cab.wires + Link(from, target.id))
                            }
                            wireFrom = null
                            sel = target?.id
                        }
                    }
                }) {
                    val u = 10 // drawing units per mm
                    val o = origin()
                    withTransform({ translate(o.x, o.y); scale(pxPerMm() / u, pxPerMm() / u, Offset.Zero) }) {
                        val kx = cab.width * u / 848f
                        val ky = cab.height * u / 931f
                        drawImage(box, dstOffset = IntOffset((-195 * kx).toInt(), (-156 * ky).toInt()),
                            dstSize = IntSize((box.width * kx).toInt(), (box.height * ky).toInt()))
                        val bad = cab.conflicts() + cab.outside()
                        val order = cab.items.sortedBy { if (it.kind == Kind.DUCT) 0 else if (it.kind == Kind.RAIL) 1 else 2 }
                        var opened = false
                        order.forEach { i ->
                            if (!opened && i.kind != Kind.DUCT) { openJoints(cab, u); opened = true }
                            val at = Offset(i.x * u * 1f, i.y * u * 1f)
                            val sz = Size(i.w * u * 1f, i.h * u * 1f)
                            if (i.kind.isDevice) {
                                withTransform({
                                    translate(at.x + sz.width / 2, at.y + sz.height / 2)
                                    rotate((if (i.vertical) 90f else 0f) + (if (i.flipped) 180f else 0f), Offset.Zero)
                                    translate(-i.kind.w * u / 2f, -i.kind.h * u / 2f)
                                }) { part(i.kind) }
                                if (i.id in bad) drawRect(Color(0x66E53935), at, sz)
                            } else {
                                val rail = i.kind == Kind.RAIL
                                withTransform({
                                    if (i.vertical) { translate(at.x + sz.width, at.y); rotate(90f, Offset.Zero) } else translate(at.x, at.y)
                                }) {
                                    val len = i.length * u
                                    val th = i.kind.h * u
                                    if (rail) strip(railImg, len, th, 190, 190, 186) else strip(ductImg, len, th, 100, 300, 78)
                                }
                            }
                            if (i.id == sel) drawRect(Color(0xFFE67E00), at, sz, style = Stroke(20f))
                        }
                        if (!opened) openJoints(cab, u)
                        val colors = listOf(Color(0xFFD32F2F), Color(0xFF212121), Color(0xFF1565C0), Color(0xFF6D4C41))
                        paths.forEachIndexed { n, p ->
                            p?.zipWithNext()?.forEach { (m, q) ->
                                drawLine(colors[n % colors.size], Offset(m.x * u, m.y * u), Offset(q.x * u, q.y * u), 22f, StrokeCap.Square)
                            }
                        }
                    }
                }
                val item = cab.item(sel)
                if (item != null && view.width > 0) {
                    val under = origin() + Offset(item.x.toFloat(), (item.y + item.h).toFloat()) * pxPerMm()
                    Surface(
                        Modifier.absoluteOffset {
                            IntOffset(under.x.roundToInt().coerceIn(0, view.width / 3), under.y.roundToInt().coerceIn(0, maxOf(0, view.height - 130)))
                        },
                        shadowElevation = 4.dp,
                    ) {
                        Row {
                            TextButton({ cab = cab.rotate(item.id) }) { Text("چرخش") }
                            if (item.kind.isDevice) TextButton({ wireFrom = item.id }) { Text("سیم") }
                            else {
                                TextButton({ cab = cab.resize(item.id, 25) }) { Text("بلندتر") }
                                TextButton({ cab = cab.resize(item.id, -25) }) { Text("کوتاه‌تر") }
                            }
                            TextButton({ cab = cab.remove(item.id); sel = null }) { Text("حذف") }
                        }
                    }
                }
            }
        }
    }
    if (settings) AlertDialog(
        onDismissRequest = { settings = false },
        confirmButton = { TextButton({ settings = false }) { Text("بستن") } },
        title = { Text("تنظیمات تابلو") },
        text = {
            Column {
                Stepper("عرض", cab.width, 50, 200..1200) { cab = cab.copy(width = it) }
                Stepper("ارتفاع", cab.height, 50, 200..2000) { cab = cab.copy(height = it) }
                Stepper("فاصلهٔ قطعات", cab.deviceGap, 1, 0..50) { cab = cab.copy(deviceGap = it) }
                TextButton({ cab = cab.copy(wires = emptyList()) }) { Text("حذف همهٔ سیم‌ها") }
                Text("ابعاد قطعات تقریبی و آموزشی است.", fontSize = 12.sp)
            }
        },
    )
}

/** Component art from the animated view, fitted to the footprint (drawing units = 0.1 mm). */
private fun DrawScope.part(kind: Kind) {
    val w = kind.w * 10
    val h = kind.h * 10
    val key = when (kind) {
        Kind.MCB1 -> "mcb1"
        Kind.MCB3 -> "mcb3"
        Kind.CONTACTOR -> "k_power"
        Kind.TIMER -> "timer"
        else -> null
    }
    val img = key?.let { RealisticAssets.pic(it) }
    if (img != null) {
        drawImage(img, dstSize = IntSize(w, h))
        return
    }
    val thermal = kind == Kind.THERMAL
    val def = ComponentRegistry.get(if (thermal) "thermal_unit" else "terminal") ?: return
    withTransform({
        scale(w / (if (thermal) 144f else 18f), h / (if (thermal) 104f else 40f), Offset.Zero)
        translate(if (thermal) 34f else 9f, if (thermal) 52f else 20f)
    }) { drawRealistic(def, active = false, operated = false) }
}

/** Removes the walls where two ducts meet, so wires can pass from one into the other. */
private fun DrawScope.openJoints(cab: Cabinet, u: Int) {
    val wall = 8
    val cap = 11
    val floor = Color(0xFFA7ACB1)
    fun fill(x1: Int, y1: Int, x2: Int, y2: Int) {
        if (x2 > x1 && y2 > y1) drawRect(floor, Offset(x1 * u * 1f, y1 * u * 1f), Size((x2 - x1) * u * 1f, (y2 - y1) * u * 1f))
    }
    val ducts = cab.items.filter { it.kind == Kind.DUCT }
    for (m in ducts) for (n in ducts) {
        if (m.id == n.id || !m.near(n, 5)) continue
        if (!m.vertical && n.vertical) {
            val x1 = n.x + wall
            val x2 = n.x + n.w - wall
            val y1 = m.y + wall
            val y2 = m.y + m.h - wall
            fill(if (m.x + m.w - cap <= x2) minOf(x1, m.x + m.w - cap) else x1, y1, if (m.x + cap >= x1) maxOf(x2, m.x + cap) else x2, y2)
            fill(x1, if (n.y + n.h - cap <= y2) minOf(y1, n.y + n.h - cap) else y1, x2, if (n.y + cap >= y1) maxOf(y2, n.y + cap) else y2)
        } else if (!m.vertical && !n.vertical && m.y == n.y && m.x < n.x) {
            fill(m.x + m.w - cap, m.y + wall, n.x + cap, m.y + m.h - wall)
        } else if (m.vertical && n.vertical && m.x == n.x && m.y < n.y) {
            fill(m.x + wall, m.y + m.h - cap, m.x + m.w - wall, n.y + cap)
        }
    }
}

/** Draws a rail or duct of any length: fixed end caps and a repeated middle section, so slots never stretch. */
private fun DrawScope.strip(img: ImageBitmap, len: Int, th: Int, cap: Int, mid: Int, period: Int) {
    val k = th.toFloat() / img.height
    val end = (cap * k).toInt()
    fun part(srcX: Int, srcW: Int, x: Int, w: Int) = drawImage(
        img, IntOffset(srcX, 0), IntSize(srcW, img.height), IntOffset(x, 0), IntSize(w, th))
    var x = end
    while (x < len - end) {
        val w = minOf((period * k).toInt(), len - end - x)
        part(mid, maxOf(1, (w / k).toInt()), x, w)
        x += w
    }
    part(0, cap, 0, end)
    part(img.width - cap, cap, len - end, end)
}

@Composable
private fun Stepper(label: String, value: Int, step: Int, range: IntRange, set: (Int) -> Unit) {
    Row {
        Text("$label: $value mm", Modifier.weight(1f).padding(top = 12.dp))
        TextButton({ set((value - step).coerceIn(range)) }) { Text("−") }
        TextButton({ set((value + step).coerceIn(range)) }) { Text("+") }
    }
}
