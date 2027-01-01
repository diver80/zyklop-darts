package dartkamera

import java.net.URI
import kotlin.test.*

class CoreTest {
    private fun h(s: Int, m: Int = 1) = Hit(s, m)

    @Test fun everyAreaScores() {
        Board.ORDER.forEachIndexed { i, s ->
            for (off in listOf(-8.5, 0.0, 8.5)) {
                val d = i * 18 + off
                assertEquals(s * 3, Board.score(Board.polar(102.0, d)).score); assertEquals(s * 2, Board.score(Board.polar(165.0, d)).score)
                assertEquals(s, Board.score(Board.polar(60.0, d)).score); assertEquals(s, Board.score(Board.polar(130.0, d)).score)
                assertEquals(0, Board.score(Board.polar(175.0, d)).score)
            }
        }
        assertEquals(50, Board.score(Pt(0.0, 0.0)).score); assertEquals(25, Board.score(Pt(12.0, 0.0)).score)
    }

    @Test fun homographyRoundTrip() {
        val h = Mat3(doubleArrayOf(2.0, 0.3, 500.0, -0.2, 1.7, 400.0, 0.0005, 0.0008, 1.0))
        val p = (0 until 20).map { Board.polar(170.0, 9.0 + it * 18) }
        val g = Fit.homography(p, p.map(h::map))!!
        p.forEach { assertTrue(g.map(it).dist(h.map(it)) < 1e-6) }
        val m = Fit.fromEllipse(Fit.ellipse(p.map(h::map))!!, h.map(0.0, 0.0), 170.0)!!
        p.forEach { assertEquals(170.0, m.map(h.map(it)).dist(Pt(0.0, 0.0)), 0.01) }
    }

    @Test fun bustKeepsScoreAndDoubleOutIsRequired() {
        val g = Game(listOf("A", "B"), 40, true)
        g.add(h(20)); g.add(h(19)); assertTrue(g.isBust); assertEquals(40, g.rest(0)); assertFalse(g.add(h(1)))
        g.next(); g.add(h(20)); g.add(h(20)); assertTrue(g.isBust)
        g.next(); g.add(h(20, 2)); assertEquals(0, g.winner)
        g.undo(); assertNull(g.winner); assertEquals(40, g.rest(0))
    }

    @Test fun correctionAndUndoAcrossTurns() {
        val g = Game(listOf("A", "B"), 501, true)
        repeat(3) { g.add(h(20)) }; g.replace(1, h(20, 3)); assertEquals(401, g.rest(0))
        g.next(); assertEquals(1, g.player); g.undo(); assertEquals(0, g.player); assertEquals(3, g.turn.darts.size)
        g.undo(); assertEquals(421, g.rest(0))
        val s = Game(listOf("A"), 40, true); s.add(h(1)); s.add(h(1)); s.replace(0, h(20, 2)); assertEquals(1, s.turn.darts.size); assertEquals(0, s.winner)
    }

    @Test fun averages() {
        val g = Game(listOf("A", "B"), 501, true)
        repeat(3) { g.add(h(20, 3)) }; assertEquals(180.0, g.average(0)); assertEquals(0.0, g.average(1))
    }

    @Test fun checkouts() {
        assertEquals("T20 T20 BULL", Game.finish(170, 3, true)!!.joinToString(" ") { it.label })
        for (n in listOf(169, 168, 166, 165, 163, 162, 159)) assertNull(Game.finish(n, 3, true), "$n")
        for (n in 2..158) { val f = Game.finish(n, 3, true)!!; assertEquals(n, f.sumOf { it.score }); assertTrue(f.last().isDouble) }
        assertNull(Game.finish(1, 3, true))
    }

    @Test fun handCalibration() {
        val h = Mat3(doubleArrayOf(2.0, 0.3, 500.0, -0.2, 1.7, 400.0, 0.0005, 0.0008, 1.0)); val truth = Calibration(h.inv(), 0, 0.0)
        val c = Calibration.fromHandles(truth.handles)!!
        for (d in 0 until 360 step 7) { val p = Board.polar(100.0, d.toDouble()); assertTrue(c.toBoard.map(h.map(p)).dist(p) < 1e-6) }
        assertNull(Calibration.fromHandles(truth.handles.reversed())); assertNull(Calibration.fromHandles(List(4) { Pt(1.0, 1.0) }))
        val at20 = h.map(Board.polar(130.0, 0.0)); val at1 = h.map(Board.polar(130.0, 18.0))
        assertEquals(20, Board.score(c.toBoard.map(at20)).segment); assertEquals(20, Board.score(c.turned(1).toBoard.map(at1)).segment)
        assertEquals(20, Board.score(c.turned(1).turned(-1).toBoard.map(at20)).segment)
    }

