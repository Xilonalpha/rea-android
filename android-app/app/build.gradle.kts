import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val reaRoot = rootProject.projectDir.parentFile
val nodeMobileVersion = "24.22.1-0"
val nodeMobileAsset = "nodejs-mobile-android-$nodeMobileVersion.zip"
val nodeMobileUrl = "https://github.com/fogtape/nodejs-mobile/releases/download/v$nodeMobileVersion/$nodeMobileAsset"
val nodeMobileSumsUrl = "https://github.com/fogtape/nodejs-mobile/releases/download/v$nodeMobileVersion/SHA256SUMS"
val nodeMobileZip = layout.buildDirectory.file("downloads/$nodeMobileAsset")
val runtimeAssets = layout.projectDirectory.dir("src/main/assets/nodejs-project")
val jniRoot = layout.projectDirectory.dir("src/main/jniLibs")
val nodeHeaders = layout.projectDirectory.dir("src/main/cpp/libnode/include")

val prepareReaEngine = tasks.register("prepareReaEngine") {
    group = "REA"
    description = "Builds the real REA runtime and stages its production files into Android assets."
    inputs.file(reaRoot.resolve("package.json"))
    inputs.file(reaRoot.resolve("package-lock.json"))
    inputs.file(rootProject.projectDir.resolve("node-runtime/main.js"))
    outputs.dir(runtimeAssets)
    doLast {
        fun run(vararg command: String) {
            val process = ProcessBuilder(*command).directory(reaRoot).inheritIO().start()
            val code = process.waitFor()
            check(code == 0) { "Command failed ($code): ${command.joinToString(" ")}" }
        }
        if (!reaRoot.resolve("node_modules/.package-lock.json").exists()) run("npm", "ci")
        run("npm", "run", "compile")
        run("npm", "run", "artifacts:skills")

        val target = runtimeAssets.asFile
        target.deleteRecursively()
        target.mkdirs()
        val files = listOf("package.json", "dist", "node_modules", "scripts", "src", "bridge", "native", "third_party", "licenses", "artifacts")
        files.forEach { relative ->
            val source = reaRoot.resolve(relative)
            if (!source.exists()) return@forEach
            val destination = target.resolve(relative)
            if (source.isDirectory) {
                source.copyRecursively(destination, overwrite = true, onError = { file, error ->
                    throw IllegalStateException("Cannot stage ${file.path}", error)
                })
            } else {
                destination.parentFile.mkdirs()
                source.copyTo(destination, overwrite = true)
            }
        }
        rootProject.projectDir.resolve("node-runtime/main.js").copyTo(target.resolve("main.js"), overwrite = true)
        // Host-only native addons are not Android binaries and must not be shipped accidentally.
        target.walkTopDown().filter { it.isFile && (it.extension == "node" || it.extension in setOf("so", "dylib", "dll")) }
            .forEach { it.delete() }
        check(target.resolve("main.js").isFile) { "The Android Node entry point is missing." }
        check(target.resolve("dist/cli-runtime/cli.js").isFile) { "REA compiled CLI runtime is missing. npm run compile did not produce it." }
    }
}

val downloadNodeMobileRuntime = tasks.register("downloadNodeMobileRuntime") {
    group = "REA"
    description = "Downloads and checksum-verifies the pinned Node.js 24 Android runtime."
    outputs.file(nodeMobileZip)
    doLast {
        val target = nodeMobileZip.get().asFile
        target.parentFile.mkdirs()
        fun download(url: String): ByteArray = URL(url).openConnection().apply {
            connectTimeout = 30_000
            readTimeout = 120_000
            setRequestProperty("User-Agent", "REA-Android-build")
        }.getInputStream().use { it.readBytes() }
        val bytes = download(nodeMobileUrl)
        val sums = download(nodeMobileSumsUrl).toString(Charsets.UTF_8)
        val expected = sums.lineSequence().mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"), limit = 2)
            val fileName = parts.getOrNull(1)?.trim()?.removePrefix("*")
            if (parts.size == 2 && fileName == nodeMobileAsset) parts[0].removePrefix("*") else null
        }.firstOrNull() ?: error("SHA256SUMS does not contain $nodeMobileAsset; refusing unverified runtime.")
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual.equals(expected, ignoreCase = true)) { "Node.js mobile runtime checksum mismatch." }
        target.writeBytes(bytes)
    }
}

val extractNodeMobileRuntime = tasks.register("extractNodeMobileRuntime") {
    group = "REA"
    dependsOn(downloadNodeMobileRuntime)
    outputs.dir(jniRoot)
    outputs.dir(nodeHeaders)
    doLast {
        val root = jniRoot.asFile
        root.deleteRecursively()
        val headerRoot = nodeHeaders.asFile
        headerRoot.deleteRecursively()
        val supportedAbis = setOf("arm64-v8a", "armeabi-v7a", "x86_64")
        val found = mutableSetOf<String>()
        ZipFile(nodeMobileZip.get().asFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val parts = entry.name.split('/')
                val includeIndex = parts.indexOf("include")
                if (includeIndex >= 0 && parts.size > includeIndex + 1) {
                    val relative = parts.drop(includeIndex + 1).joinToString("/")
                    val outputHeader = File(headerRoot, relative)
                    outputHeader.parentFile.mkdirs()
                    zip.getInputStream(entry).use { input -> outputHeader.outputStream().use { out -> input.copyTo(out) } }
                }
                if (!entry.name.endsWith(".so")) continue
                val abi = parts.firstOrNull { it in supportedAbis } ?: continue
                val output = File(root, "$abi/${parts.last()}")
                output.parentFile.mkdirs()
                zip.getInputStream(entry).use { input -> output.outputStream().use { out -> input.copyTo(out) } }
                if (parts.last() == "libnode.so") found.add(abi)
            }
        }
        check("arm64-v8a" in found) { "Node.js Android runtime did not contain arm64-v8a/libnode.so." }
        check(File(headerRoot, "node/node.h").isFile) { "Node.js SDK archive did not contain include/node/node.h." }
    }
}

android {
    namespace = "dev.xilon.rea.android"
    compileSdk = 36
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "dev.xilon.rea.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "2.0.0-engine"
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++20")
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }
    packaging { jniLibs { useLegacyPackaging = false } }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
}

tasks.named("preBuild").configure {
    dependsOn(prepareReaEngine, extractNodeMobileRuntime)
}
tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("externalNativeBuild")) {
        dependsOn(extractNodeMobileRuntime)
    }
}
