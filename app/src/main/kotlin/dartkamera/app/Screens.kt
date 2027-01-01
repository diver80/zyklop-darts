@file:OptIn(ExperimentalMaterial3Api::class)

package dartkamera.app

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.animateFloatAsState
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.camera.core.Camera
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dartkamera.*
import kotlin.math.hypot

private val wide @Composable get() = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

// ---------- setup ----------

@Composable fun SetupScreen(c: Controller, allowed: Boolean, myName: () -> Unit, allow: () -> Unit) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
    c.statsVersion
    var pickProfileFor by remember { mutableStateOf<Int?>(null) }
    var newProfileName by remember { mutableStateOf("") }; var replaceSaved by remember { mutableStateOf(false) }
    Column(Modifier.widthIn(max = 560.dp).fillMaxHeight().padding(horizontal = 16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 20.dp, bottom = 16.dp), Arrangement.spacedBy(20.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column {
                    Text("Zyklop Darts", fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                    Text(c.appVersion, color = ui.dim, fontSize = 12.sp)
                }
                Segmented(listOf("DE", "EN"), if (c.uiEnglish) 1 else 0, Modifier.width(104.dp)) { c.changeLanguage(it == 1) }
            }
            c.monitorUrl?.takeIf { it.startsWith("http") }?.let { url ->
                Group({
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(c.t("Anzeige am Computer: im selben WLAN öffnen", "Scoreboard on a computer: open on the same Wi-Fi"), color = ui.dim, fontSize = 13.sp)
                        Addresses(c, url)
                    }
                }, { ShareItem(c, url) })
            }
            c.savedGame?.let { sg ->
                val what = when (sg.mode) { GameMode.X01 -> "${sg.start}"; GameMode.CLOCK -> "Around the Clock"; GameMode.CRICKET -> "Cricket" }
                Group({
                    Row(Modifier.fillMaxWidth().clickable(allowed) { c.resumeSaved() }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.t("Laufendes Spiel fortsetzen", "Resume running game"), color = ui.accent, fontWeight = FontWeight.SemiBold)
                            Text("${sg.names.joinToString(" · ")}  ·  $what  ·  Set ${sg.setNumber}, Leg ${sg.legNumber}", color = ui.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                })
            }
            val countRow = listOf<@Composable () -> Unit>({ StepperItem(c.t("Anzahl Spieler", "Number of players"), null, c.slots.size, 1..8) { c.setPlayerCount(it) } })
            val rows = countRow + c.slots.mapIndexed { i, slot -> @Composable {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(if (slot.isGuest) ui.fill else ui.accent.copy(alpha = 0.2f)).clickable { pickProfileFor = i }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(if (slot.isGuest) c.t("Gast", "Guest") else c.t("Profil", "Profile"), color = if (slot.isGuest) ui.dim else ui.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (slot.isGuest) FieldItem(slot.name, c.t("Gast", "Guest") + " ${i + 1}", { v -> c.setSlotName(i, v) }, null, "")
                        else Row(Modifier.fillMaxWidth().clickable { pickProfileFor = i }.padding(vertical = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(slot.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (c.slots.size > 1 && i > 0) TextButton({ c.moveSlot(i, i - 1) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("↑", Modifier.semantics { contentDescription = c.t("${slot.name} nach oben", "Move ${slot.name} up") }, color = ui.dim) }
                    if (c.slots.size > 1) TextButton({ c.updateSlots(c.slots.filterIndexed { k, _ -> k != i }) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("✕", Modifier.semantics { contentDescription = c.t("${slot.name} entfernen", "Remove ${slot.name}") }, color = ui.bad) }
                }
            } } + buildList {
                if (c.slots.size < 8) add(@Composable {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.SpaceBetween) {
                        TextButton({ c.addGuest() }) { Text(c.t("+ Gast", "+ Guest"), color = ui.accent) }
                        TextButton({ pickProfileFor = -1 }) { Text(c.t("+ Profil", "+ Profile"), color = ui.accent) }
                        if (c.slots.size > 1) TextButton({ c.shuffleSlots() }) { Text(c.t("Mischen", "Shuffle"), color = ui.dim) }
                    }
                })
                val unnamed = c.slots.firstOrNull()?.let { it.isGuest && (it.name.isBlank() || Regex("(Spieler|Player|Gast|Guest) 1").matches(it.name)) } == true
                if (unnamed) add(@Composable { Item(c.t("Meinen Namen vom Handy als Spieler 1", "Use my name from this phone as player 1"), ui.accent, myName) })
            }
            Group(*rows.toTypedArray())
            Group({ Item(c.t("Statistik, Charts & Profile", "Stats, Charts & Profiles"), ui.accent, { c.showStats = true }) })
            ModePicker(c)
            Group(
                { StepperItem(c.t("Gewinn-Legs pro Set", "Legs to win per set"), if (c.legsToWin > 1) "Best of ${c.legsToWin * 2 - 1}" else c.t("Einzelnes Leg", "Single leg"), c.legsToWin, 1..15) { c.legsToWin = it; c.save() } },
                { StepperItem(c.t("Gewinn-Sets", "Sets to win"), if (c.setsToWin > 1) "Best of ${c.setsToWin * 2 - 1}" else c.t("Ein Set", "One set"), c.setsToWin, 1..15) { c.setsToWin = it; c.save() } }
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Group(*buildList<@Composable () -> Unit> {
                    add { SwitchItem(c.t("Anzeige auf Monitor", "Show on a monitor"), c.monitorEnabled) { c.toggleMonitor(it) } }
                    if (c.mode == GameMode.X01) add { SwitchItem("Double-Out", c.doubleOut) { c.doubleOut = it; c.save() } }
                    add { SwitchItem(c.t("Ansage am Handy", "Caller on the phone"), c.voice) { c.voice = it; c.save() } }
                    add { SwitchItem(c.t("Ansage auf Englisch", "Caller speaks English"), c.english) { c.english = it; c.save() } }
                    if (c.hasLight) add { SwitchItem(c.t("Handy-Licht auf die Scheibe", "Phone light on the board"), c.light) { c.light = it; c.save() } }
                }.toTypedArray())
                c.monitorUrl?.takeIf { !it.startsWith("http") }?.let { Caption(it) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Group({ Item(c.t("Kamera kalibrieren", "Calibrate camera"), ui.accent, { c.openCalibration() }, allowed) })
                Caption(c.t("Stell das Handy fest auf, leicht seitlich und 1 bis 1,5 m entfernt. Die ganze Scheibe muss im Bild sein. Starte ohne Darts.",
                    "Mount the phone firmly, slightly to the side and 1 to 1.5 m away. The whole board must be in the picture. Start with an empty board."))
            }
            Caption(c.t("Erkennung", "Detection") + ": dartscribe, Ercan Akyürek (AGPL-3.0)\n" + c.t("Netz für die Spitzen: trainiert mit dem dartscribe-Datensatz (CC BY-SA 4.0)", "Tip network: trained on the dartscribe data set (CC BY-SA 4.0)") + "\n" + c.t("Quellcode", "Source code") + ": github.com/diver80/zyklop-darts (AGPL-3.0)")
        }
        if (allowed) Pill(c.t("Spiel starten", "Start game"), Modifier.fillMaxWidth(), true) { if (c.savedGame != null) replaceSaved = true else c.startGame() }
        else Pill(c.t("Kamera erlauben", "Allow camera"), Modifier.fillMaxWidth(), true, click = allow)
        Spacer(Modifier.height(12.dp))
    }

    if (replaceSaved) AlertDialog({ replaceSaved = false }, containerColor = ui.card, confirmButton = { TextButton({ replaceSaved = false; c.startGame() }) { Text(c.t("Neu starten", "Start new"), color = ui.bad) } },
        dismissButton = { TextButton({ replaceSaved = false; c.resumeSaved() }) { Text(c.t("Fortsetzen", "Resume")) } },
        title = { Text(c.t("Neues Spiel starten?", "Start a new game?"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }, text = { Text(c.t("Das unterbrochene Spiel geht dabei verloren.", "The interrupted game will be lost."), color = ui.dim) })

    pickProfileFor?.let { slotIdx ->
        ModalBottomSheet({ pickProfileFor = null }, containerColor = ui.bg) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
                Text(if (slotIdx < 0) c.t("Profil hinzufügen", "Add profile") else c.t("Spieler ${slotIdx + 1} wählen", "Choose player ${slotIdx + 1}"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                if (c.store.profiles.isNotEmpty()) {
                    Group(*c.store.profiles.map { p ->
                        @Composable {
                            Item(p.name, ui.ink, onClick = {
                                if (slotIdx < 0) { if (c.slots.size < 8) c.updateSlots(c.slots + PlayerSlot(p.id, p.name)) }
                                else c.assignProfile(slotIdx, p.id)
                                pickProfileFor = null
                            })
                        }
                    }.toTypedArray())
                }
                if (slotIdx >= 0) {
                    Group({ Item(c.t("Als Gast spielen", "Play as guest"), ui.dim, onClick = { c.assignProfile(slotIdx, null); pickProfileFor = null }) })
                }
                Group({
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { FieldItem(newProfileName, c.t("Neues Profil anlegen", "Create new profile"), { newProfileName = it.replace("\n", "").take(20) }, null, "") }
                        TextButton({
                            if (c.addProfile(newProfileName, slotIdx) != null) { newProfileName = ""; pickProfileFor = null }
                        }, enabled = newProfileName.trim().isNotEmpty()) { Text(c.t("Anlegen", "Create"), color = ui.accent, fontWeight = FontWeight.SemiBold) }
                    }
                })
            }
        }
    }
}

/** The name, and always the address with numbers and code as well: it works in every network and without asking. */
@Composable private fun Addresses(c: Controller, url: String) {
    c.monitorName?.let {
        Text("http://$it:8080", color = ui.accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(c.t("oder, falls das nicht geht:", "or, if that fails:"), color = ui.dim, fontSize = 13.sp)
    }
    Text(url, color = ui.accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
}

/** Hands the full address to any app that brings it to another device. */
@Composable private fun ShareItem(c: Controller, url: String) {
    val ctx = LocalContext.current
    Item(c.t("Link teilen", "Share link"), ui.accent, {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_SUBJECT, "Zyklop Darts")
        ctx.startActivity(Intent.createChooser(send, c.t("Link teilen", "Share link")))
    })
}

/** A browser asks to be let in. */
@Composable fun PairDialog(c: Controller) {
    val p = c.pairing ?: return
    AlertDialog({ }, containerColor = ui.card, confirmButton = { TextButton({ c.answerPairing(true) }) { Text(c.t("Erlauben", "Allow"), fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton({ c.answerPairing(false) }) { Text(c.t("Ablehnen", "Refuse"), color = ui.bad) } },
        title = { Text(c.t("Anzeige verbinden?", "Connect a scoreboard?"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold) },
        text = { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Digits("${p.number}", 64.sp, ui.accent)
            Text(c.t("${p.device} (${p.from.hostAddress}) möchte das Spiel anzeigen und steuern. Erlaube es nur, wenn dort dieselbe Zahl steht.", "${p.device} (${p.from.hostAddress}) wants to show and control the game. Allow it only if the same number is shown there."), color = ui.dim)
        } })
}

@Composable private fun ModePicker(c: Controller) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ui.fill).padding(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        val selectedType = when (c.mode) { GameMode.X01 -> "${c.start}"; GameMode.CLOCK -> "clock"; GameMode.CRICKET -> "cricket" }
        @Composable fun ModeBtn(id: String, label: String, m: Modifier, pick: () -> Unit) {
            val on = selectedType == id
            val back = if (on) (if (isSystemInDarkTheme()) Color(0xFF636366) else Color.White) else Color.Transparent
            Box(m.height(40.dp).clip(RoundedCornerShape(9.dp)).background(back).clickable(onClick = pick), Alignment.Center) {
                Text(label, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
            for (pts in listOf(301, 501, 701)) ModeBtn("$pts", "$pts", Modifier.weight(1f)) { c.mode = GameMode.X01; c.start = pts; c.save() }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
            ModeBtn("clock", "Around the Clock", Modifier.weight(1f)) { c.mode = GameMode.CLOCK; c.save() }
            ModeBtn("cricket", "Cricket", Modifier.weight(1f)) { c.mode = GameMode.CRICKET; c.save() }
        }
    }
}

// ---------- game ----------

@Composable fun PlayScreen(c: Controller) {
    var edit by remember { mutableStateOf<Pair<Int, String>?>(null) }; var quit by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf(false) }; var newGame by remember { mutableStateOf(false) }
    BackHandler { quit = true }
    if (wide) Row(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(16.dp)) {
        BoardView(c, Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) { Header(c) { menu = true }; Scores(c, 84.sp); Darts(c) { i -> edit = c.game?.let { i to it.turnId } }; Actions(c) { newGame = true } }
    } else Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        Header(c) { menu = true }; Scores(c, 104.sp); BoardView(c, Modifier.fillMaxWidth().weight(1f)); Darts(c) { i -> edit = c.game?.let { i to it.turnId } }; Actions(c) { newGame = true }
    }
    edit?.let { (i, id) -> DartSheet(c, i, id) { edit = null } }
    if (newGame) NewGameSheet(c, { newGame = false }) { newGame = false; if (c.game?.winner != null) c.quit() else quit = true }
    if (menu) MenuSheet(c, { menu = false }, { menu = false; newGame = true }) { menu = false; quit = true }
    if (quit) AlertDialog({ quit = false }, containerColor = ui.card, confirmButton = { TextButton({ quit = false; c.quit() }) { Text(c.t("Beenden", "End"), color = ui.bad) } },
        dismissButton = { TextButton({ quit = false }) { Text(c.t("Weiterspielen", "Keep playing")) } },
        title = { Text(c.t("Spiel beenden?", "End game?"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }, text = { Text(c.t("Der Spielstand geht verloren.", "The score will be lost."), color = ui.dim) })
}

@Composable private fun Header(c: Controller, menu: () -> Unit) {
    c.version; val g = c.game ?: return
    val modeTitle = when (g.mode) {
        GameMode.X01 -> "${g.start}" + if (g.doubleOut) " · Double-Out" else ""
        GameMode.CLOCK -> "Around the Clock"
        GameMode.CRICKET -> "Cricket"
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(modeTitle, color = ui.dim, fontSize = 15.sp)
            if (g.long) Text("Set ${g.setNumber} (${c.t("bis", "first to")} ${g.setsToWin}) · Leg ${g.legNumber} (${c.t("bis", "first to")} ${g.legsToWin})", color = ui.dim, fontSize = 13.sp)
        }
        MoreButton(c.t("Menü", "Menu"), menu)
    }
}

private val Game.long get() = legsToWin > 1 || setsToWin > 1

private fun cricketMark(m: Int) = when { m <= 0 -> "·"; m == 1 -> "/"; m == 2 -> "X"; else -> "⊗" }

@Composable private fun Scores(c: Controller, big: TextUnit) {
    c.version; val g = c.game ?: return; val p = g.player
    if (g.mode == GameMode.CRICKET) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                for (i in g.names.indices) {
                    val on = i == p
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(ui.card).border(if (on) 2.dp else 0.dp, if (on) ui.accent else Color.Transparent, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(g.names[i], color = if (on) ui.accent else ui.dim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Digits("${g.cricketPoints(i)}", 24.sp)
                        Text("S ${g.setsWon(i)}/${g.setsToWin} · L ${g.legsWon(i)}/${g.legsToWin}", color = ui.dim, fontSize = 11.sp)
                    }
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ui.card).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.width(42.dp))
                    for (i in g.names.indices) Text(g.names[i], Modifier.weight(1f).padding(horizontal = 2.dp), if (i == p) ui.accent else ui.dim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
                Game.CRICKET_NUMS.forEachIndexed { ti, num ->
                    val closedAll = g.cricketClosedByAll(ti)
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (num == 25) "Bull" else "$num", Modifier.width(42.dp), color = if (closedAll) ui.dim else ui.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        for (i in g.names.indices) {
                            val mk = g.cricketMarks(i)[ti]
                            Text(cricketMark(mk), Modifier.weight(1f), color = if (closedAll) ui.dim else if (mk >= 3) ui.accent else ui.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            val statusLine = when {
                g.winner != null -> c.t("Gewonnen: ${g.names[g.winner!!]}!", "Winner: ${g.names[g.winner!!]}!")
                g.setWinner != null -> c.t("Set gewonnen: ${g.names[g.setWinner!!]}!", "Set won: ${g.names[g.setWinner!!]}!")
                g.legWinner != null -> c.t("Leg gewonnen: ${g.names[g.legWinner!!]}!", "Leg won: ${g.names[g.legWinner!!]}!")
                else -> null
            }
            if (statusLine != null) Text(statusLine, Modifier.align(Alignment.CenterHorizontally), color = ui.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        return
    }
    val done by animateFloatAsState((if (g.mode == GameMode.CLOCK) g.clockProgress(p) / 21f else 1f - g.rest(p) / g.start.toFloat()).coerceIn(0f, 1f), label = "done")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(ui.accent.copy(alpha = 0.26f).compositeOver(ui.card), ui.card))).border(1.5.dp, ui.accent, RoundedCornerShape(20.dp)).padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(g.names[p], color = ui.accent, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (g.long) Text("Sets ${g.setsWon(p)}/${g.setsToWin} · Legs ${g.legsWon(p)}/${g.legsToWin}", Modifier.clip(RoundedCornerShape(8.dp)).background(ui.fill).padding(horizontal = 8.dp, vertical = 3.dp), ui.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        val mainDigits = if (g.mode == GameMode.CLOCK) g.clockTargetLabel(p) else "${g.rest(p)}"
        Digits(mainDigits, big)
        val (line, color) = when {
            g.winner != null -> c.t("Gewonnen!", "Winner!") to ui.accent
            g.setWinner != null -> c.t("Set gewonnen!", "Set won!") to ui.accent
            g.legWinner != null -> c.t("Leg gewonnen!", "Leg won!") to ui.accent
            g.mode == GameMode.CLOCK -> c.t("Ziel ${g.clockTargetLabel(p)}  (${g.clockProgress(p)}/21)", "Target ${g.clockTargetLabel(p)}  (${g.clockProgress(p)}/21)") to ui.dim
            g.isBust -> c.t("Überworfen", "Bust") to ui.bad
            else -> (g.checkout?.joinToString("  ") { it.label } ?: ("Ø %.1f".format(g.average(p)))) to (if (g.checkout != null) ui.accent else ui.dim)
        }
        Text(line, color = color, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        val doneSets = g.completedSets
        if (doneSets.isNotEmpty()) {
            val summary = doneSets.mapIndexed { idx, s -> "Set ${idx + 1}: ${s.joinToString("–")}" }.joinToString("  ·  ")
            Text(summary, color = ui.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(5.dp).background(ui.fill)) { Box(Modifier.fillMaxHeight().fillMaxWidth(done).background(ui.accent)) }
    }
    if (g.names.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for (k in 1 until g.names.size) { val i = (p + k) % g.names.size
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(ui.card).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Column {
                    Text(g.names[i], Modifier.widthIn(max = 140.dp), ui.dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (g.long) Text("S ${g.setsWon(i)}/${g.setsToWin} · L ${g.legsWon(i)}/${g.legsToWin}", color = ui.dim, fontSize = 12.sp)
                }
                Digits(if (g.mode == GameMode.CLOCK) g.clockTargetLabel(i) else "${g.rest(i)}", 20.sp)
            }
        }
    }
}

/** Part of the picture that is shown, and how it lies on the canvas. */
private class Frame(val x: Float, val y: Float, val w: Float, val h: Float, val s: Float, val ox: Float, val oy: Float) { fun at(p: Pt) = Offset(ox + (p.x.toFloat() - x) * s, oy + (p.y.toFloat() - y) * s) }

private fun frame(b: Bitmap, cal: Calibration?, w: Float, h: Float): Frame {
    var x0 = 0f; var y0 = 0f; var x1 = b.width.toFloat(); var y1 = b.height.toFloat()
    if (cal != null) {
        val r = (0 until 36).map { cal.toImage.map(Board.polar(232.0, it * 10.0)) }
        val a = r.minOf { it.x }.toFloat().coerceIn(0f, x1); val d = r.maxOf { it.x }.toFloat().coerceIn(0f, x1); val e = r.minOf { it.y }.toFloat().coerceIn(0f, y1); val f = r.maxOf { it.y }.toFloat().coerceIn(0f, y1)
        if (d - a > 50 && f - e > 50) { x0 = a; x1 = d; y0 = e; y1 = f }
    }
    val s = minOf(w / (x1 - x0), h / (y1 - y0))
    // Fill the card with more of the surroundings instead of leaving bars.
    val cw = minOf(w / s, b.width.toFloat()); val ch = minOf(h / s, b.height.toFloat())
    val x = ((x0 + x1 - cw) / 2).coerceIn(0f, b.width - cw); val y = ((y0 + y1 - ch) / 2).coerceIn(0f, b.height - ch)
    return Frame(x, y, cw, ch, s, (w - cw * s) / 2, (h - ch * s) / 2)
}

private fun DrawScope.photo(b: Bitmap, f: Frame) = drawImage(b.asImageBitmap(), IntOffset(f.x.toInt(), f.y.toInt()), IntSize(f.w.toInt(), f.h.toInt()), IntOffset(f.ox.toInt(), f.oy.toInt()), IntSize((f.w * f.s).toInt(), (f.h * f.s).toInt()))
private fun DrawScope.ring(f: Frame, cal: Calibration, r: Double, color: Color, width: Dp) {
    val path = Path(); for (k in 0..72) f.at(cal.toImage.map(Board.polar(r, k * 5.0))).let { if (k == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) }
    drawPath(path, color, style = Stroke(width.toPx()))
}

@Composable private fun BoardView(c: Controller, m: Modifier) = Box(m.clip(RoundedCornerShape(20.dp)).background(ui.card)) {
    c.version; val b = c.frame; val cal = c.calibration; val warn = Color(0xFFFF9F0A); val mark = Color(0xFF35C8FF)
    if (b != null) Canvas(Modifier.fillMaxSize()) {
        val f = frame(b, cal, size.width, size.height); photo(b, f)
        if (cal != null) {
            ring(f, cal, Board.DOUBLE_OUT, Color.White.copy(alpha = 0.8f), 1.5.dp)
            c.game?.turn?.darts?.forEachIndexed { i, d -> d.pos?.let { p -> f.at(cal.toImage.map(p)).let { o ->
                drawCircle(Color.Black.copy(alpha = 0.5f), 11.dp.toPx(), o, style = Stroke(5.dp.toPx())); drawCircle(if (i in c.unsure) warn else mark, 11.dp.toPx(), o, style = Stroke(3.dp.toPx())) } } }
        }
    }
    Text(c.status, Modifier.align(Alignment.TopStart).padding(12.dp).clip(RoundedCornerShape(50)).background(Color(0xB3000000)).padding(horizontal = 12.dp, vertical = 6.dp), Color.White, fontSize = 14.sp)
}

@Composable private fun Darts(c: Controller, edit: (Int) -> Unit) {
    c.version; val g = c.game ?: return
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        for (i in 0..2) {
            val d = g.turn.darts.getOrNull(i); val q = i in c.unsure
            Box(Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(14.dp)).background(ui.card).clickable(d != null || (i == g.turn.darts.size && !g.turnDone), c.t("Dart ändern", "Change dart")) { edit(i) }, Alignment.Center) {
                Digits(if (d == null) "–" else d.label + if (q) " ?" else "", 24.sp, if (d == null) ui.dim else if (q) ui.warn else if (d.mult > 1) ui.accent else ui.ink)
            }
        }
        Box(Modifier.width(76.dp), Alignment.Center) { Digits("${g.turnScore}", 34.sp) }
    }
}

@Composable private fun Actions(c: Controller, onNewGame: () -> Unit) {
    c.version; val g = c.game ?: return
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Pill(c.t("Zurück", "Undo"), Modifier.weight(1f)) { c.undo() }
        if (g.winner != null) {
            Pill(c.t("Neues Spiel", "New game"), Modifier.weight(1f)) { onNewGame() }
            Pill(c.t("Revanche", "Rematch"), Modifier.weight(1f), true) { c.startGame() }
        } else {
            val nextLabel = when {
                g.setWinner != null -> c.t("Nächstes Set", "Next set")
                g.legWinner != null -> c.t("Nächstes Leg", "Next leg")
                else -> c.t("Weiter", "Next")
            }
            Pill(nextLabel, Modifier.weight(1f), true) { c.next() }
        }
    }
}

@Composable private fun NewGameSheet(c: Controller, close: () -> Unit, toSetup: () -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = ui.bg) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(14.dp)) {
        Text(c.t("Neues Spiel", "New game"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        ModePicker(c)
        Group(*buildList<@Composable () -> Unit> {
            add { StepperItem(c.t("Gewinn-Legs pro Set", "Legs to win per set"), if (c.legsToWin > 1) "Best of ${c.legsToWin * 2 - 1}" else c.t("Einzelnes Leg", "Single leg"), c.legsToWin, 1..15) { c.legsToWin = it; c.save() } }
            add { StepperItem(c.t("Gewinn-Sets", "Sets to win"), if (c.setsToWin > 1) "Best of ${c.setsToWin * 2 - 1}" else c.t("Ein Set", "One set"), c.setsToWin, 1..15) { c.setsToWin = it; c.save() } }
            if (c.mode == GameMode.X01) add { SwitchItem("Double-Out", c.doubleOut) { c.doubleOut = it; c.save() } }
        }.toTypedArray())
        Group({ Item(c.t("Spieler: ${c.names.joinToString(", ")}", "Players: ${c.names.joinToString(", ")}"), ui.accent, toSetup) })
        if (c.game?.winner == null) Caption(c.t("Der aktuelle Spielstand wird durch das neue Spiel ersetzt.", "The current score will be replaced by the new game."))
        Pill(c.t("Spiel starten", "Start game"), Modifier.fillMaxWidth(), true) { c.startGame(); close() }
    }
}

@Composable private fun MenuSheet(c: Controller, close: () -> Unit, onNewGame: () -> Unit, quit: () -> Unit) = ModalBottomSheet(close, containerColor = ui.bg) {
    val ctx = LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Group({ SwitchItem(c.t("Anzeige auf Monitor", "Show on a monitor"), c.monitorEnabled) { c.toggleMonitor(it) } },
                { SwitchItem(c.t("Ansage am Handy", "Caller on the phone"), c.voice) { c.voice = it; c.save() } },
                { SwitchItem(c.t("Handy-Licht auf die Scheibe", "Phone light on the board"), c.light) { c.light = it; c.save() } })
            c.monitorUrl?.let { url ->
                if (!url.startsWith("http")) Caption(url) else {
                    Caption(c.t("Am Computer im selben WLAN öffnen:", "Open on a computer on the same Wi-Fi:"))
                    Column(Modifier.padding(horizontal = 16.dp)) { Addresses(c, url) }
                    Group({ ShareItem(c, url) })
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Caption(c.t("Ansagen", "Calls"))
            Group(*Call.entries.map { k -> @Composable { SwitchItem(c.t(k.de, k.en), k in c.calls) { on -> c.calls = if (on) c.calls + k else c.calls - k; c.save() } } }.toTypedArray())
        }
        Group({ Item(c.t("Statistik, Charts & Profile", "Stats, Charts & Profiles"), onClick = { close(); c.showStats = true }) },
            { Item(c.t("Kamera kalibrieren", "Calibrate camera"), onClick = { close(); c.openCalibration() }) },
            { Item(c.t("Foto speichern", "Save photo"), onClick = { close(); Toast.makeText(ctx, if (c.savePhoto()) c.t("Foto in Bilder/Zyklop gespeichert", "Photo saved to Pictures/Zyklop") else c.t("Foto konnte nicht gespeichert werden", "Photo could not be saved"), Toast.LENGTH_SHORT).show() }) })
        Group(
            { Item(c.t("Neues Spiel …", "New game …"), ui.accent, onNewGame) },
            { Item(c.t("Spiel beenden", "End game"), ui.bad, quit) }
        )
        Caption("Zyklop Darts ${c.appVersion}")
    }
}

@Composable private fun DartSheet(c: Controller, i: Int, id: String, close: () -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = ui.bg) {
    var mult by remember { mutableIntStateOf(1) }
    val there = remember { i < (c.game?.turn?.darts?.size ?: 0) }; val ctx = LocalContext.current
    fun change(f: () -> Unit) { if (!c.onTurn(id, f)) Toast.makeText(ctx, c.t("Zu spät, der nächste Spieler hat schon geworfen", "Too late, the next player has already thrown"), Toast.LENGTH_LONG).show(); close() }
    fun pick(h: Hit) = change { c.replace(i, h) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(8.dp)) {
        Text("Dart ${i + 1}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Segmented(listOf(c.t("Einfach", "Single"), "Double", "Triple"), mult - 1, Modifier.fillMaxWidth()) { mult = it + 1 }
        for (r in 0..3) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (n in r * 5 + 1..r * 5 + 5) Pill("$n", Modifier.weight(1f)) { pick(Hit(n, mult)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((t, h) in listOf(c.t("Daneben", "Miss") to Hit.MISS, "25" to Hit(25, 1), "Bull" to Hit(25, 2))) Pill(t, Modifier.weight(1f)) { pick(h) } }
        if (there) TextButton({ change { c.remove(i) } }, Modifier.align(Alignment.CenterHorizontally)) { Text(c.t("Dart löschen", "Delete dart"), color = ui.bad) }
    }
}

// ---------- calibration ----------

@Composable fun CalibrateScreen(c: Controller, camera: Camera?) {
    BackHandler { c.closeCalibration() }
    val (text, level) = verdict(c)
    val top = @Composable {
        Text(c.t("Kalibrieren", "Calibrate"), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(text, color = when (level) { 0 -> ui.accent; 1 -> ui.warn; else -> ui.bad }, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, minLines = 2)
    }
    val tools = @Composable {
        Segmented(listOf(c.t("Automatisch", "Automatic"), c.t("Von Hand", "By hand")), if (c.manual) 1 else 0, Modifier.fillMaxWidth()) { if (it == 1) c.manualCalibration() else c.autoCalibration() }
        Text(if (c.manual) c.t("Zieh die vier Kreise auf die Außenkante des Double-Rings: 5|20, 13|6, 17|3 und 8|11.", "Drag the four circles to the outer edge of the double ring: 5|20, 13|6, 17|3 and 8|11.")
            else c.t("Ohne Darts: Die Linien müssen auf den Drähten liegen, und die 20 muss stimmen.", "Without darts: the lines must lie on the wires and the 20 must be right."), color = ui.dim, fontSize = 13.sp, lineHeight = 18.sp, minLines = 2)
        if (c.hasLight) Group({ SwitchItem(c.t("Handy-Licht auf die Scheibe", "Phone light on the board"), c.light) { c.light = it; c.save() } })
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Pill(c.t("20 nach links", "20 left"), Modifier.weight(1f), enabled = c.calibration != null) { c.turn20(-1) }
            Pill(c.t("20 nach rechts", "20 right"), Modifier.weight(1f), enabled = c.calibration != null) { c.turn20(1) }
        }
        camera?.cameraInfo?.zoomState?.value?.takeIf { it.maxZoomRatio > it.minZoomRatio }?.let { z ->
            val maxZ = minOf(4f, z.maxZoomRatio)
            var v by remember { mutableFloatStateOf(c.zoom.coerceIn(z.minZoomRatio, maxZ)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Zoom", color = ui.dim, fontSize = 15.sp)
                Slider(v, { v = it; c.zoom = it; camera.cameraControl.setZoomRatio(it) }, Modifier.weight(1f).padding(horizontal = 12.dp), valueRange = z.minZoomRatio..maxZ, onValueChangeFinished = { c.save(); c.autoCalibration() })
                Text("%.1f×".format(v), fontSize = 15.sp)
            }
        }
        Pill(c.t("Fertig", "Done"), Modifier.fillMaxWidth(), true) { c.closeCalibration() }
    }
    if (wide) Row(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(16.dp)) { Wires(c, Modifier.weight(1.3f).fillMaxHeight()); Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) { top(); tools() } }
    else Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) { top(); Wires(c, Modifier.fillMaxWidth().weight(1f)); tools() }
}

/** Text and level (0 good, 1 check, 2 unusable) for the current position. */
private fun verdict(c: Controller): Pair<String, Int> {
    val b = c.frame ?: return c.t("Warte auf die Kamera …", "Waiting for the camera …") to 1
    val cal = c.calibration ?: return c.t("Keine Scheibe gefunden. Zeig die ganze Scheibe, mach mehr Licht oder wähle „Von Hand“.", "No board found. Show the whole board, add light or choose “By hand”.") to 2
    val ring = (0 until 36).map { cal.toImage.map(Board.polar(Board.DOUBLE_OUT, it * 10.0)) }
    if (ring.any { it.x < 0 || it.y < 0 || it.x > b.width || it.y > b.height }) return c.t("Der Double-Ring ist abgeschnitten. Geh weiter weg oder zoom heraus.", "The double ring is cut off. Move back or zoom out.") to 2
    val w = ring.maxOf { it.x } - ring.minOf { it.x }; val h = ring.maxOf { it.y } - ring.minOf { it.y }
    if (maxOf(w, h) < 0.45 * minOf(b.width, b.height)) return c.t("Die Scheibe ist klein im Bild. Geh näher heran oder zoom hinein.", "The board is small in the picture. Move closer or zoom in.") to 1
    if (minOf(w, h) < 0.4 * maxOf(w, h)) return c.t("Der Blick ist sehr schräg. Stell das Handy weiter vor die Scheibe.", "The angle is very steep. Move the phone further in front of the board.") to 1
    if (c.manual) return c.t("Von Hand eingestellt", "Set by hand") to 0
    val d = c.t("${cal.points} von 81 Punkten, Abweichung %.1f mm", "${cal.points} of 81 points, deviation %.1f mm").format(cal.errorMm)
    return if (cal.points >= 55 && cal.errorMm < 1.2) c.t("Gut ausgerichtet", "Well aligned") + "\n$d" to 0 else c.t("Ungenau", "Inaccurate") + "\n$d" to 1
}

/** Live picture with every wire and number drawn over it; in manual mode four draggable handles. */
@Composable private fun Wires(c: Controller, m: Modifier) {
    val measure = rememberTextMeasurer(); var held by remember { mutableIntStateOf(-1) }
    val line = Color(0xFF35C8FF); val handle = Color(0xFFFF9F0A)
    Canvas(m.clip(RoundedCornerShape(20.dp)).background(ui.card).pointerInput(c.manual) {
        if (!c.manual) return@pointerInput
        fun view() = c.frame?.let { frame(it, null, size.width.toFloat(), size.height.toFloat()) }
        detectDragGestures(onDragStart = { o ->
            val f = view(); val h = c.calibration?.handles
            held = if (f == null || h == null) -1 else { val d = h.map { f.at(it).let { p -> hypot(p.x - o.x, p.y - o.y) } }; d.indices.minByOrNull { d[it] }!!.takeIf { d[it] < 56.dp.toPx() } ?: -1 }
        }, onDragEnd = { held = -1 }, onDragCancel = { held = -1 }) { e, by -> val f = view(); if (held >= 0 && f != null) { e.consume(); c.moveHandle(held, (by.x / f.s).toDouble(), (by.y / f.s).toDouble()) } }
    }) {
        val b = c.frame ?: return@Canvas; val f = frame(b, null, size.width, size.height); photo(b, f); val cal = c.calibration ?: return@Canvas
        for (r in listOf(Board.DOUBLE_OUT, Board.DOUBLE_IN, Board.TREBLE_OUT, Board.TREBLE_IN, Board.BULL_OUT)) ring(f, cal, r, line, 1.5.dp)
        Board.ORDER.forEachIndexed { i, n ->
            drawLine(line, f.at(cal.toImage.map(Board.polar(Board.BULL_OUT, i * 18 + 9.0))), f.at(cal.toImage.map(Board.polar(Board.DOUBLE_OUT, i * 18 + 9.0))), 1.5.dp.toPx())
            val t = measure.measure("$n", TextStyle(color = if (n == 20) Color.Black else Color.White, fontSize = if (n == 20) 18.sp else 12.sp, fontWeight = FontWeight.Bold, background = if (n == 20) Color(0xFF30D158) else Color(0x99000000)))
            val p = f.at(cal.toImage.map(Board.polar(134.0, i * 18.0))); drawText(t, topLeft = Offset(p.x - t.size.width / 2, p.y - t.size.height / 2))
        }
        if (c.manual) cal.handles.forEachIndexed { i, h -> val p = f.at(h); drawCircle(handle, (if (i == held) 22 else 15).dp.toPx(), p, style = Stroke(3.dp.toPx())); drawCircle(handle, 2.dp.toPx(), p) }
    }
}
