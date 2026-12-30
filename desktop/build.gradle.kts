import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.9.0")
    implementation(compose.materialIconsExtended)
    implementation("org.json:json:20240303")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    // Global quick-capture hotkey (Win32 RegisterHotKey).
    implementation("net.java.dev.jna:jna-platform:5.14.0")

    testImplementation("junit:junit:4.13.2")
}

// The version the in-app updater compares against GitHub's latest release.
val captureVersionFile = tasks.register("captureVersionFile") {
    val version = providers.gradleProperty("captureVersion")
    val out = layout.buildDirectory.dir("generated/version")
    inputs.property("version", version)
    outputs.dir(out)
    doLast { out.get().file("capture-version.txt").asFile.writeText(version.get()) }
}
sourceSets.main { resources.srcDir(captureVersionFile) }

compose.desktop {
    application {
        mainClass = "uk.tomlowndes.capture.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            // Was "Vault Capture" up to 1.34. The upgradeUuid below is what makes the MSI upgrade
            // the old install; the name only changes the exe, install folder, shortcuts and Installed apps.
            packageName = "Flight Deck"
            // MSI versions need three numbers. 2.0 becomes 2.0.0; 2.0.1 is already three parts.
            val rawVersion = providers.gradleProperty("captureVersion").get()
            packageVersion = if (rawVersion.count { it == '.' } == 1) "$rawVersion.0" else rawVersion
            description = "Flight Deck: tasks and quick capture for an Obsidian vault"
            vendor = "Tom Lowndes"
            // java.prefs for settings, java.net.http not needed; jdk.unsupported for JNA.
            modules("java.prefs", "jdk.unsupported")
            windows {
                menuGroup = "Flight Deck"
                shortcut = true
                perUserInstall = true
                // Keep this the same forever so new versions upgrade the installed one.
                upgradeUuid = "6f1b3c2e-6a4d-4f0e-9a51-2c7d8e4b9f10"
                iconFile.set(project.file("src/main/resources/icon.ico"))
            }
        }
    }
}
