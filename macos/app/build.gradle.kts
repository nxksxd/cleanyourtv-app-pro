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
            packageVersion = "0.4.8"
            macOS {
                bundleID = "tv.cleanyour.app.macos"
                dockName = "Clean Your TV"
            }
        }
    }
}