    @Test fun adoptedCalibrationIsNeverReplaced() {
        val never = Net { _, _ -> error("network must not run") }; val noDarts = Net { _, _ -> FloatArray(0) }
        val eye = Eye(Vision(Nets(never, never, noDarts))); val im = Img(600, 600, IntArray(360000) { 0x808080 })
        val c = Calibration.circle(300.0, 300.0, 250.0)!!
        eye.adopt(c); assertEquals(Sight.Calibrated, eye.look(im)); assertEquals(Sight.Calm, eye.look(im)); assertSame(c, eye.calibration)
    }

    @Test fun monitorServesOnlyWithCode() {
        val g = Game(listOf("A\"<b>"), 501, true); g.add(Hit(20, 3, Pt(0.0, -102.0)))
        val s = MonitorServer(0, "1234", object : MonitorServer.Source {
            override fun state() = Json.state(g, setOf(0), "ok", 3)
            override fun frame(): ByteArray? = null
            override fun speech(id: Int) = if (id == 3) byteArrayOf(1, 2) else null
            override fun page() = "<html>".toByteArray()
        })
        s.start()
        try {
            val base = "http://127.0.0.1:${s.localPort}"
            assertEquals("<html>", URI("$base/1234").toURL().readText())
            val j = URI("$base/1234/state").toURL().readText()
            assertTrue("\"label\":\"T20\"" in j && "\"rest\":441" in j && "A\\\"<b>" in j, j)
            assertEquals(2, URI("$base/1234/say/3").toURL().readBytes().size)
            assertFails { URI("$base/9999/state").toURL().readText() }; assertFails { URI("$base/state").toURL().readText() }; assertFalse("441" in URI("$base/").toURL().readText()) // without the code only the page that asks the phone
        } finally { s.stop() }
    }

    @Test fun everyBrowserGetsThePicture() {
        var now: ByteArray? = null
        val s = MonitorServer(0, "1234", object : MonitorServer.Source {
            override fun state() = "{}"; override fun frame() = now; override fun speech(id: Int): ByteArray? = null; override fun page() = ByteArray(0)
        })
        s.start()
        fun get(q: String = "") = (URI("http://127.0.0.1:${s.localPort}/1234/frame$q").toURL().openConnection() as java.net.HttpURLConnection).let { Triple(it.responseCode, it.getHeaderField("X-Frame"), if (it.responseCode == 200) it.inputStream.readBytes().toList() else null) }
        try {
            assertEquals(503, get().first)
            now = byteArrayOf(1); repeat(5) { assertEquals(Triple(200, "1", listOf<Byte>(1)), get()) }
            assertEquals(204, get("?have=1").first)
            now = byteArrayOf(2); assertEquals(Triple(200, "2", listOf<Byte>(2)), get("?have=1"))
        } finally { s.stop() }
    }

    @Test fun guessingTheCodeIsStopped() {
        val s = MonitorServer(0, "123456", object : MonitorServer.Source {
            override fun state() = "{}"; override fun frame(): ByteArray? = null; override fun speech(id: Int): ByteArray? = null; override fun page() = ByteArray(0)
        })
        s.start()
        fun get(c: String) = (URI("http://127.0.0.1:${s.localPort}/$c/state").toURL().openConnection() as java.net.HttpURLConnection).responseCode
        fun many(codes: List<String>) = java.util.concurrent.Executors.newFixedThreadPool(8).let { p -> codes.map { c -> p.submit<Int> { get(c) } }.map { it.get() }.also { p.shutdown() } }
        try {
            many(List(40) { "111111" }); assertEquals(200, get("123456")) // an old bookmark
            java.net.Socket("127.0.0.1", s.localPort).use { c -> runCatching { c.getOutputStream().write(ByteArray(100_000) { 65 }) } } // endless line
            assertEquals(200, get("123456"))
            many(List(24) { "${200000 + it}" }); assertEquals(404, get("123456"))
        } finally { s.stop() }
    }

