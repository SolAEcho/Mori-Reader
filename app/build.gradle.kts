import org.gradle.process.ExecOperations
import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
}

// 正式签名放在仓库之外。没有这个文件时，release 版不签名。
val signing = Properties().apply {
    val file = File(System.getProperty("user.home"), ".mori-reader/keystore.properties")
    if (file.exists()) {
        file.reader().use(::load)
        setProperty("storeFile", file.resolveSibling(getProperty("storeFile")).path)
    }
}

android {
    namespace = "com.mori.reader"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.mori.reader"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "Mori 调试")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
            resValue("string", "app_name", "Mori Reader")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

/** 编译 reader-web，产物放进 assets/reader。 */
abstract class BuildReaderWeb @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val webDir: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun run() {
        val dir = webDir.get().asFile
        check(dir.resolve("node_modules").isDirectory) { "请先在 reader-web 目录运行 npm ci" }
        val npm = if (System.getProperty("os.name").startsWith("Windows")) listOf("cmd", "/c", "npm") else listOf("npm")
        exec.exec {
            workingDir = dir
            commandLine(npm + listOf("run", "bundle", "--", "--emptyOutDir", "--outDir", output.get().asFile.resolve("reader").path))
        }
    }
}

val buildReaderWeb = tasks.register<BuildReaderWeb>("buildReaderWeb") {
    val web = rootProject.layout.projectDirectory.dir("reader-web")
    webDir.set(web)
    sources.from(web.dir("src"), web.file("index.html"), web.file("package-lock.json"), web.file("vite.config.ts"), web.file("tsconfig.json"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(buildReaderWeb, BuildReaderWeb::output)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.tooling.preview)
    debugImplementation(libs.compose.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore)
    implementation(libs.webkit)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.okhttp.tls)
}
