import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.leftumbrella.aiusagelab"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.leftumbrella.aiusagelab"
        minSdk = 37
        targetSdk = 37
        versionCode = 2
        versionName = "0.2.0"
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.02.01"))
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    testImplementation("junit:junit:4.13.2")
}

// Optional host task. Only the official CLI handles Google sign-in.
val adbBinary = androidComponents.sdkComponents.adb
val localAgy = rootProject.layout.buildDirectory.file("tools/agy.exe")
val windowsAgy = providers.environmentVariable("LOCALAPPDATA").map { File(it, "agy/bin/agy.exe") }
val agyPath = providers.gradleProperty("agyPath")
val targetSerial = providers.gradleProperty("deviceSerial")
val watch = providers.gradleProperty("watch")
val syncDir = layout.buildDirectory.dir("antigravity")

tasks.register("syncAntigravity") {
    group = "AiUsageLab"
    description = "Sync the current Antigravity CLI quota report to the tablet over ADB."
    doLast {
        val dir = syncDir.get().asFile.apply { mkdirs() }
        val agy = agyPath.orNull ?: windowsAgy.orNull?.takeIf { it.isFile }?.absolutePath
            ?: localAgy.get().asFile.takeIf { it.isFile }?.absolutePath ?: "agy"
        val adb = adbBinary.get().asFile.absolutePath

        fun runTool(vararg args: String, mergeErrors: Boolean = false): String {
            val process = ProcessBuilder(*args).directory(dir).apply {
                environment()["AGY_CLI_DISABLE_AUTO_UPDATE"] = "true"
                if (mergeErrors) redirectErrorStream(true) else redirectError(ProcessBuilder.Redirect.DISCARD)
            }.start()
            try {
                process.outputStream.close()
                val output = CompletableFuture.supplyAsync { process.inputStream.use { it.readNBytes(1_048_577) } }
                check(process.waitFor(90, TimeUnit.SECONDS) && process.exitValue() == 0) {
                    if (args[0] == adb) "请检查 ADB 设备连接" else "请检查 agy 版本并运行 agy login"
                }
                val bytes = output.get(3, TimeUnit.SECONDS)
                check(bytes.size <= 1_048_576)
                return bytes.decodeToString().trim()
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        }

        fun accountKey(): String {
            val status = runTool(agy, "login", "--status", mergeErrors = true)
            val email = Regex("""[\w.+%-]+@[\w.-]+\.[A-Za-z]{2,}""").find(status)?.value
                ?: error("无法确认当前 CLI 账号，请改用手动导入")
            return MessageDigest.getInstance("SHA-256").digest(email.lowercase().toByteArray())
                .joinToString("") { "%02x".format(it) }
        }

        val serial = targetSerial.orNull ?: runTool(adb, "get-serialno")
        val key = accountKey()
        val appId = "com.leftumbrella.aiusagelab"
        val fields = setOf(
            "id", "name", "window", "disabled", "remaining_fraction", "remainingFraction",
            "remaining_count", "remainingCount", "reset_time", "resetTime",
        )
        var first = true
        do {
            check(first || accountKey() == key) { "CLI 账号已切换，请重新启动同步" }
            val result = JsonSlurper().parseText(runTool(agy, "usage", "--json")) as Map<*, *>
            val command = result["command"] as? Map<*, *>
            check(result["status"] == "SUCCESS" && command?.get("name") == "usage") { "未取得有效额度报告" }
            val groups = (command?.get("data") as? Map<*, *>)?.get("groups") as? List<*>
            check(!groups.isNullOrEmpty() && accountKey() == key) { "额度为空或 CLI 账号已切换" }
            // Transfer only quota fields. Never copy the CLI report, credentials or account email to shared storage.
            val clean = groups.filterIsInstance<Map<*, *>>().map { group ->
                val buckets = (group["buckets"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.map { bucket ->
                    bucket.filterKeys { it in fields }
                }
                mapOf("name" to group["name"], "buckets" to buckets)
            }
            val data = JsonOutput.toJson(mapOf("groups" to clean))
            val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(data.toByteArray())
            check(encoded.length <= 24000) { "报告过长，请直接关联文件" }
            val resultText = runTool(
                adb, "-s", serial, "shell", "am", "broadcast", "--user", "current", "--receiver-foreground",
                "-a", "$appId.SYNC_ANTIGRAVITY", "-n", "$appId/.usage.AntigravitySyncReceiver",
                "--es", "profile", key, "--es", "report", encoded, "--ez", "create", first.toString(),
            )
            check("result=-1" in resultText && "quota-windows=" in resultText) {
                "平板未确认保存，请检查应用版本和账号关联"
            }
            logger.lifecycle("已同步 ${clean.size} 个反重力模型组")
            first = false
            if (!watch.isPresent) break
            Thread.sleep(300_000)
        } while (true)
    }
}
