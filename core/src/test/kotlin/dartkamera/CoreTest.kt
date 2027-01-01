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
            assertFails { URI("$base/9999/state").toURL().readText() }; assertFails { URI("$base/").toURL().readText() }
        } finally { s.stop() }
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
}
