package dev.xppocket

import android.graphics.Bitmap
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

class MainActivity : ComponentActivity() {
    private val vm by lazy { Vm(applicationContext) }
    private val input = Channel<() -> Unit>(64)
    private val visible = mutableStateOf(false)
    @Volatile private var acceptsKeys = false
    override fun onResume() { super.onResume(); visible.value = true }
    override fun onPause() { visible.value = false; acceptsKeys = false; super.onPause() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xff194fa0))) { Dashboard() } }
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = when (event.keyCode) {
            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('a' + (event.keyCode - KeyEvent.KEYCODE_A)).toString()
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> (event.keyCode - KeyEvent.KEYCODE_0).toString()
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> "f${event.keyCode - KeyEvent.KEYCODE_F1 + 1}"
            KeyEvent.KEYCODE_ENTER -> "ret"
            KeyEvent.KEYCODE_DEL -> "backspace"
            KeyEvent.KEYCODE_SPACE -> "spc"
            KeyEvent.KEYCODE_ESCAPE -> "esc"
            KeyEvent.KEYCODE_TAB -> "tab"
            KeyEvent.KEYCODE_DPAD_UP -> "up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "down"
            KeyEvent.KEYCODE_DPAD_LEFT -> "left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
            else -> null
        }
        if (acceptsKeys && code != null) {
            if (event.action == KeyEvent.ACTION_DOWN) input.trySend { vm.key(code) }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    @Composable private fun Dashboard() {
        val scope = rememberCoroutineScope()
        var message by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var running by remember { mutableStateOf(false) }
        var bitmap by remember { mutableStateOf<Bitmap?>(null) }
        var ram by remember { mutableStateOf(vm.savedRam().toString()) }
        var size by remember { mutableStateOf("8") }
        var digest by remember { mutableStateOf("") }
        var full by remember { mutableStateOf(false) }
        fun work(action: () -> String) {
            if (busy) return
            busy = true
            scope.launch {
                try { message = withContext(Dispatchers.IO) { action() } }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { message = e.message ?: "Operation failed." }
                finally { busy = false }
            }
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) { val expected = digest.trim(); work { "Imported SHA-256: ${vm.importIso(uri, expected)}" } }
        }
        LaunchedEffect(visible.value) {
            if (!visible.value) return@LaunchedEffect
            launch {
                for (action in input) try { withContext(Dispatchers.IO) { action() } }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { message = e.message ?: "Input failed." }
            }
            var failures = 0
            while (true) {
                val alive = withContext(Dispatchers.IO) { vm.running() }
                if (running && !alive) message = "QEMU exited. See qemu.log for diagnostics."
                running = alive
                acceptsKeys = alive && visible.value
                if (alive) {
                    try { bitmap = withContext(Dispatchers.IO) { vm.capture() }; failures = 0 }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { if (++failures == 5) message = "Display unavailable: ${e.message}" }
                } else { bitmap = null; full = false; failures = 0 }
                delay(150)
            }
        }
        Column(Modifier.fillMaxSize().background(Color(0xffedf4ff)).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!full) {
                Text("XP Pocket", style = MaterialTheme.typography.headlineLarge)
                Text("Windows XP Professional SP3 • x86 / QEMU TCG")
                Text(if (running) "VM running" else "VM offline")
                if (!vm.engineAvailable()) Text("ARM64 native QEMU runtime not packaged. See the build guide.")
                if (vm.disk.exists()) Text("QCOW2 file: ${vm.disk.length() / 1048576} MiB")
                if (vm.iso.exists()) Text("Installation ISO stored\nSHA-256: ${vm.installedMediaDigest}")
                if (!running && !vm.iso.exists()) {
                    Text("Select your legally obtained Windows XP Professional SP3 x86 ISO. No Windows media is included.")
                    OutlinedTextField(digest, { digest = it }, label = { Text("Trusted SHA-256 (optional)") }, singleLine = true)
                    Button({ picker.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Import ISO") }
                }
                if (!running && !vm.disk.exists()) {
                    OutlinedTextField(size, { size = it }, label = { Text("Virtual disk size (4–64 GiB)") }, singleLine = true)
                    Button({ val gib = size.toIntOrNull() ?: 0; work { vm.createDisk(gib); "QCOW2 disk created." } }, enabled = !busy && vm.iso.exists() && vm.engineAvailable()) { Text("Create disk") }
                }
                if (!running && vm.disk.exists()) {
                    OutlinedTextField(ram, { ram = it }, label = { Text("Guest RAM (MiB)") }, singleLine = true)
                    Button({ val value = ram.toIntOrNull() ?: 0; work { vm.start(value, true); "Starting from ISO once." } }, enabled = !busy && vm.iso.exists()) { Text("Boot installer") }
                    Button({ val value = ram.toIntOrNull() ?: 0; work { vm.start(value, false); "Starting from hard disk." } }, enabled = !busy) { Text("Boot hard disk") }
                }
            }
            if (running) {
                bitmap?.let { frame ->
                    val image = remember(frame) { frame.asImageBitmap() }
                    Image(image, "Live guest VGA display", Modifier.fillMaxWidth().aspectRatio(frame.width.toFloat() / frame.height)
                        .pointerInput(Unit) { detectTapGestures { input.trySend { vm.pointer(0, 0, true) } } }
                        .pointerInput(Unit) { detectDragGestures { change, delta -> change.consume(); input.trySend { vm.pointer(delta.x.toInt(), delta.y.toInt(), false) } } })
                }
                Text("Drag to move the PS/2 pointer; tap to click at its current position.")
                Button({ full = !full }) { Text(if (full) "Show dashboard" else "Expand display") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, key) in listOf("Enter" to "ret", "Esc" to "esc", "F8" to "f8")) {
                        OutlinedButton({ input.trySend { vm.key(key) } }) { Text(label) }
                    }
                }
                Button({ work { vm.command("system_powerdown"); "Power button sent. Wait for Windows to shut down." } }, enabled = !busy) { Text("Request shutdown") }
                Button({ work { vm.command("system_reset"); "Reset sent." } }, enabled = !busy) { Text("Reset (unsaved work may be lost)") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotEmpty()) Text(message)
        }
    }
}
