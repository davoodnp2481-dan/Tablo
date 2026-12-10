package com.industrial.simulator.cabinet

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
    val prefs = LocalContext.current.getSharedPreferences("cabinet", Context.MODE_PRIVATE)
    var cab by remember {
        mutableStateOf(runCatching { Json.decodeFromString<Cabinet>(prefs.getString("c", "")!!) }.getOrDefault(Cabinet()))
    }
    var sel by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(cab) { prefs.edit().putString("c", Json.encodeToString(cab)).apply() }
    val measurer = rememberTextMeasurer()
    val outside = cab.outside()
    val conflicts = cab.conflicts()

    Column(Modifier.fillMaxSize().background(Color(0xFFF2F5F8)).verticalScroll(rememberScrollState()).padding(12.dp)) {
        TextButton(onBack) { Text("بازگشت") }
        Text("اشغال: ${cab.occupancy()}٪ ، تداخل/فاصلهٔ کم: ${conflicts.size} ، خارج از محفظه: ${outside.size}")
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Kind.values().forEach { k ->
                OutlinedButton({ cab = cab.add(k); sel = cab.items.last().id }, Modifier.padding(end = 6.dp)) { Text(k.title) }
            }
        }
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(cab.width.toFloat() / cab.height).background(Color(0xFFCFD8DC))
                .pointerInput(Unit) {
                    detectTapGestures { p ->
                        val s = size.width.toFloat() / cab.width
                        sel = cab.items.lastOrNull { p.x / s >= it.x && p.x / s <= it.x + it.w && p.y / s >= it.y && p.y / s <= it.y + it.h }?.id
                    }
                }
                .pointerInput(Unit) {
                    var x = 0f
                    var y = 0f
                    detectDragGestures(onDragStart = {
                        cab.items.firstOrNull { it.id == sel }?.let { i -> x = i.x.toFloat(); y = i.y.toFloat() }
                    }) { change, d ->
                        val id = sel ?: return@detectDragGestures
                        change.consume()
                        val s = size.width.toFloat() / cab.width
                        x += d.x / s
                        y += d.y / s
                        cab = cab.change(id) { it.copy(x = (x / 5).roundToInt() * 5, y = (y / 5).roundToInt() * 5) }
                    }
                }
        ) {
            val s = size.width / cab.width
            // rails first so devices are drawn on top of them
            cab.items.sortedBy { if (it.kind == Kind.RAIL) 0 else 1 }.forEach { i ->
                val at = Offset(i.x * s, i.y * s)
                val box = Size(i.w * s, i.h * s)
                val fill = when {
                    i.id in outside || i.id in conflicts -> Color(0xFFE57373)
                    i.kind == Kind.RAIL -> Color(0xFF90A4AE)
                    i.kind == Kind.DUCT -> Color(0xFFB0BEC5)
                    else -> Color.White
                }
                drawRect(fill, at, box)
                drawRect(if (i.id == sel) Color(0xFFE67E00) else Color(0xFF455A64), at, box, style = Stroke(if (i.id == sel) 6f else 2f))
                if (i.kind.isDevice && i.w >= 40 && at.x >= 0 && at.y >= 0 && at.x < size.width - 20 && at.y < size.height - 20) drawText(measurer, i.kind.title, at + Offset(2f, 2f), TextStyle(fontSize = 8.sp))
            }
        }
        Text("قطعه را لمس کنید، سپس بکشید.")
        val item = cab.items.firstOrNull { it.id == sel }
        if (item != null) Row {
            TextButton({ cab = cab.change(item.id) { it.copy(vertical = !it.vertical) } }) { Text("چرخش") }
            if (!item.kind.isDevice) {
                TextButton({ cab = cab.change(item.id) { it.copy(length = it.length + 25) } }) { Text("بلندتر") }
                TextButton({ cab = cab.change(item.id) { it.copy(length = maxOf(50, it.length - 25)) } }) { Text("کوتاه‌تر") }
            }
            TextButton({ cab = cab.copy(items = cab.items.filter { it.id != item.id }); sel = null }) { Text("حذف") }
        }
        Stepper("عرض محفظه", cab.width, 50, 200..1200) { cab = cab.copy(width = it) }
        Stepper("ارتفاع محفظه", cab.height, 50, 200..2000) { cab = cab.copy(height = it) }
        Stepper("حداقل فاصلهٔ قطعات", cab.deviceGap, 1, 0..50) { cab = cab.copy(deviceGap = it) }
        Stepper("حداقل فاصله تا داکت", cab.ductGap, 5, 0..100) { cab = cab.copy(ductGap = it) }
        Text("ابعاد قطعات تقریبی و آموزشی است؛ در طراحی واقعی از کاتالوگ سازنده استفاده کنید.", fontSize = 12.sp)
    }
}

@Composable
private fun Stepper(label: String, value: Int, step: Int, range: IntRange, set: (Int) -> Unit) {
    Row {
        Text("$label: $value mm", Modifier.weight(1f).padding(top = 12.dp))
        TextButton({ set((value - step).coerceIn(range)) }) { Text("−") }
        TextButton({ set((value + step).coerceIn(range)) }) { Text("+") }
    }
}
