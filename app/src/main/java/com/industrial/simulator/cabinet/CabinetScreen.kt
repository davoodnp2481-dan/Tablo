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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.ui.Alignment
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay
import com.industrial.simulator.simulation.SimResult
import com.industrial.simulator.simulation.SimulationEngine

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun CabinetScreen(lesson: Lesson? = null, bench: Boolean = false, onBack: () -> Unit) {
    val context = LocalContext.current
    var closedDoors by remember { mutableStateOf(emptySet<Int>()) }
    var tester by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var probeAt by remember { mutableStateOf<Offset?>(null) }
    var editing by remember { mutableStateOf(false) }
    val teacher = remember { Teacher(context) }
    DisposableEffect(Unit) { onDispose { teacher.shutdown() } }
    fun speak(text: String) {
        if (!teacher.say(text) && teacher.failed) Toast.makeText(context, "صدای درونی بارگذاری نشد: ${teacher.error}", Toast.LENGTH_LONG).show()
    }
    var coachText by remember { mutableStateOf("") }
    var spokenFaults by remember { mutableStateOf(emptySet<String>()) }
    var prevOn by remember { mutableStateOf(emptySet<String>()) }
    var started by remember { mutableStateOf(false) }
    fun coach(vararg variants: String) { val t = Persona.pick(*variants); coachText = t; teacher.say(t) }
    var cat by remember { mutableStateOf(0) }
    var spin by remember { mutableStateOf(0f) }
    var lastTouch by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    var library by remember { mutableStateOf(false) }
    var touch by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    val haptic = LocalHapticFeedback.current
    // each lesson is saved on its own, so the free design is never overwritten
    val key = if (bench) "bench" else if (lesson == null) "c3" else "lesson_${lesson.name}"
    var guide by remember { mutableStateOf(lesson != null) }
    var report by remember { mutableStateOf<List<Check>?>(null) }
    val prefs = context.getSharedPreferences("cabinet", Context.MODE_PRIVATE)
    var cab by remember {
        mutableStateOf(runCatching { Json.decodeFromString<Cabinet>(prefs.getString(key, "")!!) }.getOrElse { lesson?.start() ?: if (bench) Cabinet(width = 1000, height = 480, bench = true) else Cabinet() })
    }
    var sel by remember { mutableStateOf<Int?>(null) }
    fun coachWire(a: Int, b: Int) {
        val x = cab.item(a)?.kind?.title ?: return
        val y = cab.item(b)?.kind?.title ?: return
        coach("سیم بین $x و $y وصل شد.", "یه اتصال تازه: $x به $y. بعدش حتماً آزمایشش کن.")
    }
    var wireFrom by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var view by remember { mutableStateOf(IntSize.Zero) }
    var menu by remember { mutableStateOf<Int?>(null) }
    var live by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(emptySet<String>()) }
    var latched by remember { mutableStateOf(emptySet<String>()) }
    var stopped by remember { mutableStateOf(emptySet<Int>()) }
    var level by remember { mutableStateOf(0) }
    var result by remember { mutableStateOf<SimResult?>(null) }
    LaunchedEffect(live) {
        result = null
        var burnt = emptySet<String>()
        while (live) {
            var r = SimulationEngine.step(cab.toProject(stopped), pressed, latched, emptyMap(), burnt, result, 0.1f)
            val wrong = cab.reversed(r)
            if (wrong.isNotEmpty()) r = SimulationEngine.step(cab.toProject(stopped, wrong), pressed, latched, emptyMap(), burnt, result, 0.1f)
            latched = r.latched
            burnt = r.burnt
            result = r
            spin = (spin + 40f) % 360f
            delay(100)
        }
    }
    var picked by remember { mutableStateOf<Link?>(null) }
    var settings by remember { mutableStateOf(false) }
    LaunchedEffect(cab) { prefs.edit().putString(key, Json.encodeToString(cab)).apply() }
    fun load(n: String) = ImageBitmap.imageResource(context.resources, context.resources.getIdentifier("cab_$n", "drawable", context.packageName))
    val art = remember { load(if (bench) "bench" else "open") }
    val closed = remember { load("closed") }
    val extra = remember { listOf("lampf", "lampb", "voltf", "voltb", "mccbon", "mccboff", "rcdon", "rcdoff").associateWith { load(it) } }
    val doors = (0 until cab.panels).map { n -> key(n) { animateFloatAsState(if (n in closedDoors) 0f else 1f, tween(800)).value } }
    fun dr(n: Int) = doors.getOrElse(n) { 1f }
    val press by animateFloatAsState(if (touch != null) 1f else 0f, tween(90))
    LaunchedEffect(touch) { if (touch != null) lastTouch = touch }
    // mounting area inside the background picture: x, y, width, height as fractions of the picture
    val plate = if (bench) floatArrayOf(173f / 1536, 42f / 1024, 1191f / 1536, 573f / 1024) else floatArrayOf(162f / 1536, 130f / 1024, 634f / 1536, 732f / 1024)
    val railImg = ImageBitmap.imageResource(R.drawable.cab_rail)
    val ductImg = ImageBitmap.imageResource(R.drawable.cab_duct)
    val pictures = remember { listOf("contactor", "aux", "thermal", "ebar", "nbar", "term", "gland", "cable1", "cable3", "copper",
        "bxlamp", "bxss", "bxstart", "bxstop", "timer2", "tester", "motor", "start", "stop", "w_red", "w_brown", "w_black", "w_grey", "w_blue", "w_pe").associateWith {
        ImageBitmap.imageResource(context.resources, when (it) { "motor" -> R.drawable.motor_3ph; "start" -> R.drawable.pic_pb_start; "stop" -> R.drawable.pic_pb_stop; else -> context.resources.getIdentifier("cab_$it", "drawable", context.packageName) })
    } }

    // the mounting plate inside the enclosure picture spans x 195..1043, y 156..1087 px
    // size of the background picture in millimetres
    fun picW() = cab.width / plate[2]
    fun picH() = cab.height / plate[3]
    // room left of the enclosure for the motor, and the floor below it
    fun leftPad() = if (bench) 0f else 280f
    fun extraH() = 0f
    fun pxPerMm() = minOf(view.width / (picW() + (cab.panels - 1) * cab.step + leftPad()), view.height / (picH() + extraH())) * zoom
    fun origin(): Offset {
        val s = pxPerMm()
        val w = picW() + (cab.panels - 1) * cab.step + leftPad()
        return Offset((view.width - w * s) / 2 + (leftPad() + plate[0] * picW()) * s, (view.height - (picH() + extraH()) * s) / 2 + plate[1] * picH() * s) + pan
    }
    fun toMm(p: Offset) = (p - origin()) / pxPerMm()
    fun hit(p: Offset): Item? {
        if (!bench && cab.panelOf(toMm(p).x) in closedDoors) return null
        val m = toMm(p)
        return cab.items.filter { m.x >= it.x && m.x <= it.x + it.w && m.y >= it.y && m.y <= it.y + it.h }
            .maxByOrNull { if (it.kind == Kind.AUX) 5 else if (it.kind == Kind.CONTACTOR) 4 else if (it.kind == Kind.DUCT) 0 else if (it.kind == Kind.RAIL) 1 else 3 }
    }

    fun pin(p: Offset): Pair<Int, String>? {
        if (!bench && cab.panelOf(toMm(p).x) in closedDoors) return null
        val m = toMm(p)
        return cab.items.flatMap { i -> cab.names(i).map { i.id to it } }
            .mapNotNull { k -> cab.point(k.first, k.second)?.let { k to kotlin.math.hypot(it.x - m.x, it.y - m.y) } }
            .filter { it.second < maxOf(if (cab.item(it.first.first)?.kind == Kind.MOTOR) 16f else 5f, 20f / pxPerMm()) }.minByOrNull { it.second }?.first
    }

    Column(Modifier.fillMaxSize().background(Color(0xFFF2F5F8))) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onBack) { Text("بازگشت") }
                        TextButton({ settings = true }) { Text("تنظیمات") }
            if (lesson != null) {
                TextButton({ guide = true }) { Text("راهنمای درس") }
                TextButton({
                    live = false
                    val checks = cab.assess(lesson)
                    prefs.edit().putString("report_${lesson.name}", competencyReport(lesson, checks,
                        prefs.getInt("hint_${lesson.name}", 0), prefs.getInt("wrong_${lesson.name}", 0))).apply()
                    report = checks
                    speak(if (checks.all { it.passed }) "آفرین، مدارت کاملاً درست کار می‌کنه. می‌تونی بری سراغ حالت عیب‌یابی." else "هنوز یه مورد برقرار نیست: ${checks.first { !it.passed }.title}. یه بار دیگه مدار رو بررسی کن.")
                }) { Text("ارزیابی") }
                TextButton({
                    val next = if (cab.wires.any { it.broken } || cab.items.any { it.dead }) cab else cab.injectFault(lesson)
                    if (next == null) Toast.makeText(context, "ابتدا مدار را کامل و بدون خطا ببندید", Toast.LENGTH_LONG).show()
                    else {
                        cab = next; level = 1
                        prefs.edit().putInt("hint_${lesson.name}", maxOf(1, prefs.getInt("hint_${lesson.name}", 0))).apply()
                    }
                }) { Text("عیب‌یابی") }
            }
            if (!bench) TextButton({ cab = cab.addPanel(); zoom = 1f; pan = Offset.Zero }) { Text("تابلوی جدید") }
            TextButton({ zoom = 1f; pan = Offset.Zero }) { Text("نمای کامل") }
            TextButton({ library = true }) { Text("📚 کتابخانهٔ قطعات") }
        }
        val paths = remember(cab) { cab.layout() }
        val missing = paths.count { it == null }
        Text(
            if (wireFrom != null) "ترمینال ${wireFrom?.second}: ترمینال مقصد را لمس کنید"
            else "اشغال ${cab.occupancy()}٪ ، تداخل ${cab.conflicts().size} ، بیرون ${cab.outside().size} ، سیم بدون مسیر داکت $missing",
            Modifier.padding(horizontal = 12.dp), fontSize = 13.sp,
        )
        if (live) Text(
            result?.faults?.firstOrNull()?.message ?: "شبیه‌سازی: شستی را نگه دارید؛ کلید یا بی‌متال را لمس کنید",
            Modifier.padding(horizontal = 12.dp), fontSize = 13.sp,
        )
        Surface(color = if (live) Color(0xFF2E7D32) else Color(0xFF455A64), modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                fun buzz() = haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                IconButton({ buzz(); live = true; sel = null; picked = null; wireFrom = null }) { Icon(Icons.Filled.PlayArrow, "شروع", tint = if (live) Color(0xFFB9F6CA) else Color.White) }
                IconButton({ buzz(); live = false; latched = emptySet() }) { Icon(Icons.Filled.Stop, "توقف", tint = if (live) Color.White else Color(0xFFFF8A80)) }
                IconButton({ buzz(); latched = emptySet(); if (live) result = null }) { Icon(Icons.Filled.Refresh, "ریست", tint = Color.White) }
                IconButton({ buzz(); tester = !tester; probeAt = if (tester) toMm(Offset(view.width / 2f, view.height / 2f)) - Offset(31f, 49f) else null; if (tester) live = true }) { Icon(Icons.Filled.FlashOn, "فازمتر", tint = if (tester) Color(0xFFFFEB3B) else Color.White) }
                Text(if (live) "● شبیه‌سازی روشن" else "■ حالت طراحی و سیم‌کشی", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        val groups = listOf(
            "ریل و داکت" to listOf(Kind.RAIL, Kind.DUCT),
            "حفاظت" to listOf(Kind.MCB1, Kind.MCB3, Kind.RCD, Kind.MCCB, Kind.THERMAL),
            "فرمان و قدرت" to listOf(Kind.CONTACTOR, Kind.AUX, Kind.TIMER, Kind.START, Kind.STOP),
            if (bench) "جعبه‌های میز کار" to listOf(Kind.BLAMP, Kind.BSS, Kind.BSTART, Kind.BSTOP) else "روی درب تابلو" to listOf(Kind.LAMP, Kind.VOLT),
            "اتصالات و منبع" to listOf(Kind.TERMINAL, Kind.NBAR, Kind.EBAR, Kind.GLAND),
            "بار و ابزار" to listOf(Kind.MOTOR, Kind.PROBE),
        )
        if (library) Surface(tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    groups.forEachIndexed { g, (name, _) -> TextButton({ cat = g }) { Text(name, fontWeight = if (cat == g) FontWeight.Bold else FontWeight.Normal) } }
                    TextButton({ library = false }) { Text("✕") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).height(92.dp)) {
                    groups[cat.coerceIn(0, groups.size - 1)].second.forEach { k ->
                        Column(Modifier.width(84.dp).clickable {
                            if (k == Kind.PROBE) {
                                tester = true; live = true; sel = null; library = false; probeAt = toMm(Offset(view.width / 2f, view.height / 2f)) - Offset(31f, 49f)
                                Toast.makeText(context, "سر فازمتر را روی ترمینال برق‌دار بگذارید (لمس ترمینال)", Toast.LENGTH_LONG).show()
                                return@clickable
                            }
                            val next = cab.add(k, cab.item(sel)?.let { it.rail ?: it.id }, cab.panelOf(toMm(Offset(view.width / 2f, view.height / 2f)).x))
                            val problem = when {
                                bench && (k == Kind.DUCT && false || k.isDoor) -> "${k.title} فقط روی درب تابلو نصب می‌شود"
                                next == cab -> if (k.isAccessory) "ابتدا کنتاکتور آزاد روی ریل افقی بگذارید" else "ابتدا ریلی با جای خالی اضافه کنید"
                                else -> null
                            }
                            if (problem != null) Toast.makeText(context, problem, Toast.LENGTH_SHORT).show()
                            else { cab = next; sel = next.items.last().id; library = false }
                        }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            val res = context.resources.getIdentifier(thumbnail(k), "drawable", context.packageName)
                            if (res != 0) Image(painterResource(res), k.title, Modifier.size(58.dp))
                            Text(k.title, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        if (coachText.isNotEmpty()) Surface(color = Color(0xFFFFF8E1), modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🎓 استاد: $coachText", Modifier.weight(1f).padding(8.dp), fontSize = 13.sp)
                TextButton({ coachText = "" }) { Text("✕") }
            }
        }
        val wire = picked
        if (wire != null && wire in cab.wires) TextButton({
            val fixed = wire.broken
            if (!fixed && lesson != null && cab.wires.any { it.broken }) prefs.edit().putInt("wrong_${lesson.name}", prefs.getInt("wrong_${lesson.name}", 0) + 1).apply()
            cab = cab.copy(wires = cab.wires.map { if (it == wire) it.copy(broken = false) else it }); picked = null
            Toast.makeText(context, if (fixed) "خطا برطرف شد؛ دوباره آزمایش کنید" else "این سیم سالم بود", Toast.LENGTH_SHORT).show()
        }) { Text("تعویض سیم") }
        if (wire != null) Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ cab = cab.removeWire(wire); picked = null }) { Text("حذف سیم") }
            if (wire in cab.wires) listOf("brown" to "قهوه‌ای", "black" to "مشکی", "grey" to "خاکستری", "red" to "قرمز").forEach { (c, title) ->
                TextButton({ cab = cab.paint(wire, c); picked = wire.copy(color = c) }) { Text(title) }
            }
        }
        val motion = cab.items.filter { it.kind in listOf(Kind.CONTACTOR, Kind.MCB1, Kind.MCB3, Kind.MCCB, Kind.RCD) }.associate { i ->
            i.id to key(i.id) {
                val moved = if (i.kind == Kind.CONTACTOR) "${i.id}c" in (result?.coilsOn ?: emptySet()) else "${i.id}" in latched
                animateFloatAsState(if (moved) 1f else 0f, tween(180)).value
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { view = it }) {
                Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val grip = probeAt?.let { it + Offset(62.7f, 97.8f) }
                        if (live && tester && grip != null && toMm(down.position).let { kotlin.math.hypot(it.x - grip.x, it.y - grip.y) } < 24f) {
                            // the phase tester moves only while its red end is held
                            while (true) {
                                val e = awaitPointerEvent()
                                if (e.changes.none { it.pressed }) break
                                probeAt = toMm(e.changes.first().position) - Offset(62.7f, 97.8f)
                                e.changes.forEach { it.consume() }
                            }
                            return@awaitEachGesture
                        }
                        val target = hit(down.position)
                        var travel = Offset.Zero
                        var multi = false
                        val start = cab
                        if (live) {
                            val hitId = target?.id
                            val kind = target?.kind
                            val key = "$hitId"
                            if (target != null) {
                                val m = toMm(down.position)
                                val fx = (m.x - target.x) / target.w
                                val fy = (m.y - target.y) / target.h
                                val spot = when {
                                    kind == Kind.START || kind == Kind.STOP -> Offset(0.5f, 0.5f)
                                    kind == Kind.THERMAL && fx > 0.75f && fy in 0.30f..0.46f -> Offset(0.86f, 0.38f)
                                    kind == Kind.THERMAL && fx > 0.75f && fy in 0.50f..0.67f -> Offset(0.86f, 0.58f)
                                    kind == Kind.RCD && fx > 0.66f && fy in 0.2f..0.34f -> Offset(0.81f, 0.265f)
                                    else -> null
                                }
                                if (spot != null) { touch = target.id to spot; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                            }
                            if (target != null && (kind == Kind.BSS || kind == Kind.BSTART || kind == Kind.BSTOP)) {
                                val fx = (toMm(down.position).x - target.x) / target.w
                                val k = (fx * 4).toInt().coerceIn(0, 3)
                                val stop = kind == Kind.BSTOP || (kind == Kind.BSS && fx * 4 - k < 0.5f)
                                pressed = pressed + "${target.id}${if (stop) "s" else "g"}$k"
                                touch = target.id to Offset((k + (if (kind == Kind.BSS) (if (stop) 0.3f else 0.7f) else 0.5f)) / 4f, 0.52f)
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            if (kind == Kind.START || kind == Kind.STOP) pressed = pressed + key
                            if (kind == Kind.THERMAL && target != null) {
                                val m = toMm(down.position)
                                val fx = (m.x - target.x) / target.w
                                val fy = (m.y - target.y) / target.h
                                // RESET and STOP positions on the relay picture
                                when {
                                    fx > 0.75f && fy in 0.30f..0.46f -> latched = latched - key
                                    fx > 0.75f && fy in 0.50f..0.67f -> stopped = stopped + target.id
                                    else -> latched = latched + key
                                }
                            }
                            if (kind == Kind.MCB1 || kind == Kind.MCB3 || kind == Kind.MCCB || kind == Kind.RCD) {
                                val both = setOf(key, "${key}n")
                                val m = toMm(down.position)
                                // the TEST button of the RCD trips it at once
                                val test = kind == Kind.RCD && target != null && (m.x - target.x) / target.w > 0.66f && (m.y - target.y) / target.h in 0.2f..0.34f
                                latched = if (test || key !in latched) latched + both else latched - both
                            }
                        }
                        val m0 = toMm(down.position)
                        var held = 0L
                        while (true) {
                            val e = awaitPointerEvent()
                            held = e.changes.first().uptimeMillis - down.uptimeMillis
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
                        pressed = emptySet()
                        touch = null
                        stopped = emptySet()
                        val moved = travel.getDistance() > viewConfiguration.touchSlop
                        if (moved && target?.kind?.isAccessory == true && target.id == sel) {
                            cab = cab.drop(target.id) ?: start.also {
                                Toast.makeText(context, "این قطعه باید روی یک کنتاکتور آزاد قرار گیرد", Toast.LENGTH_SHORT).show()
                            }
                        }
                        if (live && tester && !multi && !moved) probe = pin(down.position)
                        if (!live && !multi && !moved && held > 500) menu = cab.panelOf(m0.x)
                        else if (!live && !multi && !moved) {
                            val from = wireFrom
                            val to = pin(down.position)
                            if (to != null) {
                                if (from == null) wireFrom = to
                                else { cab = cab.connect(from.first, from.second, to.first, to.second); coachWire(from.first, to.first); wireFrom = null }
                                sel = null
                                picked = null
                            } else {
                                wireFrom = null
                                val m = toMm(down.position)
                                val links = cab.allWires()
                                val near = cab.layout().indexOfFirst { p ->
                                    p != null && p.zipWithNext().any { (a, b) ->
                                        val x = m.x.coerceIn(minOf(a.x, b.x), maxOf(a.x, b.x))
                                        val y = m.y.coerceIn(minOf(a.y, b.y), maxOf(a.y, b.y))
                                        kotlin.math.hypot(x - m.x, y - m.y) < maxOf(2f, 12f / pxPerMm())
                                    }
                                }
                                picked = links.getOrNull(near)
                                sel = if (picked == null) target?.id else null
                            }
                        }
                    }
                }) {
                    val u = 10 // drawing units per mm
                    val o = origin()
                    withTransform({ translate(o.x, o.y); scale(pxPerMm() / u, pxPerMm() / u, Offset.Zero) }) {
                        val kx = cab.width * u / 848f
                        val ky = cab.height * u / 931f
                        fun back(img: ImageBitmap, n: Int, from: Float, to: Float, squeeze: Float, hinge: Float) {
                            val kw = picW() * u / img.width
                            val kh = picH() * u / img.height
                            val x0 = n * cab.step * u - plate[0] * picW() * u
                            val sx = (img.width * from).toInt()
                            val sw = (img.width * to).toInt() - sx
                            val px = x0 + img.width * hinge * kw
                            withTransform({ scale(squeeze, 1f, Offset(px, 0f)) }) {
                                drawImage(img, IntOffset(sx, 0), IntSize(sw, img.height), IntOffset((x0 + sx * kw).toInt(), (-plate[1] * picH() * u).toInt()),
                                    IntSize((sw * kw).toInt(), (picH() * u).toInt()))
                            }
                        }
                        val hingeAt = 878f / 1536
                        repeat(cab.panels) { n ->
                            if (bench) back(art, n, 0f, 1f, 1f, 0f)
                            else {
                                back(art, n, 0f, hingeAt, 1f, 0f)
                                if (dr(n) > 0.5f) back(art, n, hingeAt, 1f, (dr(n) * 2 - 1), hingeAt)
                            }
                        }
                        val bad = cab.conflicts() + cab.outside()
                        fun picture(name: String, cx: Float, cy: Float, w: Float, h: Float, angle: Float) =
                            withTransform({ translate(cx * u, cy * u); rotate(angle, Offset.Zero) }) {
                                drawImage(pictures.getValue(name), dstOffset = IntOffset((-w * u / 2).toInt(), (-h * u / 2).toInt()), dstSize = IntSize((w * u).toInt(), (h * u).toInt()))
                            }
                        fun layer(k: Kind) = when (k) { Kind.DUCT -> 0; Kind.RAIL -> 1; Kind.NBAR, Kind.EBAR -> 2; Kind.THERMAL -> 4; Kind.AUX -> 6; Kind.GLAND -> 7; else -> 5 }
                        var opened = false
                        var wired = false
                        val control = setOf("A1", "A2", "13", "14", "21", "22", "33", "34", "41", "42", "95", "96", "97", "98")
                        fun wires() {
                            wired = true
                            if (!opened) { openJoints(cab, u); opened = true }
                            val links = cab.allWires()
                            val colors = cab.colors(links)
                            paths.forEachIndexed { n, found ->
                                if (n >= links.size) return@forEachIndexed
                                // without a duct route the connection is still shown, dashed
                                val p = found ?: listOfNotNull(cab.point(links[n].a, links[n].at), cab.point(links[n].b, links[n].bt))
                                if (p.size < 2) return@forEachIndexed
                                val door = dr(cab.panelOf(p.first().x))
                                if (!bench && door <= 0.01f) return@forEachIndexed
                                val hingeX = cab.width * 1.129f
                                val squeeze = door * 2 - 1
                                val swung = if (bench || door >= 0.999f) p else p.map {
                                    val left = cab.panelOf(it.x) * cab.step
                                    if (it.x - left > hingeX) P(left + hingeX + (it.x - left - hingeX) * maxOf(0f, squeeze), it.y) else it
                                }
                                val shape = rounded(swung, u)
                                val dash = if (found == null) PathEffect.dashPathEffect(floatArrayOf(40f, 40f)) else null
                                fun line(color: Color, wide: Float) = drawPath(shape, color, style = Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash))
                                val l = links[n]
                                val owners = listOf(l.a to l.at, l.b to l.bt).filter { it.second in control }.map { it.first }
                                val hidden = Path()
                                cab.items.filter { (it.kind.isDevice || it.kind == Kind.MCCB || it.kind.isAccessory) && it.id !in owners }.forEach {
                                    hidden.addRect(Rect(it.x * u * 1f, it.y * u * 1f, (it.x + it.w) * u * 1f, (it.y + it.h) * u * 1f))
                                }
                                clipPath(hidden, ClipOp.Difference) {
                                if (links[n] == picked) line(Color(0xFFFF9800), 48f)
                                if (result?.wireLabels?.get("w$n")?.isNotEmpty() == true) line(Color(0xAAFFEB3B), 40f)
                                val (edge, main, shine) = insulation(colors[n])
                                line(edge, 23f)
                                line(main, 18f)
                                line(shine, if (colors[n] == "pe") 8f else 4f)
                                }
                            }
                        }
                        cab.items.sortedBy { layer(it.kind) }.forEach { i ->
                            if (!opened && i.kind != Kind.DUCT) { openJoints(cab, u); opened = true }
                            val at = Offset(i.x * u * 1f, i.y * u * 1f)
                            val sz = Size(i.w * u * 1f, i.h * u * 1f)
                            val cx = i.x + i.w / 2f
                            val cy = i.y + i.h / 2f
                            val door = dr(cab.panelOf(cx))
                            val onDoor = (i.kind == Kind.DUCT || i.kind == Kind.RAIL) && cab.onDoor(cx)
                            if (onDoor && door <= 0.5f) return@forEach
                            drawContext.canvas.save()
                            if (onDoor) {
                                val hinge = (cab.panelOf(cx) * cab.step + cab.width * 1.129f) * u
                                drawContext.canvas.translate(hinge, 0f)
                                drawContext.canvas.scale(door * 2 - 1, 1f)
                                drawContext.canvas.translate(-hinge, 0f)
                            }
                            val angle = (if (i.vertical) 90f else 0f) + (if (i.flipped) 180f else 0f)
                            val art = when (i.kind) {
                                Kind.CONTACTOR -> "contactor"
                                Kind.AUX -> "aux"
                                Kind.THERMAL -> "thermal"
                                Kind.TERMINAL -> "term"
                                Kind.NBAR -> "nbar"
                                Kind.EBAR -> "ebar"
                                Kind.TIMER -> "timer2"
                                Kind.MOTOR -> "motor"
                                Kind.BLAMP -> "bxlamp"
                                Kind.BSS -> "bxss"
                                Kind.BSTART -> "bxstart"
                                Kind.BSTOP -> "bxstop"
                                else -> null
                            }
                            if (i.kind.isDoor) {
                                if (bench || door > 0.5f) withTransform({ scale(if (bench) 1f else door * 2 - 1, 1f, Offset((cab.panelOf(cx) * cab.step + cab.width * 1.129f) * u, 0f)) }) {
                                    val back = extra.getValue(if (i.kind == Kind.LAMP) "lampb" else "voltb")
                                    drawImage(back, dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()))
                                }
                            } else if (i.kind == Kind.MCCB || i.kind == Kind.RCD) {
                                val off = motion[i.id] ?: 0f
                                val base = if (i.kind == Kind.MCCB) "mccb" else "rcd"
                                val img = extra.getValue("${base}on")
                                val other = extra.getValue("${base}off")
                                drawImage(img, dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()))
                                // only the handle area fades to its other position
                                val q = if (i.kind == Kind.MCCB) floatArrayOf(0.43f, 0.29f, 0.19f, 0.32f) else floatArrayOf(0.54f, 0.42f, 0.46f, 0.35f)
                                drawImage(other, IntOffset((q[0] * other.width).toInt(), (q[1] * other.height).toInt()), IntSize((q[2] * other.width).toInt(), (q[3] * other.height).toInt()),
                                    IntOffset((at.x + q[0] * sz.width).toInt(), (at.y + q[1] * sz.height).toInt()), IntSize((q[2] * sz.width).toInt(), (q[3] * sz.height).toInt()), alpha = off)
                            } else if (i.kind == Kind.TERMINAL && i.tint > 0) {
                                val c = terminalColors[i.tint]
                                drawImage(pictures.getValue("term"), dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()),
                                    colorFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(0f, c.red, 0f, 0f, 0f, 0f, c.green, 0f, 0f, 0f, 0f, c.blue, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))))
                            } else when {
                                i.kind == Kind.RAIL || i.kind == Kind.DUCT -> withTransform({
                                    if (i.vertical) { translate(at.x + sz.width, at.y); rotate(90f, Offset.Zero) } else translate(at.x, at.y)
                                }) {
                                    val len = i.length * u
                                    val th = (if (i.vertical) i.w else i.h) * u
                                    if (i.kind == Kind.RAIL) strip(railImg, len, th, 190, 190, 186) else strip(ductImg, len, th, 100, 300, 78)
                                }
                                i.kind == Kind.GLAND -> {
                                    withTransform({ translate(cx * u, cy * u); rotate(cab.quarter(i) * 90f, Offset.Zero) }) {
                                        val joint = Offset(0f, 80f)
                                        drawLine(Color(0xFF1C1C1F), joint, Offset(0f, 600f), 240f, StrokeCap.Round)
                                        val names = cab.cores(i)
                                        names.forEachIndexed { k, name ->
                                            val x = (i.w * (k + 1f) / (names.size + 1) - i.w / 2f) * u
                                            val bare = Offset(x, (-i.h / 2f + 6) * u)
                                            val core = Path().apply { moveTo(joint.x, joint.y); cubicTo(joint.x, bare.y + 100f, bare.x, joint.y, bare.x, bare.y) }
                                            val shade = insulation(when (name) { "L", "L1" -> "brown"; "L2" -> "black"; "L3" -> "grey"; "N" -> "blue"; else -> "pe" })
                                            drawPath(core, shade.second, style = Stroke(38f, cap = StrokeCap.Round))
                                            if (name == "PE") drawPath(core, shade.third, style = Stroke(14f))
                                            drawLine(Color(0xFFC8702E), bare, Offset(x, -i.h / 2f * u), 18f)
                                        }
                                    }
                                }
                                i.kind == Kind.START || i.kind == Kind.STOP -> withTransform({
                                    val pr = if (lastTouch?.first == i.id) press else 0f
                                    scale(1f - 0.18f * pr, 1f - 0.18f * pr, Offset(at.x + sz.width / 2, at.y + sz.height / 2))
                                }) {
                                    drawImage(pictures.getValue(if (i.kind == Kind.START) "start" else "stop"),
                                        dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(sz.width.toInt(), sz.height.toInt()),
                                        colorFilter = if (lastTouch?.first == i.id && press > 0.3f) ColorFilter.tint(Color(0x55000000), BlendMode.Darken) else null)
                                }
                                art != null -> picture(art, cx, cy, i.kind.w * i.f, i.kind.h * i.f, angle)
                                else -> withTransform({
                                    translate(cx * u, cy * u)
                                    rotate(angle, Offset.Zero)
                                    translate(-i.kind.w * u / 2f, -i.kind.h * u / 2f)
                                }) { part(i.kind, motion[i.id] ?: 0f) }
                            }
                            if (i.kind == Kind.MOTOR && "${i.id}" in (result?.active ?: emptySet())) {
                                // spinning fan: blurred spokes turn while the motor runs
                                val hub = Offset(at.x + sz.width * 0.5f, at.y + sz.height * 0.636f)
                                for (k in 0 until 6) {
                                    val a = Math.toRadians((spin + k * 60.0))
                                    drawLine(Color(0x99081B4D), hub, hub + Offset((kotlin.math.cos(a) * sz.width * 0.23f).toFloat(), (kotlin.math.sin(a) * sz.width * 0.23f).toFloat()), 40f)
                                }
                            }
                            if (i.kind == Kind.TIMER) {
                                val ts = result?.timers?.get("${i.id}")
                                val minutes = cab.minutes(i.id)
                                val units = if (ts == null) 0f else if (ts.out) i.setting.toFloat() else ts.elapsed / (if (minutes) 60f else 1f)
                                fun p(fx: Float, fy: Float) = Offset(at.x + sz.width * fx, at.y + sz.height * fy)
                                // the time knob turns to the chosen number
                                val knob = p(0.683f, 0.422f)
                                val k = Math.toRadians(i.setting * 4.0)
                                drawLine(Color.White, knob, knob + Offset((kotlin.math.sin(k) * sz.width * 0.09f).toFloat(), (kotlin.math.cos(k) * sz.width * 0.09f).toFloat()), 12f, StrokeCap.Round)
                                // the printed hand is covered and a live one sweeps the 60-unit dial
                                val dial = p(0.36f, 0.626f)
                                drawLine(Color(0xFFF7F7F7), dial, p(0.286f, 0.592f), 24f, StrokeCap.Round)
                                val h = Math.toRadians(units / 60.0 * 360.0)
                                drawLine(Color(0xFFD50000), dial, dial + Offset((kotlin.math.sin(h) * sz.width * 0.12f).toFloat(), (-kotlin.math.cos(h) * sz.width * 0.12f).toFloat()), 10f, StrokeCap.Round)
                                drawCircle(Color(0xFF222222), 14f, dial)
                                val powered = ts != null && (ts.prevIn || ts.out)
                                drawCircle(Color(0xFF263238), sz.width * 0.05f, p(0.273f, 0.37f))
                                if (powered) drawCircle(Color(0x6600E676), sz.width * 0.09f, p(0.273f, 0.37f))
                                drawCircle(if (powered) Color(0xFF00E676) else Color(0xFF1B5E20), sz.width * 0.04f, p(0.273f, 0.37f))
                            }
                            lastTouch?.let { (tid, spot) ->
                                if (tid == i.id && press > 0.01f && (i.kind == Kind.BSS || i.kind == Kind.BSTART || i.kind == Kind.BSTOP)) {
                                    // the pressed button sinks into its box and returns when released
                                    val rr = sz.width * (if (i.kind == Kind.BSS) 0.045f else 0.075f)
                                    val ctr = Offset(at.x + sz.width * spot.x, at.y + sz.height * spot.y)
                                    val img = pictures.getValue(art ?: "bxss")
                                    drawCircle(Color(0xAA000000), rr * 1.08f, ctr)
                                    val sc = 1f - 0.16f * press
                                    drawImage(img, IntOffset(((ctr.x - at.x - rr) / sz.width * img.width).toInt(), ((ctr.y - at.y - rr) / sz.height * img.height).toInt()),
                                        IntSize((2 * rr / sz.width * img.width).toInt(), (2 * rr / sz.height * img.height).toInt()),
                                        IntOffset((ctr.x - rr * sc).toInt(), (ctr.y - rr * sc).toInt()), IntSize((2 * rr * sc).toInt(), (2 * rr * sc).toInt()))
                                }
                            }
                            val shift = motion[i.id] ?: 0f
                            val coil = if (i.kind == Kind.AUX) motion[i.host] ?: 0f else shift
                            if (i.kind == Kind.CONTACTOR || i.kind == Kind.AUX) withTransform({ translate(cx * u, cy * u); rotate(angle, Offset.Zero) }) {
                                val aux = i.kind == Kind.AUX
                                val left = ((if (aux) 0.306f else 0.389f) - 0.5f) * sz.width
                                val top = ((if (aux) 0.449f else 0.494f) - 0.5f) * sz.height
                                sunkBlock(Offset(left, top), Size((if (aux) 0.394f else 0.222f) * sz.width, (if (aux) 0.117f else 0.092f) * sz.height), coil)
                            }
                            if (i.id in bad && i.kind != Kind.DUCT) drawRect(Color(0x66E53935), at, sz)
                            if (i.id == sel) drawRect(Color(0xFFE67E00), at, sz, style = Stroke(20f))
                            drawContext.canvas.restore()
                        }
                        if (!wired) wires()
                        repeat(cab.panels) { n ->
                            val door = dr(n)
                            if (!bench && door <= 0.5f) {
                            // the closed door swings about its right-hand hinges and covers the inside
                            val kw = cab.width * u / (808f / 1230)
                            val kh = cab.height * u / (916f / 1280)
                            val x0 = n * cab.step * u - kw * 219f / 1230
                            withTransform({ scale(1 - door * 2, 1f, Offset(x0 + kw * 1130f / 1230, 0f)) }) {
                                drawImage(closed, dstOffset = IntOffset(x0.toInt(), (-kh * 156f / 1280).toInt()), dstSize = IntSize(kw.toInt(), kh.toInt()))
                            }
                            }
                        }
                        // lamps and meters: back view on the open door, face on the closed one
                        cab.items.filter { it.kind.isDoor }.forEach { i ->
                            val door = dr(cab.panelOf(i.x + i.w / 2f))
                            val on = "${i.id}" in (result?.coilsOn ?: emptySet())
                            val volts = if (on) "220.0" else if ("${i.id}" in (result?.burnt ?: emptySet())) "380.0" else "0.0"
                            if (!bench && door >= 0.5f) return@forEach
                            val left = cab.panelOf(i.x + i.w / 2f) * cab.step
                            // on the bench the face is shown above the part; on a door it is mirrored
                            val fx = if (bench) i.x.toFloat() else left + (1 - (i.x - left - cab.width * 1.19f) / (cab.width * 0.87f)) * cab.width - i.w
                            val fy = if (bench) i.y - i.h - 15f else i.y.toFloat()
                            val swing = if (bench) 1f else 1 - door * 2
                            val hx = left + cab.width * 1.05f
                            val at = Offset((if (bench) fx else hx + (fx - hx) * swing) * u, fy * u)
                            val w = i.w * u * swing
                            val h = i.h * u * 1f
                            val shade = lampColors[i.tint % lampColors.size]
                            if (i.kind == Kind.LAMP && on) drawCircle(shade.copy(alpha = 0.6f), w * 0.8f, at + Offset(w / 2, h / 2))
                            drawImage(extra.getValue(if (i.kind == Kind.LAMP) "lampf" else "voltf"), dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(w.toInt(), h.toInt()),
                                colorFilter = if (i.kind == Kind.LAMP && i.tint > 0) recolor(shade) else null)
                            if (i.kind == Kind.VOLT) {
                                drawRect(Color.Black, at + Offset(w * 0.16f, h * 0.28f), Size(w * 0.64f, h * 0.33f))
                                val paint = android.graphics.Paint().apply {
                                    color = android.graphics.Color.RED
                                    textAlign = android.graphics.Paint.Align.CENTER
                                    textSize = minOf(h * 0.15f, w * 0.16f)
                                    typeface = android.graphics.Typeface.MONOSPACE
                                    isFakeBoldText = true
                                }
                                drawContext.canvas.nativeCanvas.drawText(volts, at.x + w * 0.48f, at.y + h * 0.52f, paint)
                            }
                        }
                        if (live) cab.items.forEach { i ->
                            if (!bench && dr(cab.panelOf(i.x + i.w / 2f)) < 0.95f) return@forEach
                            val lit = when (i.kind) {
                                Kind.CONTACTOR -> "${i.id}c" in (result?.coilsOn ?: emptySet())
                                Kind.MCB1, Kind.MCB3, Kind.MCCB, Kind.RCD -> "${i.id}" !in latched
                                Kind.THERMAL -> "${i.id}" !in latched
                                else -> return@forEach
                            }
                            val color = if (lit) Color(0xFF00E676) else Color(0xFFFF1744)
                            val p = Offset((i.x + i.w * 0.5f) * u, (i.y + i.h * (if (i.kind == Kind.CONTACTOR) 0.54f else 0.38f)) * u)
                            drawCircle(color.copy(alpha = 0.3f), 55f, p)
                            drawCircle(color, 18f, p)
                        }
                        cab.items.filter { it.kind == Kind.BLAMP }.forEach { i ->
                            val tones = listOf(Color(0xFFFF1744), Color(0xFFFFC400), Color(0xFF00E676))
                            for (k in 0..2) if (live && "${i.id}l${k + 1}" in (result?.coilsOn ?: emptySet())) {
                                val p = Offset((i.x + i.w * (0.23f + 0.273f * k)) * u, (i.y + i.h * 0.5f) * u)
                                drawCircle(tones[k].copy(alpha = 0.35f), i.w * 0.17f * u, p)
                                drawCircle(tones[k].copy(alpha = 0.85f), i.w * 0.1f * u, p)
                            }
                        }
                        probeAt?.let { tip ->
                            // lit only when the tip touches a screw that carries voltage
                            val near = cab.items.flatMap { i -> cab.names(i).map { i.id to it } }
                                .mapNotNull { k -> cab.point(k.first, k.second)?.let { k to kotlin.math.hypot(it.x - tip.x, it.y - tip.y) } }
                                .filter { it.second < 7f }.minByOrNull { it.second }?.first
                            val links = cab.allWires()
                            val hot = near != null && links.indices.any { n ->
                                val l = links[n]
                                ((l.a == near.first && l.at == near.second) || (l.b == near.first && l.bt == near.second)) && result?.wireLabels?.get("w$n")?.isNotEmpty() == true
                            }
                            withTransform({ translate(tip.x * u, tip.y * u) }) {
                                val k = 110f * u / 1050f
                                drawImage(pictures.getValue("tester"), dstOffset = IntOffset((-17 * k).toInt(), (-17 * k).toInt()), dstSize = IntSize((700 * k).toInt(), (1050 * k).toInt()))
                                // the neon glows only while the tip touches a live screw
                                if (hot) {
                                    drawCircle(Color(0x66FF6D00), 150f, Offset(380 * k, 564 * k))
                                    drawRoundRect(Color(0xFFFF9100), Offset(361 * k, 535 * k), Size(38 * k, 58 * k), CornerRadius(30f))
                                }
                            }
                        }
                        touch?.let { (id, spot) ->
                            cab.item(id)?.let { i ->
                                val p = Offset((i.x + spot.x * i.w) * u, (i.y + spot.y * i.h) * u)
                                val radius = (if (i.kind == Kind.START || i.kind == Kind.STOP) i.w * 0.36f else 5f) * u
                                drawCircle(Color(0x73000000), radius, p)
                                drawCircle(Color(0xCC000000), radius, p, style = Stroke(12f))
                            }
                        }
                        if (wireFrom != null) cab.items.forEach { i ->
                            if (bench || dr(cab.panelOf(i.x + i.w / 2f)) > 0.95f) cab.names(i).forEach { name ->
                                cab.point(i.id, name)?.let { drawCircle(if (wireFrom == i.id to name) Color(0xFFE67E00) else Color(0x8800C853), 25f, Offset(it.x * u, it.y * u)) }
                            }
                        }
                    }
                }
                if (!bench) repeat(cab.panels) { n ->
                    val below = origin() + Offset((n * cab.step + cab.width / 2f) * pxPerMm(), cab.height * 1.13f * pxPerMm())
                    FilledTonalIconButton(
                        { haptic.performHapticFeedback(HapticFeedbackType.LongPress); closedDoors = if (n in closedDoors) closedDoors - n else closedDoors + n; sel = null; wireFrom = null; picked = null },
                        Modifier.absoluteOffset { IntOffset((below.x - 22.dp.toPx()).roundToInt(), below.y.roundToInt()) }.size(44.dp),
                    ) { Icon(if (n in closedDoors) Icons.Filled.DoorFront else Icons.Filled.MeetingRoom, "درب تابلو ${n + 1}") }
                }
                val item = cab.item(sel)
                if (item != null && view.width > 0 && !live) {
                    val under = origin() + Offset(item.x.toFloat(), (item.y + item.h).toFloat()) * pxPerMm()
                    Surface(
                        Modifier.absoluteOffset {
                            IntOffset(under.x.roundToInt().coerceIn(0, view.width / 3), under.y.roundToInt().coerceIn(0, maxOf(0, view.height - 130)))
                        },
                        shadowElevation = 4.dp,
                    ) {
                        Row {
                            if (item.kind.isDevice || item.kind == Kind.MCCB || item.kind == Kind.GLAND || item.kind == Kind.RAIL || item.kind == Kind.DUCT)
                                TextButton({ cab = cab.rotate(item.id) }) { Text("چرخش") }
                            TextButton({ editing = true }) { Text("ویرایش") }
                            TextButton({ cab = cab.remove(item.id); sel = null }) { Text("حذف") }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(live) {
        if (!started) { started = true; return@LaunchedEffect }
        if (live) coach("شبیه‌سازی روشنه. شستی‌ها رو نگه دار و ببین چی می‌شه.", "خب، بریم مدار رو تست کنیم. اول استارت رو امتحان کن.")
        else { prevOn = emptySet(); coach("شبیه‌سازی رو متوقف کردی؛ برق همه‌جا قطع شد.", "باشه، برق رو قطع کردم. می‌تونی سیم‌ها رو اصلاح کنی.") }
    }
    LaunchedEffect(result) {
        val r = result ?: return@LaunchedEffect
        val on = r.coilsOn
        val pulled = (on - prevOn).filter { it.endsWith("c") }
        val dropped = (prevOn - on).filter { it.endsWith("c") }
        if (pulled.isNotEmpty()) coach("آفرین، بوبین برق گرفت و کنتاکتور وصل شد.", "کنتاکتور وصل شد؛ یعنی مسیر فرمان درست بسته شده.")
        else if (dropped.isNotEmpty()) coach("کنتاکتور رها شد؛ برق بوبین قطع شده.", "بوبین بی‌برق شد و کنتاکتور افتاد. ببین چی باعثش شد.")
        r.faults.map { it.message }.firstOrNull { it !in spokenFaults }?.let {
            spokenFaults = spokenFaults + it
            coach("یه مورد دیدم: $it. حواست بهش باشه.", "موتور شبیه‌سازی یه خطا گزارش می‌کنه: $it.")
        }
        prevOn = on
    }
    LaunchedEffect(level) { if (level > 0 && lesson != null) speak(cab.hint(lesson, level)) }
    LaunchedEffect(guide) { if (guide && lesson != null) speak("سلام، به این پروژه خوش اومدی. ${lesson.problem} هدفمون اینه که ${lesson.goal} رو یاد بگیریم. وقتی آماده شدی، سیم‌کشی رو شروع کن و آخرش ارزیابی رو بزن.") }
    if (level > 0 && lesson != null) AlertDialog(
        onDismissRequest = { level = 0 },
        confirmButton = { TextButton({ level = 0 }) { Text("خودم پیدا می‌کنم") } },
        // the teacher also says it aloud
        dismissButton = { if (level < 3) TextButton({ level++; prefs.edit().putInt("hint_${lesson.name}", maxOf(level, prefs.getInt("hint_${lesson.name}", 0))).apply() }) { Text("راهنمایی بیشتر") } },
        title = { Text("استاد: راهنمایی $level از ۳") },
        text = { Text(cab.hint(lesson, level)) },
    )
    if (guide && lesson != null) {
        var solution by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { guide = false },
            confirmButton = { TextButton({ guide = false }) { Text("شروع کار") } },
            dismissButton = { TextButton({ solution = !solution }) { Text(if (solution) "پنهان کردن راه‌حل" else "نمایش راه‌حل") } },
            title = { Text(lesson.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("مسئله: ${lesson.problem}")
                    Text("هدف: ${lesson.goal}")
                    Text("قطعات: ${lesson.parts}")
                    Text("برای سیم‌کشی دو ترمینال را پشت سر هم لمس کنید، سپس «ارزیابی» را بزنید.")
                    if (solution) Text(lesson.steps, fontWeight = FontWeight.Bold)
                }
            },
        )
    }
    report?.let { checks ->
        val passed = checks.count { it.passed }
        AlertDialog(
            onDismissRequest = { report = null },
            confirmButton = { TextButton({ report = null }) { Text("ادامه") } },
            dismissButton = {
                Row {
                    TextButton({
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, prefs.getString("report_${lesson!!.name}", ""))
                        context.startActivity(android.content.Intent.createChooser(send, "ارسال گزارش"))
                    }) { Text("ارسال گزارش") }
                    TextButton({
                        prefs.edit().remove("hint_${lesson!!.name}").remove("wrong_${lesson.name}").apply()
                        cab = lesson.start(); report = null
                    }) { Text("شروع دوباره") }
                }
            },
            title = { Text("گزارش عملکرد: $passed از ${checks.size}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    checks.forEach { Text((if (it.passed) "✅ " else "❌ ") + it.title) }
                    Text(prefs.getString("report_${lesson!!.name}", "").orEmpty(), fontWeight = FontWeight.Bold)
                }
            },
        )
    }
    menu?.let { k ->
        AlertDialog(
            onDismissRequest = { menu = null },
            confirmButton = { TextButton({ menu = null }) { Text("بستن") } },
            title = { Text("تابلوی ${k + 1}") },
            text = {
                Column {
                    TextButton({ cab = cab.movePanel(k, -1); menu = null }) { Text("جابه‌جایی به چپ") }
                    TextButton({ cab = cab.movePanel(k, 1); menu = null }) { Text("جابه‌جایی به راست") }
                    TextButton({ cab = cab.removePanel(k); sel = null; menu = null }) { Text("حذف این تابلو و قطعاتش") }
                }
            },
        )
    }
    val target = cab.item(sel)
    if (editing && target != null) AlertDialog(
        onDismissRequest = { editing = false },
        confirmButton = { TextButton({ editing = false }) { Text("تأیید") } },
        title = { Text("ویرایش ${target.kind.title}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                fun change(f: (Item) -> Item) { cab = cab.copy(items = cab.items.map { if (it.id == target.id) f(it) else it }) }
                when (target.kind) {
                    Kind.TIMER -> {
                        Text("زمان: ${target.setting}" + if (cab.minutes(target.id)) " دقیقه" else " ثانیه")
                        Slider(target.setting.toFloat(), { v -> change { it.copy(setting = v.roundToInt()) } }, valueRange = 1f..60f)
                        Text("برای دقیقه، پایهٔ SEL را به PH وصل کنید.", fontSize = 12.sp)
                    }
                    Kind.TERMINAL, Kind.LAMP -> {
                        Text("رنگ را انتخاب کنید")
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            (if (target.kind == Kind.LAMP) lampColors else terminalColors).forEachIndexed { n, color ->
                                Box(Modifier.padding(4.dp).size(40.dp).background(color, androidx.compose.foundation.shape.CircleShape).clickable { change { it.copy(tint = n) } })
                            }
                        }
                    }
                    Kind.GLAND -> Row {
                        TextButton({ cab = cab.cable(target.id, 3) }) { Text("کابل سه‌فاز") }
                        TextButton({ cab = cab.cable(target.id, 1) }) { Text("کابل تکفاز") }
                    }
                    Kind.RAIL, Kind.DUCT -> Row {
                        TextButton({ cab = cab.resize(target.id, 25) }) { Text("بلندتر") }
                        TextButton({ cab = cab.resize(target.id, -25) }) { Text("کوتاه‌تر") }
                    }
                    else -> Text("برای این قطعه تنظیم دیگری لازم نیست.")
                }
                if (target.dead) TextButton({ change { it.copy(dead = false) } }) { Text("تعویض قطعهٔ معیوب") }
                TextButton({ cab = cab.cut(target.id) }) { Text("قطع سیم‌های این قطعه") }
            }
        },
    )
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
                TextButton({ speak("سلام. من استاد تو هستم. بیا مدار رو با هم بسازیم.") }) { Text("تست صدای استاد") }
                TextButton({ Toast.makeText(context, teacher.info(), Toast.LENGTH_LONG).show() }) { Text("وضعیت صدا") }
                Text("ابعاد قطعات تقریبی و آموزشی است.", fontSize = 12.sp)
            }
        },
    )
}

