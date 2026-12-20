import com.xuncorp.spw.workshop.gradle.PluginPermission

plugins {
    id("java-library")
    kotlin("jvm") version "2.4.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20"
    id("com.xuncorp.spw.workshop") version "0.1.0-dev22"
}

group = "com.bluefish.spw"
version = "1.0.5"

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    compileOnly(kotlin("stdlib"))
    compileOnly("com.github.Moriafly:spw-workshop-api:0.1.0-dev22")
    compileOnly("org.jetbrains.compose.runtime:runtime:1.13.0")
    compileOnly("org.jetbrains.compose.foundation:foundation:1.13.0")
    compileOnly("org.jetbrains.compose.ui:ui:1.13.0")
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    compileOnly("net.java.dev.jna:jna:5.17.0")
    // SaltUI classes come from the Salt Player host (compile only, never bundled).
    compileOnly("io.github.moriafly:salt-ui-desktop:3.1.0")
    compileOnly("io.github.moriafly:salt-core-desktop:3.1.0")
    compileOnly("io.github.moriafly:salt-adaptive-window-desktop:3.1.0")
    compileOnly("dev.chrisbanes.haze:haze-jvm:2.2.0")
    compileOnly("dev.chrisbanes.haze:haze-blur-jvm:2.2.0")
    compileOnly("dev.chrisbanes.haze:haze-blur-materials-jvm:2.2.0")
    implementation("com.google.code.gson:gson:2.11.0")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

// Standalone loudness-analyzer probe (not part of the plugin runtime).
val probeRuntime: Configuration by configurations.creating
dependencies {
    probeRuntime("net.java.dev.jna:jna:5.17.0")
    probeRuntime("com.google.code.gson:gson:2.11.0")
    probeRuntime(kotlin("stdlib"))
}

tasks.register<JavaExec>("probe") {
    group = "verification"
    description = "Runs the loudness analyzer on local audio files (comma or pipe separated)."
    mainClass.set(providers.gradleProperty("probeMain").getOrElse("com.bluefish.spw.loudness.tools.LoudnessProbeKt"))
    classpath = sourceSets["main"].output + probeRuntime
    val extra = providers.gradleProperty("probeArgs").getOrElse("")
    if (extra.isNotBlank()) args = extra.split("|")
    jvmArgs("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
    systemProperty(
        "loudness.bass.dir",
        providers.gradleProperty("bassDir").getOrElse(
            "C:\\Program Files (x86)\\Steam\\steamapps\\common\\Salt Player for Windows\\app\\resources"
        )
    )
}

spmod {
    PluginClass = "com.bluefish.spw.loudness.MainPlugin"
    PluginId = "com.bluefish.spw.loudness"
    PluginVersion = "1.0.5"
    PluginProvider = "BlueFish"
    PluginName = "响度匹配 Loudness Match"
    PluginDescription = "以播放的第一首歌为基准，自动测量后续歌曲响度并应用增益，使每首歌保持同一音量；播放栏徽章与设置面板使用 SaltUI。"
    PluginOpenSourceUrl = "https://github.com/abbbaigei/salt-player-loudness-match"
    PluginHasConfig = true
    PluginPermissions = listOf(PluginPermission.CLASS_TRANSFORM, PluginPermission.LIBRARY_READ)
}
