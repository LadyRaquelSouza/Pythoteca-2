import java.nio.file.Files

plugins { id("com.android.application") }
android {
    namespace = "br.com.pythoteca.experimental.installer"
    compileSdk = 35
    buildTypes {
        create("externalSigning") {
            initWith(getByName("debug"))
            signingConfig = null
            matchingFallbacks += listOf("debug")
        }
    }
    defaultConfig {
        applicationId = "br.com.pythoteca.experimental.installer"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.0.1-experiment"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    sourceSets.getByName("debug").assets.srcDir(layout.buildDirectory.dir("generated/suite-assets"))
    sourceSets.getByName("externalSigning").assets.srcDir(layout.buildDirectory.dir("generated/external-suite-assets"))
}

val checkExternalSuiteAssets by tasks.registering {
    val directory = layout.buildDirectory.dir("generated/external-suite-assets")
    inputs.dir(directory)
    doLast {
        val root = directory.get().asFile
        val expected = setOf("reader.apk", "executor.apk", "suite.properties")
        require(root.listFiles()?.map { it.name }?.toSet() == expected) {
            "External Suite requires exactly three prepared assets"
        }
        for (name in expected) {
            val file = root.resolve(name)
            require(file.isFile && file.length() > 0 && !Files.isSymbolicLink(file.toPath())) {
                "Invalid external Suite asset: $name"
            }
        }
    }
}
tasks.configureEach {
    if (name == "mergeExternalSigningAssets") dependsOn(checkExternalSuiteAssets)
}