/** One continuous wire with a small bend radius at every corner. */
private fun rounded(p: List<P>, u: Int) = Path().apply {
    moveTo(p[0].x * u, p[0].y * u)
    for (n in 1 until p.size - 1) {
        val c = p[n]
        fun toward(o: P): P {
            val len = kotlin.math.hypot(o.x - c.x, o.y - c.y)
            val k = if (len == 0f) 0f else minOf(5f, len / 2) / len
            return P(c.x + (o.x - c.x) * k, c.y + (o.y - c.y) * k)
        }
        val a = toward(p[n - 1])
        val b = toward(p[n + 1])
        lineTo(a.x * u, a.y * u)
        quadraticBezierTo(c.x * u, c.y * u, b.x * u, b.y * u)
    }
    lineTo(p.last().x * u, p.last().y * u)
}

/** Edge, body and highlight (or stripe) colours, matched to the supplied wire photo. */
private fun insulation(name: String): Triple<Color, Color, Color> = when (name) {
    "brown" -> Triple(Color(0xFF4A260F), Color(0xFF91501E), Color(0xFFB9773F))
    "black" -> Triple(Color(0xFF000000), Color(0xFF2B2B2F), Color(0xFF606066))
    "grey" -> Triple(Color(0xFF5E6166), Color(0xFFA5A8AC), Color(0xFFD6D8DB))
    "blue" -> Triple(Color(0xFF083A80), Color(0xFF1469E1), Color(0xFF5A9CF5))
    "pe" -> Triple(Color(0xFF1B5A1E), Color(0xFFFAD700), Color(0xFF1E9632))
    else -> Triple(Color(0xFF8A0009), Color(0xFFE60A14), Color(0xFFFF5A60))
}

