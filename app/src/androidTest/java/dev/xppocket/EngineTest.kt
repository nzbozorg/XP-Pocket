package dev.xppocket

import android.graphics.Color
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EngineTest {
    @Test fun biosDiagnosticKeyboardAndPersistentDisk() {
        val test = InstrumentationRegistry.getInstrumentation()
        val context = test.targetContext
        assertTrue(Build.SUPPORTED_ABIS.contains("arm64-v8a"))
        val root = File(context.noBackupFilesDir, "diag")
        // This directory is never used for a user's VM.
        check(root.deleteRecursively())
        val vm = Vm(context, diagnostic = true)
        assertTrue("Missing packaged QEMU", vm.engineAvailable())
        val fixture = File(context.cacheDir, "xp-pocket-diagnostic.iso")
        try {
            test.context.assets.open("diagnostic.iso").use { input -> fixture.outputStream().use { input.copyTo(it) } }
            vm.importIso(Uri.fromFile(fixture), "")
            vm.createDisk(4)
            fun waitForStripe(evidence: String, predicate: (Int) -> Boolean) {
                val deadline = SystemClock.elapsedRealtime() + 30_000
                var last = "no frame"
                while (SystemClock.elapsedRealtime() < deadline) {
                    assertTrue("QEMU exited: ${root.listFiles { file -> file.name.startsWith("qemu-") && file.extension == "log" }?.joinToString { it.readText() }}", vm.running())
                    val frame = runCatching { vm.capture() }.onFailure { last = it.toString() }.getOrNull()
                    if (frame != null) {
                        val pixel = frame.getPixel(frame.width - 2, 2)
                        last = "pixel ${Integer.toHexString(pixel)}"
                        if (predicate(pixel)) {
                            try { File(root, "$evidence.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                            finally { frame.recycle() }
                            return
                        }
                        frame.recycle()
                    }
                    SystemClock.sleep(150)
                }
                fail("Expected diagnostic VGA stripe, last seen $last")
            }
            fun blue(pixel: Int) = Color.blue(pixel) > 80 && Color.red(pixel) < 30
            fun green(pixel: Int) = Color.green(pixel) > 80 && Color.red(pixel) < 30
            vm.start(128, true)
            waitForStripe("01-boot") { blue(it) && !green(it) }
            File(root, "qmp-version.json").writeText(vm.command("query-version").toString(2))
            vm.key("w")
            waitForStripe("02-key-and-write") { green(it) && !blue(it) }
            vm.quitAndWait()
            assertTrue(File(root, "guest-1.log").readText().contains("Disk marker written"))
            vm.start(128, true)
            waitForStripe("03-persisted") { green(it) && blue(it) }
            vm.quitAndWait()
            assertTrue(File(root, "guest-2.log").readText().contains("Disk marker survived restart"))
        } finally {
            runCatching { vm.quitAndWait() }
            fixture.delete()
        }
    }
}