    @Test fun aCorrectionStaysWithItsTurn() {
        val g = Game(listOf("A", "B"), 501, true); repeat(3) { g.add(Hit(20, 1)) }; val id = g.turnId; g.next()
        assertTrue(g.correct(id) { g.replace(2, Hit(20, 3)) }); assertEquals(1, g.player); assertEquals(401, g.rest(0)); assertEquals(0, g.turn.darts.size)
        g.add(Hit(1, 1)); assertFalse(g.correct(id) { g.replace(2, Hit(1, 1)) }); assertEquals(401, g.rest(0))
        // A finish that was none reopens the leg.
        val h = Game(listOf("A", "B"), 40, true, legsToWin = 2); h.add(Hit(20, 2)); val won = h.turnId; h.next(); assertEquals(2, h.legs.size)
        assertTrue(h.correct(won) { h.replace(0, Hit(20, 1)) }); assertEquals(1, h.legs.size); assertEquals(20, h.rest(0))
    }

    @Test fun aLostLegIsNotTheBestOne() {
        val s = StatsStore(); val a = s.addProfile("A")!!; val b = s.addProfile("B")!!
        val g = Game(listOf("A", "B"), 301, true, profileIds = listOf(a.id, b.id)); repeat(3) { g.add(Hit(20, 3)) }; g.next(); repeat(3) { g.add(Hit(20, 3)) }; g.next()
        g.add(Hit(20, 3)); g.add(Hit(11, 3)); g.add(Hit(14, 2)); assertEquals("A", g.winner?.let { g.names[it] }); s.syncGame(g)
        assertEquals(0.0, s.summarize(b.id, StatsPeriod.GAME).bestLegAvg); assertTrue(s.summarize(a.id, StatsPeriod.GAME).bestLegAvg > 150)
    }

    @Test fun deletedStatisticsStayDeleted() {
        val s = StatsStore(); val a = s.addProfile("A")!!; val g = Game(listOf("A"), 40, true, profileIds = listOf(a.id)); g.add(Hit(20, 2))
        assertTrue(s.syncGame(g)); s.deleteProfile(a.id, true); s.syncGame(g); assertEquals(0, s.records.size)
    }

    @Test fun aBrowserIsLetInByThePhone() {
        val asked = java.util.concurrent.LinkedBlockingQueue<MonitorServer.Pairing>()
        val s = MonitorServer(0, "123456", object : MonitorServer.Source {
            override fun state() = "{}"; override fun frame(): ByteArray? = null; override fun speech(id: Int): ByteArray? = null; override fun page() = ByteArray(0)
            override fun pairing(p: MonitorServer.Pairing) { asked += p }
        })
        s.start()
        fun call(path: String, post: Boolean = false, host: String = "zyklop.local:8080"): String = java.net.Socket("127.0.0.1", s.localPort).use { c ->
            c.getOutputStream().write("${if (post) "POST" else "GET"} $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: Mozilla/5.0 (X11; Linux x86_64)\r\n\r\n".toByteArray()); String(c.getInputStream().readBytes()) }
        fun token(r: String) = Regex("\"token\":\"([0-9a-f]{32})\"").find(r)!!.groupValues[1]
        try {
            assertTrue("/pair" in call("/")); assertFalse("123456" in call("/"))
            assertTrue(call("/pair", true, "evil.example:8080").startsWith("HTTP/1.1 403"))
            val r = call("/pair", true); val p = asked.poll()!!; assertEquals("Linux", p.device); assertTrue("\"number\":${p.number}" in r)
            assertTrue("wait" in call("/pair/${token(r)}")); assertTrue("late" in call("/pair/${"0".repeat(32)}"))
            p.allowed = true; assertFalse("123456" in call("/pair/wrong")); assertTrue("\"code\":\"123456\"" in call("/pair/${token(r)}")); assertTrue("late" in call("/pair/${token(r)}"))
            val t = token(call("/pair", true)); asked.poll()!!.allowed = false
            assertTrue("\"no\"" in call("/pair/$t")); assertTrue("\"no\"" in call("/pair", true)); assertEquals(0, asked.size) // not again at once
        } finally { s.stop() }
    }

