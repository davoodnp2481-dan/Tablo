package com.industrial.simulator.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import com.industrial.simulator.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.industrial.simulator.model.DesignMode
import com.industrial.simulator.project.Recent

@Composable
fun StartScreen(
    recents: List<Recent>,
    onNew: (String, DesignMode) -> Unit,
    onOpen: () -> Unit,
    onOpenRecent: (Recent) -> Unit,
    onSample: (com.industrial.simulator.model.Project) -> Unit,
) {
    var showNew by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showSamples by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
    CircuitBackground(Modifier.fillMaxSize())
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(36.dp))
        Image(painterResource(R.drawable.logo), null, Modifier.size(120.dp))
        Spacer(Modifier.height(18.dp))
        Text(AppInfo.NAME, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Text("طراحی و شبیه‌سازی مدارهای برق صنعتی", color = Color(0xFFB4C3DA), fontSize = 15.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(30.dp))
        Button(
            onClick = { showNew = true },
            modifier = Modifier.fillMaxWidth().height(56.dp).shadow(14.dp, CircleShape, ambientColor = Amber, spotColor = Amber),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color(0xFF1B1B1B)),
        ) {
            Icon(Icons.Filled.Add, null); Spacer(Modifier.width(10.dp)); Text("پروژه جدید", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(14.dp))
        PillButton(onOpen, Icons.Filled.FolderOpen, "باز کردن پروژه", Color(0xFF4FA8E8))
        Spacer(Modifier.height(14.dp))
        PillButton({ showSamples = true }, Icons.Filled.Description, "پروژه‌های نمونه", Color(0xFF9FB4D6))
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().clickable { showAbout = true }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Color(0x55FFFFFF)))))
            Icon(Icons.Filled.Info, null, tint = Color.White, modifier = Modifier.padding(start = 14.dp).size(22.dp))
            Text("درباره برنامه", color = Color(0xFFD5E0F2), fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp, end = 14.dp))
            Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(Color(0x55FFFFFF), Color.Transparent))))
        }
        Spacer(Modifier.height(16.dp))
        if (recents.isNotEmpty()) {
            Text("پروژه‌های اخیر", color = Color(0xFFB0BEC5), modifier = Modifier.align(Alignment.Start))
            Spacer(Modifier.height(6.dp))
            recents.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .background(Color(0x22FFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .clickable { onOpenRecent(r) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Description, null, tint = Amber)
                    Spacer(Modifier.width(10.dp))
                    Text(r.name, color = Color.White)
                }
            }
        }
    }
    Text(AppInfo.COPYRIGHT, color = Color(0xFF8DA2C4), fontSize = 12.sp,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
    }

    if (showNew) NewProjectDialog({ showNew = false }) { n, m -> showNew = false; onNew(n, m) }
    if (showAbout) AboutDialog { showAbout = false }
    if (showSamples) SampleDialog({ showSamples = false }) { showSamples = false; onSample(it) }
}

@Composable
fun NewProjectDialog(onDismiss: () -> Unit, onCreate: (String, DesignMode) -> Unit) {
    var name by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(DesignMode.STANDARD) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("پروژه جدید") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("نام پروژه") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(mode == DesignMode.STANDARD, { mode = DesignMode.STANDARD }); Text("Standard / IEC")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(mode == DesignMode.REALISTIC, { mode = DesignMode.REALISTIC }); Text("انیمیشنی")
                }
            }
        },
        confirmButton = { TextButton({ onCreate(name, mode) }) { Text("ایجاد") } },
        dismissButton = { TextButton(onDismiss) { Text("انصراف") } },
    )
}

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    var legal by remember { mutableStateOf(false) }
    if (legal) {
        AlertDialog(
            onDismissRequest = { legal = false },
            title = { Text("حریم خصوصی و شرایط استفاده", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("حریم خصوصی", fontWeight = FontWeight.Bold)
                    Text(AppInfo.PRIVACY, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("شرایط استفاده", fontWeight = FontWeight.Bold)
                    Text(AppInfo.TERMS, fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton({ legal = false }) { Text("بستن") } },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(AppInfo.NAME, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("نسخه ${AppInfo.VERSION}", textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text("طراحی و شبیه‌سازی مدارهای برق صنعتی", textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                Text("توسعه‌دهنده: ${AppInfo.DEVELOPER}", textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text("ایمیل: ${AppInfo.EMAIL}", textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                TextButton({ legal = true }) { Text("حریم خصوصی و شرایط استفاده") }
                Text(AppInfo.COPYRIGHT, textAlign = TextAlign.Center)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("بستن") } },
    )
}

@Composable
private fun PillButton(onClick: () -> Unit, icon: ImageVector, label: String, border: Color) {
    OutlinedButton(
        onClick, Modifier.fillMaxWidth().height(56.dp), shape = CircleShape,
        border = BorderStroke(1.5.dp, border),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0x44051030), contentColor = Color.White),
    ) {
        Icon(icon, null); Spacer(Modifier.width(10.dp)); Text(label, fontSize = 16.sp)
    }
}
