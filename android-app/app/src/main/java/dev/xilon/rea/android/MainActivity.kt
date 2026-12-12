package dev.xilon.rea.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {
    companion object {
        private const val PICK_FILE = 41
        private const val ENGINE_PORT = 43821
        private val engineStarted = AtomicBoolean(false)
        init {
            System.loadLibrary("node")
            System.loadLibrary("native-lib")
        }
    }

    private external fun startNodeWithArguments(arguments: Array<String>): Int
    private lateinit var status: TextView
    private lateinit var command: EditText
    private lateinit var output: TextView
    private lateinit var runButton: Button
    private var selectedTarget: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        startEngine()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(0xFF10141D.toInt())
        }
        val heading = TextView(this).apply {
            text = "XILON · REVERSE ENGINEERING"
            textSize = 20f
            setTextColor(0xFFF1F5F9.toInt())
            typeface = Typeface.DEFAULT_BOLD
        }
        status = TextView(this).apply {
            text = "Se inițializează runtime-ul Node.js încorporat…"
            textSize = 13f
            setTextColor(0xFF9FB2C8.toInt())
            setPadding(0, dp(8), 0, dp(14))
        }
        command = EditText(this).apply {
            hint = "Comandă REA, ex.: --help"
            setSingleLine(false)
            minLines = 2
            setText("--help")
            textSize = 15f
            setTextColor(0xFFF8FAFC.toInt())
            setHintTextColor(0xFF8A9AAF.toInt())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(0xFF202938.toInt())
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        runButton = Button(this).apply {
            text = "Rulează analiza"
            isEnabled = false
            setOnClickListener { runCommand() }
        }
        val fileButton = Button(this).apply {
            text = "Alege fișier"
            setOnClickListener { chooseFile() }
        }
        buttons.addView(runButton, LinearLayout.LayoutParams(0, -2, 1f))
        buttons.addView(fileButton, LinearLayout.LayoutParams(0, -2, 1f))
        output = TextView(this).apply {
            text = "XILON va afișa aici ieșirea motorului REA. Funcțiile care cer binare native sau servicii desktop pot fi indisponibile pe Android."
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFFDCE5F0.toInt())
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val scroll = ScrollView(this).apply {
            addView(output, ViewGroup.LayoutParams(-1, -2))
        }
        root.addView(heading)
        root.addView(status)
        root.addView(command, LinearLayout.LayoutParams(-1, -2))
        root.addView(buttons)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun startEngine() {
        if (!engineStarted.compareAndSet(false, true)) {
            Thread {
                val ready = runCatching { request("GET", "/health", null).optBoolean("ok") }.getOrDefault(false)
                runOnUiThread {
                    if (ready) {
                        status.text = "Motor REA pornit · Node.js încorporat · analiză locală"
                        runButton.isEnabled = true
                    } else {
                        status.text = "Motorul REA a fost pornit anterior, dar nu răspunde. Repornește aplicația."
                    }
                }
            }.start()
            return
        }
        Thread {
            try {
                val runtimeDir = File(filesDir, "nodejs-project")
                val marker = File(runtimeDir, ".rea-runtime-version")
                val currentVersion = "2.0.0-engine"
                if (!marker.exists() || marker.readText() != currentVersion) {
                    runtimeDir.deleteRecursively()
                    copyAssetFolder("nodejs-project", runtimeDir)
                    marker.writeText(currentVersion)
                }
                val entry = File(runtimeDir, "main.js")
                check(entry.isFile) { "Fișierul de pornire REA lipsește din assets." }
                runOnUiThread { status.text = "Pornește Node.js încorporat și motorul REA…" }
                Thread {
                    runCatching { startNodeWithArguments(arrayOf("node", entry.absolutePath)) }
                        .onFailure { error -> runOnUiThread { status.text = "Eroare Node.js: ${error.message}" } }
                }.start()
                var ready = false
                repeat(60) {
                    if (ready) return@repeat
                    Thread.sleep(500)
                    ready = runCatching { request("GET", "/health", null).optBoolean("ok") }.getOrDefault(false)
                }
                runOnUiThread {
                    if (ready) {
                        status.text = "Motor REA pornit · Node.js încorporat · analiză locală"
                        runButton.isEnabled = true
                    } else {
                        status.text = "Runtime-ul nu a răspuns. Verifică build-ul și biblioteca Node.js inclusă."
                    }
                }
            } catch (error: Throwable) {
                runOnUiThread { status.text = "Nu s-a putut porni motorul: ${error.message}" }
            }
        }.start()
    }

    private fun runCommand() {
        val args = try { tokenize(command.text.toString().trim()) } catch (error: Throwable) {
            output.text = "Comandă invalidă: ${error.message}"
            return
        }
        if (args.isEmpty()) {
            output.text = "Introdu o comandă REA."
            return
        }
        runButton.isEnabled = false
        status.text = "XILON execută comanda prin motorul REA…"
        Thread {
            val result = runCatching {
                val body = JSONObject().put("args", JSONArray(args)).toString()
                request("POST", "/run", body)
            }
            runOnUiThread {
                result.fold(
                    onSuccess = { json ->
                        val text = buildString {
                            append("Cod ieșire: ").append(json.optInt("exitCode", -1)).append("\n\n")
                            append(json.optString("output"))
                            if (json.has("error")) append("\n\nEroare:\n").append(json.optString("error"))
                            if (json.optBoolean("truncated")) append("\n\n[Rezultatul a fost trunchiat pentru a proteja memoria telefonului.]")
                        }
                        output.text = text
                        status.text = if (json.optBoolean("ok")) "Comandă terminată" else "Comanda a raportat o eroare"
                    },
                    onFailure = { error ->
                        output.text = "Eroare la apelarea motorului REA: ${error.message}"
                        status.text = "Comanda nu a putut fi executată"
                    }
                )
                runButton.isEnabled = true
            }
        }.start()
    }

    private fun chooseFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, PICK_FILE)
    }

    @Deprecated("Using the legacy callback keeps the project compatible with the simple Android framework UI.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        Thread {
            val result = runCatching {
                val name = queryName(uri).replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
                val inbox = File(filesDir, "inbox").apply { mkdirs() }
                val target = File(inbox, "${System.currentTimeMillis()}-$name")
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Android nu a putut citi fișierul." }.use { source -> target.outputStream().use { source.copyTo(it) } }
                }
                target
            }
            runOnUiThread {
                result.fold(
                    onSuccess = { file ->
                        selectedTarget = file
                        val quotedPath = "\"${file.absolutePath}\""
                        command.setText(
                            if (file.extension.equals("apk", ignoreCase = true)) {
                                "inspect-android-package $quotedPath --json"
                            } else {
                                "analyze $quotedPath --json"
                            }
                        )
                        status.text = if (file.extension.equals("apk", ignoreCase = true)) {
                            "APK importat. Comanda implicită inspectează manifestul și declarațiile pachetului; analiza avansată depinde de providerii compatibili."
                        } else {
                            "Fișier copiat în spațiul privat al aplicației. Comanda implicită încearcă analiza generală REA."
                        }
                    },
                    onFailure = { status.text = "Nu s-a putut importa fișierul: ${it.message}" }
                )
            }
        }.start()
    }

    private fun queryName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) return it.getString(0) ?: "selected-file"
        }
        return uri.lastPathSegment ?: "selected-file"
    }

    private fun request(method: String, path: String, body: String?): JSONObject {
        val connection = (URL("http://127.0.0.1:$ENGINE_PORT$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 3_000
            readTimeout = 120_000
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            }
        }
        return try {
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val text = stream.bufferedReader().use { it.readText() }
            JSONObject(text)
        } finally { connection.disconnect() }
    }

    private fun copyAssetFolder(assetPath: String, destination: File) {
        destination.mkdirs()
        assets.list(assetPath).orEmpty().forEach { name ->
            val childAsset = "$assetPath/$name"
            val childFile = File(destination, name)
            val children = assets.list(childAsset)
            if (!children.isNullOrEmpty()) copyAssetFolder(childAsset, childFile)
            else assets.open(childAsset).use { input -> childFile.outputStream().use { input.copyTo(it) } }
        }
    }

    private fun tokenize(input: String): List<String> {
        val result = mutableListOf<String>()
        val token = StringBuilder()
        var quote: Char? = null
        var escaped = false
        for (char in input) {
            when {
                escaped -> { token.append(char); escaped = false }
                char == '\\' -> escaped = true
                quote != null && char == quote -> quote = null
                quote != null -> token.append(char)
                char == '\'' || char == '"' -> quote = char
                char.isWhitespace() -> if (token.isNotEmpty()) { result.add(token.toString()); token.setLength(0) }
                else -> token.append(char)
            }
        }
        if (escaped) token.append('\\')
        if (quote != null) throw IllegalArgumentException("Lipsește ghilimeaua de închidere.")
        if (token.isNotEmpty()) result.add(token.toString())
        return result
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