    @Test fun theNameIsAnswered() {
        val ip = java.net.InetAddress.getByName("192.168.1.7") as java.net.Inet4Address; val other = java.net.InetAddress.getByName("192.168.1.8") as java.net.Inet4Address
        val q = Mdns.question("ZYKLOP.local"); val a = Mdns.answer(q, "zyklop.local", ip, false)!!
        assertFalse(Mdns.claimedByOther(a, "zyklop.local", ip)); assertTrue(Mdns.claimedByOther(a, "zyklop.local", other)); assertFalse(Mdns.claimedByOther(a, "zyklop-2.local", other))
        assertNull(Mdns.answer(Mdns.question("drucker.local"), "zyklop.local", ip, false)); assertNull(Mdns.answer(a, "zyklop.local", ip, false))
        assertNotNull(Mdns.answer(q, "zyklop.local", ip, true)); assertNull(Mdns.answer(ByteArray(13) { -1 }, "zyklop.local", ip, false))
    }

    @Test fun setupChangesDoNotMixUpARunningGame() {
        val a = PlayerSlot("p1", "Anna"); val b = PlayerSlot(null, "Gast 2"); val c = PlayerSlot(null, "Gast 3")
        fun game() = Game(listOf("Anna", "Gast 2", "Gast 3"), 501, true, profileIds = listOf("p1", null, null))
        val old = listOf(a, b, c)
        fun after(new: List<PlayerSlot>, from: List<PlayerSlot> = old) = game().apply { renameGuests(from, new) }.names.toList()
        val same = listOf("Anna", "Gast 2", "Gast 3")
        assertEquals(same, after(listOf(c, b, a))); assertEquals(same, after(listOf(b, c))); assertEquals(same, after(listOf(PlayerSlot("p2", "Ben"), b, c)))
        assertEquals(listOf("Anna", "Tom", "Gast 3"), after(listOf(a, PlayerSlot(null, "Tom"), c)))
        assertEquals(listOf("Anna", "Gast 2", "Eva"), after(listOf(PlayerSlot(null, "Eva"), b, a), listOf(c, b, a)))
    }

    @Test fun reportsAndImportsAreSafe() {
        assertEquals("GET http://<address> x /<code>/state", AppLog.anonymous("GET http://192.168.0.6:8080/123456 x /123456/state"))
        assertFalse(StatsStore().importJson("[".repeat(100_000), true).ok)
    }

    @Test fun firstNameFromAccount() {
        assertEquals(listOf("Anna", "Anna", "Anna", "Tom", ""), listOf("anna.berg@example.com", "anna80@example.com", "Anna Berg", "1_tom@example.com", "123@example.com").map { firstName(it) })
    }

    @Test fun callsOnlyWhatIsWanted() {
        val g = Game(listOf("Anna", "Tom"), 501, true); val all = Call.entries.toSet()
        fun say(on: Set<Call>, i: Int = g.turn.darts.size - 1) = Caller(on, false).dart(g, i)
        g.add(Hit(5, 1)); assertEquals("5", say(all)); assertEquals("", say(setOf(Call.SUM)))
        g.add(Hit(20, 3)); assertEquals("Triple 20", say(all)); g.add(Hit(1, 1))
        assertEquals("1, zusammen 66, Rest 435", say(all)); assertEquals("66", say(setOf(Call.SUM))); assertEquals("1", say(setOf(Call.DART))); assertEquals("", say(emptySet()))
        g.next(); assertEquals("Tom ist dran", Caller(all, false).turn(g)); assertEquals("", Caller(all - Call.PLAYER, false).turn(g))
        val f = Game(listOf("Anna"), 40, true); assertEquals("Anna, 40 Rest", Caller(all, false).turn(f)); assertEquals("you require 40", Caller(setOf(Call.CHECKOUT), true).turn(f))
        f.add(Hit(20, 1)); f.add(Hit(19, 1)); assertEquals("19, Überworfen", Caller(all, false).dart(f, 1))
        f.replace(1, Hit(10, 2)); assertEquals("Spiel gewonnen, Anna!", Caller(all, false).dart(f, 1)); assertEquals("Double 10", Caller(setOf(Call.DART), false).dart(f, 1))
    }

