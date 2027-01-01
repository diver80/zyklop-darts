package dartkamera.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dartkamera.*

@Composable
fun StatsScreen(c: Controller, onExportJson: () -> Unit, onExportCsv: () -> Unit, onImportJson: (Boolean) -> Unit, onExportLog: () -> Unit, onGithubIssue: () -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    c.statsVersion
    val profiles = c.store.profiles.toList()
    var tab by remember { mutableIntStateOf(0) }
    var selectedId by remember(profiles.size) { mutableStateOf(profiles.firstOrNull()?.id) }
    if (selectedId != null && profiles.none { it.id == selectedId }) selectedId = profiles.firstOrNull()?.id
    var period by remember { mutableStateOf(StatsPeriod.WEEK) }
    var startFilter by remember { mutableStateOf<Int?>(null) }
    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<Profile?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<Profile?>(null) }
    var deleteWithStats by remember { mutableStateOf(false) }
    var replaceAll by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxHeight().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(c.t("Statistik & Profile", "Stats & Profiles"), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                TextButton(close) { Text(c.t("Fertig", "Done"), color = ui.accent, fontWeight = FontWeight.SemiBold) }
            }
            Segmented(listOf(c.t("Charts", "Charts"), c.t("Profile & Daten", "Profiles & Data")), tab, Modifier.fillMaxWidth()) { tab = it }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
                if (tab == 0) {
                    if (profiles.isEmpty()) {
                        Group({
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(c.t("Noch keine Spielerprofile", "No player profiles yet"), fontWeight = FontWeight.SemiBold)
                                Text(c.t("Lege unter „Profile & Daten“ ein Profil an, um deine Entwicklung pro Spiel, Woche und Monat zu verfolgen.", "Create a profile under “Profiles & Data” to track your performance by game, week, and month."), color = ui.dim, fontSize = 14.sp)
                            }
                        })
                    } else {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                            for (p in profiles) {
                                val active = p.id == selectedId
                                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(if (active) ui.accent else ui.card).clickable { selectedId = p.id }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    Text(p.name, color = if (active) ui.onAccent else ui.ink, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                        }
                        val periods = listOf(StatsPeriod.GAME to c.t("Spiel", "Game"), StatsPeriod.WEEK to c.t("Woche", "Week"), StatsPeriod.MONTH to c.t("Monat", "Month"))
                        Segmented(periods.map { it.second }, periods.indexOfFirst { it.first == period }, Modifier.fillMaxWidth()) { period = periods[it].first }
                        val modes = listOf<Pair<Int?, String>>(null to c.t("Alle", "All"), 301 to "301", 501 to "501", 701 to "701")
                        Segmented(modes.map { it.second }, modes.indexOfFirst { it.first == startFilter }, Modifier.fillMaxWidth()) { startFilter = modes[it].first }

                        val summary = selectedId?.let { c.store.summarize(it, period, startFilter) }
                        if (summary != null && summary.legs > 0) {
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ui.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(c.t("3-Dart-Average (${periods.first { it.first == period }.second})", "3-Dart Average (${periods.first { it.first == period }.second})"), color = ui.dim, fontSize = 13.sp)
                                AvgLineChart(summary.series, Modifier.fillMaxWidth().height(190.dp))
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                                StatCard(c.t("3-Dart Ø", "3-Dart Avg"), "%.1f".format(summary.avg), Modifier.weight(1f), ui.accent)
                                StatCard("First-9 Ø", "%.1f".format(summary.first9), Modifier.weight(1f))
                                StatCard(c.t("Bestes Leg", "Best leg"), "%.1f".format(summary.bestLegAvg), Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                                StatCard(c.t("Höchste Aufn.", "Best visit"), "${summary.highestVisit}", Modifier.weight(1f))
                                StatCard("Checkout", if (summary.highestCheckout > 0) "${summary.highestCheckout}" else "–", Modifier.weight(1f))
                                StatCard("Legs", "${summary.wins}/${summary.legs}", Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                                StatCard("100+ / 140+ / 180", "${summary.tons100} / ${summary.tons140} / ${summary.tons180}", Modifier.weight(1.4f))
                                StatCard("Matches", "${summary.matchWins}/${summary.matches}", Modifier.weight(1f))
                            }
                        } else {
                            Group({
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(c.t("Noch keine abgeschlossenen Legs", "No completed legs yet"), fontWeight = FontWeight.SemiBold)
                                    Text(c.t("Sobald dieses Profil ein Leg abschließt, erscheinen hier der Verlauf und alle Kennzahlen.", "Once this profile finishes a leg, the chart and stats appear here."), color = ui.dim, fontSize = 14.sp)
                                }
                            })
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Caption(c.t("Neues Spielerprofil", "New player profile"))
                        Group({
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    FieldItem(newName, c.t("Name eingeben", "Enter name"), { newName = it.replace("\n", "").take(20) }, null, "")
                                }
                                TextButton({ if (c.addProfile(newName) != null) newName = "" }, enabled = newName.trim().isNotEmpty()) {
                                    Text(c.t("Anlegen", "Create"), color = ui.accent, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        })
                    }
                    if (profiles.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Caption(c.t("Gespeicherte Profile", "Saved profiles"))
                            Group(*profiles.map { p ->
                                @Composable {
                                    val legsCount = c.store.records.count { it.profileId == p.id }
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(p.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("$legsCount Legs", color = ui.dim, fontSize = 13.sp)
                                        }
                                        Row {
                                            TextButton({ renameTarget = p; renameText = p.name }) { Text(c.t("Umbenennen", "Rename"), fontSize = 14.sp) }
                                            TextButton({ deleteTarget = p; deleteWithStats = false }) { Text(c.t("Löschen", "Delete"), color = ui.bad, fontSize = 14.sp) }
                                        }
                                    }
                                }
                            }.toTypedArray())
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Caption(c.t("Daten-Backup (Export / Import)", "Data backup (Export / Import)"))
                        Group(
                            { Item(c.t("Backup exportieren (JSON)", "Export backup (JSON)"), ui.accent, onExportJson) },
                            { Item(c.t("Statistik exportieren (CSV)", "Export stats (CSV)"), ui.accent, onExportCsv) },
                            { Item(c.t("Backup importieren – Zusammenführen", "Import backup – Merge"), onClick = { onImportJson(true) }) },
                            { Item(c.t("Backup importieren – Ersetzen", "Import backup – Replace"), ui.bad, onClick = { replaceAll = true }) }
                        )
                        Caption(c.t("JSON enthält Profile, Leg-Historie, Einstellungen und den Zugangscode der Browser-Adresse. Gib die Datei nicht öffentlich weiter. Zusammenführen ergänzt nur fehlende Einträge ohne Duplikate.", "JSON includes profiles, leg history, settings, and the access code of the browser address. Do not share the file publicly. Merge only adds missing entries without duplicates."))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Caption(c.t("Diagnose & Fehler melden", "Diagnostics & report issue"))
                        Group(
                            { Item(c.t("Log speichern (.txt)", "Save log (.txt)"), ui.accent, onExportLog) },
                            { Item(c.t("GitHub-Issue erstellen", "Create GitHub issue"), ui.accent, onGithubIssue) }
                        )
                        Caption(c.t("Öffnet das vorausgefüllte GitHub-Issue-Formular im Browser – nichts wird automatisch abgeschickt.", "Opens a pre-filled GitHub issue form in the browser – nothing is submitted automatically."))
                    }
                }
            }
        }
    }

    if (replaceAll) AlertDialog(
        onDismissRequest = { replaceAll = false }, containerColor = ui.card,
        title = { Text(c.t("Alles durch ein Backup ersetzen?", "Replace everything with a backup?"), fontWeight = FontWeight.SemiBold) },
        text = { Text(c.t("Profile, Statistik und Einstellungen auf diesem Handy gehen verloren.", "Profiles, statistics and settings on this phone will be lost."), color = ui.dim) },
        confirmButton = { TextButton({ replaceAll = false; onImportJson(false) }) { Text(c.t("Datei wählen", "Choose file"), color = ui.bad) } },
        dismissButton = { TextButton({ replaceAll = false }) { Text(c.t("Abbrechen", "Cancel")) } }
    )

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = ui.card,
            title = { Text(c.t("Profil umbenennen", "Rename profile"), fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(renameText, { renameText = it.replace("\n", "").take(20) }, singleLine = true, label = { Text(c.t("Name", "Name")) })
            },
            confirmButton = {
                TextButton({ if (c.renameProfile(target.id, renameText)) renameTarget = null }, enabled = renameText.trim().isNotEmpty()) {
                    Text(c.t("Speichern", "Save"), color = ui.accent)
                }
            },
            dismissButton = { TextButton({ renameTarget = null }) { Text(c.t("Abbrechen", "Cancel")) } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = ui.card,
            title = { Text(c.t("Profil „${target.name}“ löschen?", "Delete profile “${target.name}”?"), fontWeight = FontWeight.SemiBold) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(deleteWithStats, { deleteWithStats = it })
                    Text(c.t("Gespeicherte Statistik ebenfalls löschen", "Also delete recorded stats"), fontSize = 14.sp)
                }
            },
            confirmButton = {
                TextButton({ c.deleteProfile(target.id, deleteWithStats); deleteTarget = null }) { Text(c.t("Löschen", "Delete"), color = ui.bad) }
            },
            dismissButton = { TextButton({ deleteTarget = null }) { Text(c.t("Abbrechen", "Cancel")) } }
        )
    }
}

