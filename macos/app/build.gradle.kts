import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("cleanyourtv.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    alias(libs.plugins.compose.multiplatform)
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:spec"))
    implementation(project(":core:ops"))
    implementation(project(":core:probe"))
    implementation(project(":core:planner"))
    implementation(project(":core:engine"))
    implementation(project(":core:trust"))
    implementation(project(":core:registry"))
    implementation(project(":core:backup"))
    implementation(project(":core:flows"))
    implementation(project(":adb:wire"))
    implementation(project(":adb:pairing"))
    implementation(project(":adb:session"))
    implementation(project(":macos:platform"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("com.ibm.icu:icu4j:79.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    testImplementation(project(":testing:fixtures"))
    testImplementation(project(":testing:fake-adbd"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}

kotlin {
    jvmToolchain(21)
}

compose.desktop {
    application {
        mainClass = "tv.cleanyour.macos.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg)
            packageName = "Clean Your TV"
            // jpackage rejects app-version values whose first component is zero; 4.8.0 packages the
            // 0.4.8 release, while the DMG and file names keep the product version 0.4.8.
            packageVersion = "4.8.0"
            macOS {
                packageBuildVersion = "1"
                dmgPackageVersion = "0.4.8"
                iconFile.set(layout.projectDirectory.file("icons/cleanyourtv.icns"))
                bundleID = "tv.cleanyour.app.macos"
                dockName = "Clean Your TV"
                minimumSystemVersion = "14.0"
                appCategory = "public.app-category.utilities"
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>Clean Your TV ищет телевизор в вашей локальной сети, чтобы подключиться к нему по ADB.</string>
                        <key>NSBonjourServices</key>
                        <array>
                            <string>_androidtvremote2._tcp</string>
                            <string>_googlecast._tcp</string>
                            <string>_adb._tcp</string>
                            <string>_adb-tls-pairing._tcp</string>
                            <string>_adb-tls-connect._tcp</string>
                        </array>
                    """.trimIndent()
                }
            }
        }
    }
}

// Release artifact name required by the macOS release checklist.
val stageMacDmg by tasks.registering(Copy::class) {
    dependsOn("packageDmg")
    from(layout.buildDirectory.dir("compose/binaries/main/dmg")) { include("*.dmg") }
    into(rootProject.layout.buildDirectory.dir("macos"))
    rename { "cleanyourtv-0.4.8-macos.2-arm64.dmg" }
}
tasks.matching { it.name == "packageDmg" }.configureEach { finalizedBy(stageMacDmg) }