    @Test fun browserChangesSettingsOnlyWithCodeAndValidValues() {
        var now = Settings(listOf("A"), 501, true, setOf(Call.DART), false, false, true, 1f, false, true, false)
        val s = MonitorServer(0, "1234", object : MonitorServer.Source {
            override fun state() = "{}"; override fun frame(): ByteArray? = null; override fun speech(id: Int): ByteArray? = null; override fun page() = ByteArray(0)
            override fun settings() = now.json()
            override fun change(key: String, value: String) = now.with(key, value)?.let { now = it; true } ?: false
        })
        s.start()
        fun post(path: String, body: String) = (URI("http://127.0.0.1:${s.localPort}/$path").toURL().openConnection() as java.net.HttpURLConnection).run { requestMethod = "POST"; doOutput = true; outputStream.use { it.write(body.toByteArray()) }; responseCode }
        try {
            assertEquals(200, post("1234/set/names", "Jörg\nEva \"x\"")); assertEquals(listOf("Jörg", "Eva \"x\""), now.names)
            assertEquals(200, post("1234/set/call.sum", "1")); assertEquals(setOf(Call.DART, Call.SUM), now.calls)
            assertEquals(404, post("9999/set/start", "301")); assertEquals(400, post("1234/set/start", "7")); assertEquals(400, post("1234/set/other", "1")); assertEquals(501, now.start)
        } finally { s.stop() }
    }

    @Test fun gameSurvivesRestart() {
        val g = Game(listOf("Anna", "Tom"), 501, true); g.add(Hit(20, 3)); g.add(Hit.MISS); g.add(Hit(25, 2)); g.next(); g.add(Hit(19, 1))
        val n = Game.load(g.save())!!
        assertEquals(g.save(), n.save()); assertEquals(listOf(391, 482), listOf(n.rest(0), n.rest(1))); assertEquals(1, n.player); assertEquals(g.average(0), n.average(0))
        assertNull(Game.load("")); assertNull(Game.load("501\n1\n5:\nAnna")); assertEquals("", Game.load(Game(listOf("A"), 301, false).save())!!.turn.darts.joinToString())
    }

    @Test fun typedDarts() {
        assertEquals(listOf("12", "D18", "T20", "25", "BULL", "BULL", "0"), listOf("12", " d 18", "t20", "25", "50", "bull", "0").map { Hit.parse(it)!!.label })
        assertEquals(listOf<Hit?>(null, null, null, null), listOf("", "21", "T25", "x").map { Hit.parse(it) })
    }

    @Test fun blackFields() {
        fun at(r: Double, n: Int) = Board.isBlack(Board.polar(r, Board.ORDER.indexOf(n) * 18.0))
        assertTrue(at(50.0, 12) && at(130.0, 20)); assertFalse(at(50.0, 5) || at(165.0, 20) || at(102.0, 20) || at(5.0, 20) || at(180.0, 20))
    }