@Composable
private fun StatCard(label: String, value: String, m: Modifier = Modifier, valueColor: Color = ui.ink) =
    Column(m.clip(RoundedCornerShape(14.dp)).background(ui.card).padding(horizontal = 12.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = ui.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Digits(value, 20.sp, valueColor)
    }

@Composable
private fun AvgLineChart(series: List<ChartPoint>, m: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val accent = ui.accent
    val dim = ui.dim
    val gridColor = ui.line
    Canvas(m) {
        if (series.isEmpty()) return@Canvas
        val padL = 36.dp.toPx(); val padR = 12.dp.toPx(); val padT = 14.dp.toPx(); val padB = 26.dp.toPx()
        val w = (size.width - padL - padR).coerceAtLeast(10f)
        val h = (size.height - padT - padB).coerceAtLeast(10f)
        val maxVal = maxOf(60.0, (series.maxOf { it.avg } * 1.15))
        val minVal = maxOf(0.0, (series.minOf { it.avg } * 0.85))
        val span = (maxVal - minVal).coerceAtLeast(10.0)
        val style = TextStyle(color = dim, fontSize = 10.sp)
        for (k in 0..3) {
            val y = padT + h * k / 3f
            val v = maxVal - span * k / 3.0
            drawLine(gridColor, Offset(padL, y), Offset(padL + w, y), 1.dp.toPx())
            val t = measurer.measure("%.0f".format(v), style)
            drawText(t, topLeft = Offset((padL - t.size.width - 4.dp.toPx()).coerceAtLeast(0f), y - t.size.height / 2f))
        }
        val pts = series.mapIndexed { idx, p ->
            val x = if (series.size == 1) padL + w / 2f else padL + w * idx / (series.size - 1).toFloat()
            val y = padT + h * (1f - ((p.avg - minVal) / span).toFloat())
            Offset(x, y)
        }
        if (pts.size >= 2) {
            val path = Path().apply { pts.forEachIndexed { idx, o -> if (idx == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            drawPath(path, accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val step = maxOf(1, (series.size + 4) / 5)
        pts.forEachIndexed { idx, o ->
            drawCircle(accent, 4.dp.toPx(), o)
            if (idx % step == 0 || idx == pts.lastIndex) {
                val t = measurer.measure(series[idx].label, style)
                drawText(t, topLeft = Offset((o.x - t.size.width / 2f).coerceIn(padL, size.width - t.size.width), padT + h + 6.dp.toPx()))
            }
        }
    }
}
