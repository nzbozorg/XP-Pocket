package dev.xppocket

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class Vm(private val context: Context, private val diagnostic: Boolean = false) {
    private val root = File(context.noBackupFilesDir, if (diagnostic) "diag" else "vm").apply { mkdirs() }
    val disk = File(root, "xp.qcow2")
    val iso = File(root, "install.iso")
    private val frame = File(root, "frame.png")
    private val prefs = context.getSharedPreferences(if (diagnostic) "diag" else "vm", Context.MODE_PRIVATE)
    val installedMediaDigest: String get() = prefs.getString("sha256", "") ?: ""
    private var launchNumber = 0
    private var process: Process? = null
    @Volatile private var monitor: String? = null
    private val manager = context.getSystemService(ActivityManager::class.java)
    fun memoryLimit(): Int {
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return if (info.lowMemory) 0 else minOf(1024L, info.totalMem / 4 / 1048576,
            (info.availMem - info.threshold).coerceAtLeast(0) / 2 / 1048576).toInt()
    }
    @Synchronized fun running() = process?.isAlive == true
    private fun binary(name: String) = File(context.applicationInfo.nativeLibraryDir, "lib$name.so")
    fun engineAvailable() = binary("qemu-system-i386").canExecute() && binary("qemu-img").canExecute()
    @Synchronized fun importIso(uri: Uri, trustedDigest: String): String {
        check(!running() && !iso.exists()) { "An ISO is already stored or the VM is running." }
        require(trustedDigest.isEmpty() || trustedDigest.matches(Regex("[0-9a-fA-F]{64}"))) { "Enter a 64-digit SHA-256 or leave it blank." }
        val temp = File(root, "import.part")
        val hash = MessageDigest.getInstance("SHA-256")
        try {
            val limit = minOf(1024L * 1024 * 1024, root.usableSpace - 256L * 1024 * 1024)
            require(limit > 0) { "Not enough free storage." }
            checkNotNull(context.contentResolver.openInputStream(uri)) { "Cannot read selected file." }.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= limit) { "ISO exceeds the import size or available storage." }
                        output.write(buffer, 0, n); hash.update(buffer, 0, n)
                    }
                    output.fd.sync()
                }
            }
            RandomAccessFile(temp, "r").use { file ->
                val header = ByteArray(32)
                var primary = false
                var boot = false
                for (sector in 16..63) {
                    if (file.length() < sector * 2048L + header.size) break
                    file.seek(sector * 2048L); file.readFully(header)
                    if (String(header, 1, 5, Charsets.US_ASCII) != "CD001" || header[6].toInt() != 1) break
                    when (header[0].toInt() and 255) {
                        0 -> boot = String(header, 7, 23, Charsets.US_ASCII) == "EL TORITO SPECIFICATION"
                        1 -> primary = true
                        255 -> break
                    }
                }
                require(primary && boot) { "Expected ISO 9660 media with an El Torito boot descriptor." }
            }
            val digest = hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            require(trustedDigest.isEmpty() || digest.equals(trustedDigest, true)) { "SHA-256 mismatch." }
            check(temp.renameTo(iso)) { "Could not publish imported ISO." }
            prefs.edit().putString("sha256", digest).commit()
            return digest
        } finally { temp.delete() }
    }
    @Synchronized fun createDisk(gib: Int) {
        require(gib in 4..64)
        check(!running() && !disk.exists()) { "A disk already exists." }
        check(engineAvailable()) { "Native QEMU engine is not packaged." }
        val temp = File(root, "create.part")
        try {
            val job = ProcessBuilder(binary("qemu-img").path, "create", "-f", "qcow2", temp.path, "${gib}G")
                .directory(root).redirectErrorStream(true).redirectOutput(File(root, "disk.log")).start()
            if (!job.waitFor(15, TimeUnit.SECONDS)) { job.destroyForcibly().waitFor(); error("Disk creation timed out.") }
            check(job.exitValue() == 0 && !disk.exists() && temp.renameTo(disk)) { "Disk creation failed; see disk.log." }
        } finally { temp.delete() }
    }
    @Synchronized fun start(ram: Int, installer: Boolean) {
        check(!running() && disk.isFile && (!installer || iso.isFile)) { "VM already running or required media missing." }
        check(engineAvailable()) { "Native QEMU engine is not packaged." }
        require(ram in 128..memoryLimit()) { "Insufficient memory for $ram MiB guest RAM." }
        val firmware = File(root, "firmware").apply { mkdirs() }
        val assets = context.assets.list("firmware").orEmpty()
        check("bios-256k.bin" in assets && "vgabios-stdvga.bin" in assets) { "QEMU firmware is not packaged." }
        assets.forEach { name -> context.assets.open("firmware/$name").use { input -> File(firmware, name).outputStream().use { input.copyTo(it) } } }
        val socket = File(root, "qmp.sock").also { it.delete() }.path
        val serial = if (diagnostic) "file:${File(root, "guest-${++launchNumber}.log").path}" else "none"
        val args = mutableListOf(binary("qemu-system-i386").path, "-L", firmware.path,
            "-machine", "pc", "-accel", "tcg,thread=single", "-cpu", "pentium3", "-smp", "1", "-m", "$ram",
            "-display", "none", "-vga", "std", "-serial", serial, "-parallel", "none", "-monitor", "none", "-nic", "none",
            "-qmp", "unix:$socket,server=on,wait=off",
            "-drive", "file=${disk.path},if=ide,index=0,format=qcow2",
            "-boot", if (installer) "order=c,once=d" else "order=c")
        if (installer) args += listOf("-drive", "file=${iso.path},if=ide,index=2,media=cdrom,format=raw,readonly=on")
        if (diagnostic) File(root, "argv-$launchNumber.json").writeText(JSONArray(args).toString(2))
        val log = File(root, if (diagnostic) "qemu-$launchNumber.log" else "qemu.log")
        process = ProcessBuilder(args).directory(root).apply {
            environment()["TMPDIR"] = root.path
        }.redirectErrorStream(true).redirectOutput(log).start()
        monitor = socket
        prefs.edit().putInt("ram", ram).apply()
    }
    fun savedRam() = prefs.getInt("ram", 256)
    @Synchronized fun command(name: String, args: JSONObject = JSONObject()): JSONObject {
        check(running()) { "QEMU is not running; see qemu.log if it exited unexpectedly." }
        LocalSocket().use { socket ->
            socket.soTimeout = 1800
            socket.connect(LocalSocketAddress(checkNotNull(monitor), LocalSocketAddress.Namespace.FILESYSTEM))
            val reader = socket.inputStream.bufferedReader()
            val writer = socket.outputStream.bufferedWriter()
            check(JSONObject(checkNotNull(reader.readLine())).has("QMP"))
            fun send(cmd: String, arguments: JSONObject): JSONObject {
                writer.write(JSONObject().put("execute", cmd).put("arguments", arguments).put("id", cmd).toString() + "\n")
                writer.flush()
                while (true) {
                    val response = JSONObject(checkNotNull(reader.readLine()))
                    if (response.optString("id") != cmd) continue
                    check(!response.has("error")) { response.optJSONObject("error")?.optString("desc") ?: "QMP error" }
                    return response
                }
            }
            send("qmp_capabilities", JSONObject())
            return send(name, args)
        }
    }
    @Synchronized fun capture() = try {
        command("screendump", JSONObject().put("filename", frame.path).put("format", "png"))
        BitmapFactory.decodeFile(frame.path)
    } finally { frame.delete() }
    fun key(qcode: String) = command("send-key", JSONObject().put("keys", JSONArray().put(JSONObject().put("type", "qcode").put("data", qcode))))
    fun pointer(dx: Int, dy: Int, click: Boolean) {
        fun event(type: String, data: JSONObject) = JSONObject().put("type", type).put("data", data)
        val events = JSONArray()
        if (dx != 0) events.put(event("rel", JSONObject().put("axis", "x").put("value", dx)))
        if (dy != 0) events.put(event("rel", JSONObject().put("axis", "y").put("value", dy)))
        if (events.length() > 0) command("input-send-event", JSONObject().put("events", events))
        if (click) for (down in listOf(true, false)) command("input-send-event", JSONObject().put("events", JSONArray().put(
            event("btn", JSONObject().put("button", "left").put("down", down)))))
    }

    @Synchronized internal fun quitAndWait() {
        val child = process ?: return
        if (child.isAlive) {
            command("quit")
            check(child.waitFor(10, TimeUnit.SECONDS)) { "QEMU did not exit after quit." }
        }
        check(child.exitValue() == 0) { "Unexpected QEMU exit: ${child.exitValue()}" }
    }

}