    @Test fun legsAndSetsFlowUndoAndPersistence() {
        val g = Game(listOf("Anna", "Ben"), 40, true, legsToWin = 2, setsToWin = 2)
        assertEquals(1, g.setNumber); assertEquals(1, g.legNumber); assertEquals(0, g.player)
        // Set 1, Leg 1: Anna wins
        assertTrue(g.add(Hit(20, 2)))
        assertEquals(0, g.legWinner); assertNull(g.setWinner); assertNull(g.winner)
        assertEquals(1, g.legsWon(0)); assertEquals(0, g.setsWon(0))
        assertEquals("Leg gewonnen, Anna!", Caller(Call.entries.toSet(), false).dart(g, 0))
        // Start Leg 2: Ben starts
        g.next()
        assertEquals(1, g.setNumber); assertEquals(2, g.legNumber); assertEquals(1, g.player); assertNull(g.legWinner)
        // Undo across leg boundary goes back to Anna's winning dart
        g.undo()
        assertEquals(1, g.legNumber); assertEquals(0, g.legWinner)
        g.next()
        // Set 1, Leg 2: Ben wins
        g.add(Hit(20, 2)); assertEquals(1, g.legWinner); assertEquals(1, g.legsWon(0)); assertEquals(1, g.legsWon(1))
        // Set 1, Leg 3: Anna starts and wins Set 1 (2:1)
        g.next(); assertEquals(0, g.player); assertEquals(3, g.legNumber)
        g.add(Hit(20, 2))
        assertEquals(0, g.legWinner); assertEquals(0, g.setWinner); assertNull(g.winner)
        assertEquals(1, g.setsWon(0)); assertEquals(0, g.setsWon(1))
        assertEquals(listOf(listOf(2, 1)), g.completedSets)
        assertEquals("Set gewonnen, Anna!", Caller(Call.entries.toSet(), false).dart(g, 0))
        // Start Set 2, Leg 1: Ben starts Set 2
        g.next()
        assertEquals(2, g.setNumber); assertEquals(1, g.legNumber); assertEquals(1, g.player)
        assertEquals(1, g.setsWon(0)); assertEquals(0, g.legsWon(0)); assertEquals(0, g.legsWon(1))
        assertEquals(listOf(listOf(2, 1)), g.completedSets)
        // Persistence round-trip preserves sets, legs, history, and legacy format still loads
        val loaded = Game.load(g.save())!!
        assertEquals(g.save(), loaded.save())
        assertEquals(2, loaded.legsToWin); assertEquals(2, loaded.setsToWin)
        assertEquals(2, loaded.setNumber); assertEquals(1, loaded.legNumber); assertEquals(1, loaded.player)
        assertEquals(1, loaded.setsWon(0)); assertEquals(listOf(listOf(2, 1)), loaded.completedSets)
        val legacy = Game.load("501\n1\n0:3x20/1:1x19\nAnna\nBen")!!
        assertEquals(1, legacy.legsToWin); assertEquals(1, legacy.setsToWin); assertEquals(441, legacy.rest(0))
        // Set 2: Anna wins 2:0 -> Match win
        g.next(); g.add(Hit(20, 2)); g.next(); g.add(Hit(20, 2))
        assertEquals(0, g.winner); assertEquals(2, g.setsWon(0))
        assertEquals(listOf(listOf(2, 1), listOf(2, 0)), g.completedSets)
        assertEquals("Spiel gewonnen, Anna!", Caller(Call.entries.toSet(), false).dart(g, 0))
        // Settings & JSON include legs and sets
        val s = Settings(listOf("Anna", "Ben"), 501, true, setOf(Call.DART), false, false, true, 1f, false, true, false)
        assertEquals(3, s.with("legs", "3")!!.legsToWin); assertEquals(2, s.with("sets", "2")!!.setsToWin)
        assertNull(s.with("legs", "0")); assertNull(s.with("sets", "99"))
        val state = Json.state(g, emptySet(), "ok", 1, pageVersion = 42)
        assertTrue("\"legsToWin\":2" in state && "\"setsToWin\":2" in state && "\"setHistory\":[[2,1],[2,0]]" in state && "\"page\":42" in state, state)
        g.rename(listOf("Lisa", "Max"))
        assertEquals(listOf("Lisa", "Max"), g.names)
    }