/** Moves one lever of a breaker picture by [dy] (fraction of the height). */
private fun DrawScope.lever(img: ImageBitmap, w: Int, h: Int, x: Float, y: Float, lw: Float, lh: Float, dy: Float, label: String?) {
    if (dy == 0f && label == null) return
    val at = Offset(x * w, y * h)
    val size = Size(lw * w, lh * h)
    drawRect(Color(0xFF3A4046), at, size)
    drawImage(img, IntOffset((x * img.width).toInt(), (y * img.height).toInt()), IntSize((lw * img.width).toInt(), (lh * img.height).toInt()),
        IntOffset(at.x.toInt(), (at.y + dy * h).toInt()), IntSize(size.width.toInt(), size.height.toInt()))
    if (label == null) return
    val top = at.y + dy * h + size.height * 0.18f
    drawRect(Color(0xFF1565D8), Offset(at.x + size.width * 0.08f, top), Size(size.width * 0.84f, size.height * 0.36f))
    val paint = android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE
        textAlign = android.graphics.Paint.Align.CENTER
        textSize = size.height * 0.3f
        isFakeBoldText = true
    }
    drawContext.canvas.nativeCanvas.drawText(label, at.x + size.width / 2, top + size.height * 0.29f, paint)
}

/** The blue armature indicator: pushed into the housing it looks smaller, darker and shadowed. */
private fun DrawScope.sunkBlock(at: Offset, size: Size, depth: Float) {
    drawRect(Color(0xFF0B0D10), at, size)
    val inset = Offset(size.width * 0.12f * depth, size.height * 0.18f * depth)
    val face = Size(size.width - 2 * inset.x, size.height - 2 * inset.y)
    drawRect(lerp(Color(0xFF2461C4), Color(0xFF0F2C5E), depth), at + inset, face)
    drawRect(lerp(Color(0xFF8DB4F2), Color(0xFF1B3D78), depth), at + inset, Size(face.width, face.height * 0.14f))
}

