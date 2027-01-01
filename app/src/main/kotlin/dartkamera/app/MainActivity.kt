package dartkamera.app

import android.Manifest
import android.accounts.AccountManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.os.Bundle
import android.os.SystemClock
import dartkamera.AppLog
import android.util.Range
import android.util.Size
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import android.hardware.camera2.CaptureRequest
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import dartkamera.Pt
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import java.io.File
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private lateinit var c: Controller
    private val cameraThread = Executors.newSingleThreadExecutor()
    private var camera by mutableStateOf<Camera?>(null)
    private var stopped = false
    private var allowed by mutableStateOf(false)
    @Volatile private var demo = false
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        if (it) startCamera()
        // After a second refusal Android no longer asks, so the way leads through the settings.
        else if (pressed && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            Toast.makeText(this, c.t("Bitte unter „Berechtigungen“ die Kamera erlauben", "Please allow the camera under “Permissions”"), Toast.LENGTH_LONG).show()
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
        }
        pressed = false
    }
    private var pressed = false

    /** Android only tells an app the account the user picks in the system dialog, so no permission is needed. */
    private val pickAccount = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.let { c.nameFromAccount(it) }
    }
    private fun myName() = try { pickAccount.launch(AccountManager.newChooseAccountIntent(null, null, null, null, null, null, null)) }
        catch (e: android.content.ActivityNotFoundException) { Toast.makeText(this, c.t("Kein Konto gefunden", "No account found"), Toast.LENGTH_LONG).show() }

    private var pendingImportMerge = true
    private val exportJsonLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(c.exportBackupJson().toByteArray()) } }
            .onSuccess { Toast.makeText(this, c.t("Backup gespeichert", "Backup saved"), Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(this, c.t("Export fehlgeschlagen", "Export failed") + ": ${it.message}", Toast.LENGTH_LONG).show() }
    }
    private val exportCsvLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri ?: return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(c.exportStatsCsv().toByteArray()) } }
            .onSuccess { Toast.makeText(this, c.t("CSV gespeichert", "CSV saved"), Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(this, c.t("Export fehlgeschlagen", "Export failed") + ": ${it.message}", Toast.LENGTH_LONG).show() }
    }
    private val exportLogLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri ?: return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(c.exportLogText().toByteArray()) } }
            .onSuccess { Toast.makeText(this, c.t("Log gespeichert", "Log saved"), Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(this, c.t("Log-Export fehlgeschlagen", "Log export failed") + ": ${it.message}", Toast.LENGTH_LONG).show() }
    }
    private val importJsonLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        val text = runCatching { contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }.getOrNull()
        if (text == null) { Toast.makeText(this, c.t("Datei konnte nicht gelesen werden", "Could not read file"), Toast.LENGTH_LONG).show(); return@registerForActivityResult }
        val (ok, _) = c.importBackupJson(text, pendingImportMerge)
        Toast.makeText(this, if (ok) c.t("Backup importiert", "Backup imported") else c.t("Ungültige Backup-Datei", "Invalid backup file"), Toast.LENGTH_LONG).show()
    }
    private fun exportJson() = exportJsonLauncher.launch("zyklop-darts-backup.json")
    private fun exportCsv() = exportCsvLauncher.launch("zyklop-darts-stats.csv")
    private fun exportLog() = exportLogLauncher.launch("zyklop-darts-log.txt")
    private fun openGithubIssue() = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.githubIssueUrl()))) }
        .onFailure { Toast.makeText(this, c.t("Browser konnte nicht geöffnet werden", "Could not open browser"), Toast.LENGTH_SHORT).show() }
    private fun importJson(merge: Boolean) { pendingImportMerge = merge; importJsonLauncher.launch(arrayOf("application/json", "text/*", "*/*")) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingImportMerge = savedInstanceState?.getBoolean("merge") ?: true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        AppLog.deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · Zyklop v${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TIME})"
        AppLog.log("App", "onCreate")
        c = Controller(applicationContext)
        enableEdgeToEdge()
        // Test aids, only for a phone that is being developed on: other apps must not change the game or start recordings.
        val tests = Settings.Global.getInt(contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        if (tests) File(getExternalFilesDir(null), "rec").let { if (intent.getBooleanExtra("record", false)) it.mkdirs(); if (it.isDirectory) c.recordTo = it }
        if (tests && intent.hasExtra("light")) { c.light = intent.getBooleanExtra("light", false); c.save() }
        c.loadSaved(); if (tests) intent.getStringExtra("game")?.let { c.restore(it.replace("|", "\n")) }
        setContent { LaunchedEffect(camera, c.light) { camera?.let { c.hasLight = it.cameraInfo.hasFlashUnit(); if (c.hasLight) it.cameraControl.enableTorch(c.light) } }; Theme { Box(Modifier.fillMaxSize().background(ui.bg).safeDrawingPadding()) {
            when {
                c.calibrating -> CalibrateScreen(c, camera)
                c.showStats -> StatsScreen(c, ::exportJson, ::exportCsv, ::importJson, ::exportLog, ::openGithubIssue) { c.showStats = false }
                c.game == null -> SetupScreen(c, allowed, ::myName) { pressed = true; ask.launch(Manifest.permission.CAMERA) }
                else -> PlayScreen(c)
            }
            PairDialog(c)
        } } }
        if (tests && intent.getBooleanExtra("demo", false)) { allowed = true; playDemo() }
        else if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { allowed = true; startCamera() }
        else ask.launch(Manifest.permission.CAMERA)
    }

    override fun onStart() { super.onStart(); c.resumeMonitor(); if (stopped) c.cameraRestarted(); stopped = false }
    override fun onResume() { super.onResume(); c.resumeMonitor(); if (!allowed && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { allowed = true; startCamera() } }

    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putBoolean("merge", pendingImportMerge) }

    override fun onStop() { stopped = true; super.onStop() }

    override fun onDestroy() { demo = false; c.close(); cameraThread.shutdown(); super.onDestroy() }

    /** Test aid: plays pictures from the app's own folder instead of the camera. */
    private fun playDemo() {
        demo = true
        thread { while (demo) for (f in File(getExternalFilesDir(null), "demo").listFiles().orEmpty().sortedBy { it.name }) {
            val b = BitmapFactory.decodeFile(f.path) ?: continue
            repeat(intent.getIntExtra("frames", 30)) { if (demo) { c.onFrame(b); Thread.sleep(100) } }
        } }
    }

    /** The phone stands still: a moving lens would only shift the picture. Half the frame rate keeps the phone cool, so it stays fast. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun steady(b: ImageAnalysis.Builder) {
        Camera2Interop.Extender(b).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(15, 15)).setCaptureRequestOption(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val analysis = ImageAnalysis.Builder().also { steady(it) }.setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(Size(4080, 3072), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()).build()
                val cutter = Cutter()
                // Converting the large picture is costly, so the next one is only asked for when it is needed.
                analysis.setAnalyzer(cameraThread) { p ->
                    val began = SystemClock.elapsedRealtime()
                    val (b, crop) = cutter.cut(p, c.region)
                    c.onFrame(b, crop)
                    (c.frameGap - (SystemClock.elapsedRealtime() - began)).let { if (it > 0) Thread.sleep(it) }
                    p.close()
                    val r = display?.rotation; if (r != null && r != analysis.targetRotation) runOnUiThread { analysis.targetRotation = r }
                }
                val p = future.get(); p.unbindAll()
                val cam = p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, analysis); camera = cam
                cam.cameraInfo.zoomState.value?.let { z ->
                    val maxZ = minOf(4f, z.maxZoomRatio)
                    runOnUiThread { c.minZoom = z.minZoomRatio; c.maxZoom = maxZ }
                    if (c.zoom > z.minZoomRatio) cam.cameraControl.setZoomRatio(c.zoom.coerceIn(z.minZoomRatio, maxZ))
                }
                c.onZoom = { r -> runOnUiThread { cam.cameraControl.setZoomRatio(r.coerceIn(c.minZoom, maxOf(c.minZoom, c.maxZoom))) } }
                c.onBoard = { m ->
                    // The factory expects the picture as the sensor delivers it.
                    val q = when (cam.cameraInfo.getSensorRotationDegrees(analysis.targetRotation)) { 90 -> Pt(m.y, 1 - m.x); 180 -> Pt(1 - m.x, 1 - m.y); 270 -> Pt(1 - m.y, m.x); else -> m }
                    val at = SurfaceOrientedMeteringPointFactory(1f, 1f, analysis).createPoint(q.x.toFloat(), q.y.toFloat(), 0.2f)
                    cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(at).disableAutoCancel().build())
                }
            } catch (e: Exception) { Toast.makeText(this, c.t("Kamera konnte nicht starten", "Camera could not start") + ": ${e.message}", Toast.LENGTH_LONG).show() }
        }, mainExecutor)
    }
}
