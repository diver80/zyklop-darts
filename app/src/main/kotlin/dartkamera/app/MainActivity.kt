package dartkamera.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Bundle
import android.util.Size
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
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
    private var allowed by mutableStateOf(false)
    @Volatile private var demo = false
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; if (it) startCamera() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        c = Controller(applicationContext)
        enableEdgeToEdge()
        setContent { Theme { Box(Modifier.fillMaxSize().background(ui.bg).safeDrawingPadding()) { if (c.calibrating) CalibrateScreen(c, camera) else if (c.game == null) SetupScreen(c, allowed) { ask.launch(Manifest.permission.CAMERA) } else PlayScreen(c) } } }
        if (intent.getBooleanExtra("demo", false)) { allowed = true; playDemo() }
        else if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { allowed = true; startCamera() }
        else ask.launch(Manifest.permission.CAMERA)
    }

    override fun onDestroy() { demo = false; c.close(); cameraThread.shutdown(); super.onDestroy() }

    /** Test aid: plays pictures from the app's own folder instead of the camera. */
    private fun playDemo() {
        demo = true
        thread { while (demo) for (f in File(getExternalFilesDir(null), "demo").listFiles().orEmpty().sortedBy { it.name }) {
            val b = BitmapFactory.decodeFile(f.path) ?: continue
            repeat(intent.getIntExtra("frames", 30)) { if (demo) { c.onFrame(b); Thread.sleep(100) } }
        } }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val analysis = ImageAnalysis.Builder().setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()).build()
                var shown = 0L
                analysis.setAnalyzer(cameraThread) { p ->
                    val now = System.currentTimeMillis()
                    if (now - shown >= 90) {
                        shown = now
                        val b = p.toBitmap(); val deg = p.imageInfo.rotationDegrees
                        c.onFrame(if (deg == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true))
                    }
                    p.close()
                    val r = display?.rotation; if (r != null && r != analysis.targetRotation) runOnUiThread { analysis.targetRotation = r }
                }
                val p = future.get(); p.unbindAll()
                camera = p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, analysis)
            } catch (e: Exception) { Toast.makeText(this, c.t("Kamera konnte nicht starten", "Camera could not start") + ": ${e.message}", Toast.LENGTH_LONG).show() }
        }, mainExecutor)
    }
}