    @Test fun profilesStatsChartsAndBackup() {
        val store = StatsStore()
        val p1 = store.addProfile("Anna", "p1", 1000L)!!
        assertTrue(store.renameProfile("p1", "Anna B"))
        assertEquals("Anna B", store.profile("p1")!!.name)

        // Match: persistent profile Anna vs Guest ("Gast 1" -> profileId = null)
        val g = Game(listOf("Anna B", "Gast 1"), 301, true, legsToWin = 2, setsToWin = 1, profileIds = listOf(p1.id, null), matchId = "m1")
        // Unfinished leg must not be recorded
        g.add(Hit(20, 3)); g.add(Hit(20, 3)); g.add(Hit(20, 3)) // 180!
        assertFalse(store.syncGame(g, 1735732800000L))
        assertTrue(store.records.isEmpty())
        // Guest throws 3x1
        g.next(); repeat(3) { g.add(Hit(1, 1)) }
        // Anna finishes 121 in 3 darts (T20, T11, D14) -> 301 in 6 darts (avg 150.5, checkout 121, 1x180, 2x100+, 1x140+)
        g.next(); g.add(Hit(20, 3)); g.add(Hit(11, 3)); g.add(Hit(14, 2))
        assertEquals(0, g.legWinner)
        assertTrue(store.syncGame(g, 1735732800000L)) // 2025-01-01 (W01)
        assertEquals(1, store.records.size) // Guest excluded!
        val r = store.records.single()
        assertEquals("p1", r.profileId); assertEquals(6, r.darts); assertEquals(301, r.points)
        assertEquals(180, r.highestVisit); assertEquals(121, r.checkout); assertEquals(1, r.tons180); assertEquals(1, r.tons140); assertEquals(2, r.tons100)
        assertTrue(r.wonLeg); assertFalse(r.wonMatch)

        // Undo winning dart removes the leg record cleanly (no double-counting!)
        g.undo()
        assertNull(g.legWinner)
        assertTrue(store.syncGame(g, 1735732800000L))
        assertTrue(store.records.isEmpty())

        // Re-finish and check save/load preserves profileIds & matchId
        g.add(Hit(14, 2))
        assertTrue(store.syncGame(g, 1735732800000L))
        val restored = Game.load(g.save())!!
        assertEquals(listOf("p1", null), restored.profileIds)
        assertEquals("m1", restored.matchId)

        // Add a second match in another week & month to test weighted aggregation
        val g2 = Game(listOf("Anna B"), 501, true, profileIds = listOf(p1.id), matchId = "m2")
        // 300 in 9 darts + 201 in 6 darts -> 501 in 15 darts (avg 100.2)
        repeat(3) { g2.add(Hit(20, 3)); g2.add(Hit(20, 1)); g2.add(Hit(20, 1)); g2.next() } // 3 visits x 100 = 300 (9 darts)
        g2.add(Hit(20, 3)); g2.add(Hit(20, 3)); g2.add(Hit(15, 1)); g2.next() // 135 (12 darts, rest 66)
        g2.add(Hit(16, 1)); g2.add(Hit(25, 2)) // 66 in 2 darts -> total 14 darts!
        assertEquals(0, g2.winner)
        val febTs = 1739620800000L // 2025-02-15
        assertTrue(store.syncGame(g2, febTs))

        val monthly = store.summarize("p1", StatsPeriod.MONTH, zone = java.time.ZoneOffset.UTC)
        assertEquals(2, monthly.legs); assertEquals(2, monthly.wins); assertEquals(1, monthly.matchWins)
        assertEquals((301 + 501) * 3.0 / (6 + 14), monthly.avg, 0.01) // weighted average!
        assertEquals(2, monthly.series.size)
        assertEquals(listOf("01/25", "02/25"), monthly.series.map { it.label })

        val only501 = store.summarize("p1", StatsPeriod.WEEK, startFilter = 501, zone = java.time.ZoneOffset.UTC)
        assertEquals(1, only501.legs); assertEquals(501 * 3.0 / 14, only501.avg, 0.01)

        // CSV export contains header + 2 data rows
        val csvLines = store.toCsv(java.time.ZoneOffset.UTC).trim().lines()
        assertEquals(3, csvLines.size)
        assertTrue(csvLines[0].startsWith("date,matchId,"))

        // JSON backup export + strict validation + merge & replace
        val backup = store.backupJson("""{"start":501}""")
        val other = StatsStore()
        assertFalse(other.importJson("{broken", true).ok)
        assertFalse(other.importJson("""{"schemaVersion":99,"profiles":[],"records":[]}""", true).ok)
        val res1 = other.importJson(backup, merge = true)
        assertTrue(res1.ok); assertEquals(1, res1.profilesImported); assertEquals(2, res1.recordsImported)
        assertEquals(501L, res1.settings?.get("start"))
        // Re-importing with merge creates 0 duplicates
        val res2 = other.importJson(backup, merge = true)
        assertTrue(res2.ok); assertEquals(0, res2.profilesImported); assertEquals(0, res2.recordsImported)
        assertEquals(2, other.records.size)
        // Replace restores exact state
        other.addProfile("Temp", "tmp")
        val res3 = other.importJson(backup, merge = false)
        assertTrue(res3.ok); assertEquals(1, other.profiles.size); assertEquals(2, other.records.size)
    }

