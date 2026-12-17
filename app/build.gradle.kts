plugins {
    id("com.android.application")
}

// Calendar version: year.month.release, where release starts at 1 each month.
val appVersion = "2026.12.1"

/** 2026.12.1 becomes 20261201. Android only installs an update with a higher code. */
fun versionCodeOf(version: String): Int {
    val match = requireNotNull(Regex("""(20\d\d)\.([1-9]|1[0-2])\.([1-9]\d?)""").matchEntire(version)) {
        "appVersion must be year.month.release, for example 2026.12.1, not $version"
    }
    val (year, month, release) = match.destructured.toList().map { it.toInt() }
    return year * 10_000 + month * 100 + release
}

android {
    namespace = "io.github.endymuhardin.elrsfleet"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.endymuhardin.elrsfleet"
        minSdk = 29
        targetSdk = 35
        versionCode = versionCodeOf(appVersion)
        versionName = appVersion
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // android.jar only has stubs for org.json in unit tests.
    testImplementation("org.json:json:20240303")
}
