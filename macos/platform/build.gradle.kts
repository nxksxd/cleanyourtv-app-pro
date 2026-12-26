plugins {
    id("cleanyourtv.jvm")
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
    implementation("org.jmdns:jmdns:3.6.5")
    implementation("net.dongliu:apk-parser:2.6.10")
    implementation("org.bouncycastle:bcprov-jdk18on:1.86")
}

sourceSets.main {
    resources.srcDir("../../android/platform/src/main/assets")
}