/** Terminal block colours: original green, grey, blue (neutral), yellow, beige, red. */
private val terminalColors = listOf(Color.Green, Color(0xFFB0B4B8), Color(0xFF2979FF), Color(0xFFFFD600), Color(0xFFE0C9A6), Color(0xFFE53935))

/** Signal lamps: red (original), green, yellow, blue, white. */
private val lampColors = listOf(Color(0xFFFF1744), Color(0xFF00E676), Color(0xFFFFD600), Color(0xFF2979FF), Color(0xFFF5F5F5))

private fun recolor(c: Color) = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(c.red, 0f, 0f, 0f, 0f, c.green, 0f, 0f, 0f, 0f, c.blue, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))

private fun thumbnail(k: Kind) = when (k) {
    Kind.RAIL -> "cab_rail"; Kind.DUCT -> "cab_duct"; Kind.MCB1 -> "pic_mcb1"; Kind.MCB3 -> "pic_mcb3"; Kind.RCD -> "cab_rcdon"
    Kind.MCCB -> "cab_mccbon"; Kind.THERMAL -> "cab_thermal"; Kind.CONTACTOR -> "cab_contactor"; Kind.AUX -> "cab_aux"; Kind.TIMER -> "cab_timer2"; Kind.MOTOR -> "motor_3ph"; Kind.PROBE -> "cab_tester"; Kind.BLAMP -> "cab_bxlamp"; Kind.BSS -> "cab_bxss"; Kind.BSTART -> "cab_bxstart"; Kind.BSTOP -> "cab_bxstop"
    Kind.START -> "pic_pb_start"; Kind.STOP -> "pic_pb_stop"; Kind.LAMP -> "cab_lampf"; Kind.VOLT -> "cab_voltf"; Kind.TERMINAL -> "cab_term"
    Kind.NBAR -> "cab_nbar"; Kind.EBAR -> "cab_ebar"; Kind.GLAND -> "cab_cable3"
}

/** Component art from the animated view, fitted to the footprint (drawing units = 0.1 mm). */
private fun DrawScope.part(kind: Kind, off: Float) {
    val w = kind.w * 10
    val h = kind.h * 10
    val key = when (kind) {
        Kind.MCB1 -> "mcb1"
        Kind.MCB3 -> "mcb3"
                Kind.TIMER -> "timer"
        else -> null
    }
    val img = key?.let { RealisticAssets.pic(it) }
    if (img != null) {
        drawImage(img, dstSize = IntSize(w, h))
        // the real blue levers of the picture move: up = on, down = off
        if (kind == Kind.MCB1) lever(img, w, h, 36f / 233, 266f / 640, 160f / 233, 182f / 640, off * 48f / 640, null)
        if (kind == Kind.MCB3) for (x in listOf(22f, 147f, 262f))
            lever(img, w, h, x / 384, 213f / 400, 86f / 384, 86f / 400, (off - 1) * 42f / 400, if (off < 0.5f) "I-ON" else null)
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