    @Test fun aroundTheClockMode() {
        val g = Game(listOf("Anna", "Ben"), 501, true, mode = GameMode.CLOCK)
        assertEquals(1, g.clockTarget(0)); assertEquals("1", g.clockTargetLabel(0))
        // Anna hits 1, misses 2 (hits 5), hits 2
        g.add(Hit(1, 1)); g.add(Hit(5, 1)); g.add(Hit(2, 2))
        assertEquals(3, g.clockTarget(0)); assertEquals(2, g.clockProgress(0))
        // Fast-forward Anna through 3..20
        for (n in 3..20) { if (g.turnDone) { g.next(); g.next() }; g.add(Hit(n, 1)) }
        assertEquals(25, g.clockTarget(0)); assertEquals("BULL", g.clockTargetLabel(0)); assertNull(g.winner)
        // Save/load preserves CLOCK mode and progress
        val loaded = Game.load(g.save())!!
        assertEquals(GameMode.CLOCK, loaded.mode); assertEquals(25, loaded.clockTarget(0))
        // Hit Bull -> win!
        if (g.turnDone) { g.next(); g.next() }
        g.add(Hit(25, 1))
        assertEquals(0, g.winner); assertEquals("✓", g.clockTargetLabel(0))
        g.undo()
        assertNull(g.winner); assertEquals(25, g.clockTarget(0))
        val st = Json.state(g, emptySet(), "ok", 1)
        assertTrue("\"mode\":\"clock\"" in st && "\"targetLabel\":\"BULL\"" in st, st)
    }

    @Test fun cricketMode() {
        val g = Game(listOf("Anna", "Ben"), 501, true, mode = GameMode.CRICKET)
        // Anna hits T20 (closes 20) + D20 (40 points since Ben hasn't closed 20) + S19 (1 mark on 19)
        g.add(Hit(20, 3)); g.add(Hit(20, 2)); g.add(Hit(19, 1))
        assertEquals(listOf(3, 1, 0, 0, 0, 0, 0), g.cricketMarks(0).toList())
        assertEquals(40, g.cricketPoints(0))
        // Ben closes 20 (T20) and hits 20 again -> 0 points because Anna already closed 20!
        g.next(); g.add(Hit(20, 3)); g.add(Hit(20, 1))
        assertEquals(0, g.cricketPoints(1)); assertTrue(g.cricketClosedByAll(0))
        // Ben closes 19..15 & Bull, still behind on points (0 < 40) -> no win yet!
        g.add(Hit(19, 3)); g.next(); g.next()
        g.add(Hit(18, 3)); g.add(Hit(17, 3)); g.add(Hit(16, 3)); g.next(); g.next()
        g.add(Hit(15, 3)); g.add(Hit(25, 2)); g.add(Hit(25, 1))
        assertTrue(g.cricketMarks(1).all { it == 3 })
        assertNull(g.winner) // Ben has 0 pts < Anna's 40 pts
        // Ben scores 3x18 = 54 points (Anna hasn't closed 18) -> 54 >= 40 -> Ben wins!
        g.next(); g.next(); g.add(Hit(18, 3))
        assertEquals(54, g.cricketPoints(1)); assertEquals(1, g.winner)
        // Save/load preserves Cricket mode, marks and points
        val loaded = Game.load(g.save())!!
        assertEquals(GameMode.CRICKET, loaded.mode); assertEquals(54, loaded.cricketPoints(1)); assertEquals(1, loaded.winner)
        // Undo reverses win cleanly
        g.undo()
        assertNull(g.winner); assertEquals(0, g.cricketPoints(1))
        val st = Json.state(g, emptySet(), "ok", 1)
        assertTrue("\"mode\":\"cricket\"" in st && "\"marks\":[" in st, st)
        val cfg = Settings(listOf("Anna"), 501, true, setOf(Call.DART), false, false, true, 1f, false, true, false)
        assertEquals(GameMode.CRICKET, cfg.with("gameType", "cricket")!!.mode)
        assertEquals(GameMode.X01 to 301, cfg.with("gameType", "cricket")!!.with("gameType", "301")!!.let { it.mode to it.start })
        AppLog.log("Test", "hello log")
        assertTrue("hello log" in AppLog.dump())
        assertTrue(AppLog.githubIssueUrl().startsWith("https://github.com/diver80/zyklop-darts/issues/new?"))
    }
}
