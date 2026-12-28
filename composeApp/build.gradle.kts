import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import java.util.Properties
import java.util.zip.ZipFile
import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.licensee)
}

val managerVersion: String = providers.gradleProperty("managerVersion").get().removePrefix("v")
// The release a pre-release leads to, 1.15.0 for 1.15.0-dev.1. Android installs a build over one with the same code, so a pre-release shares its release's.
val managerRelease: String = managerVersion.substringBefore('-')
val managerVersionCode: Int = managerRelease.split('.').map(String::toInt).let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }

abstract class GenerateVersion : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:Input
    abstract val engineVersion: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        outputDir.get().file("app/reseam/manager/Version.kt").asFile.apply {
            parentFile.mkdirs()
            writeText("package app.reseam.manager\n\nconst val ManagerVersion = \"${version.get()}\"\n\nconst val EngineVersion = \"${engineVersion.get()}\"\n")
        }
    }
}

val generateVersion by tasks.registering(GenerateVersion::class) {
    version.set(managerVersion)
    engineVersion.set(libs.versions.reseam)
    outputDir.set(layout.buildDirectory.dir("generated/version/kotlin"))
}

abstract class GenerateLanguages : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val resources: DirectoryProperty

    /** Android's `resources.properties`, which names the language of the unqualified `values` folder. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val baseLanguage: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val base = baseLanguage.get().asFile.inputStream().use { Properties().apply { load(it) } }.getProperty("unqualifiedResLocale")
        val translated = resources.get().asFile.list().orEmpty().filter { it.startsWith("values-") }.map { it.removePrefix("values-").replace("-r", "-") }.sorted()
        outputDir.get().file("app/reseam/manager/Languages.kt").asFile.apply {
            parentFile.mkdirs()
            writeText("package app.reseam.manager\n\n/** The languages Reseam Manager is translated into, as BCP 47 tags. */\nval ManagerLanguages = listOf(${(listOf(base) + translated).joinToString { "\"$it\"" }})\n")
        }
    }
}

val generateLanguages by tasks.registering(GenerateLanguages::class) {
    resources.set(layout.projectDirectory.dir("src/commonMain/composeResources"))
    baseLanguage.set(layout.projectDirectory.file("src/androidMain/res/resources.properties"))
    outputDir.set(layout.buildDirectory.dir("generated/languages/kotlin"))
}

kotlin {
    jvmToolchain(21)

    androidTarget {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm()

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("jvmCommon") {
                withAndroidTarget()
                withJvm()
            }
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateVersion)
            kotlin.srcDir(generateLanguages)
            dependencies {
                implementation(compose.runtime)
                implementation(compose.components.resources)
            }
        }
        val jvmCommonMain by getting
        jvmCommonMain.dependencies {
            implementation(libs.reseam.sdk)
            implementation(libs.okhttp)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(libs.lifecycle.runtime.compose)
            implementation(libs.lifecycle.viewmodel.compose)
            implementation(libs.lifecycle.viewmodel.navigation3)
            implementation(libs.navigation3.runtime)
            implementation(libs.navigation3.ui)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.filekit.core)
            implementation(libs.filekit.dialogs.compose)
            implementation(libs.markdown.renderer.m3)
            implementation(libs.coil.compose)
            implementation(libs.coil.network.okhttp)
            implementation(libs.material.color.utilities)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.work.runtime.ktx)
            implementation(libs.coil.gif)
            implementation(libs.media3.exoplayer)
            implementation(libs.media3.ui)
            implementation(libs.shizuku.api)
            implementation(libs.shizuku.provider)
            implementation(libs.hiddenapibypass)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.common)
            runtimeOnly(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(libs.webview)
            implementation(libs.jna)
        }
    }
}

val windowsRuntimeClasspath by configurations.creating {
    isCanBeConsumed = false
    extendsFrom(*kotlin.targets.getByName("jvm").compilations.getByName("main").allKotlinSourceSets
        .map { configurations.getByName(it.implementationConfigurationName) }.toTypedArray())
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(KotlinPlatformType.attribute, KotlinPlatformType.jvm)
    }
}

dependencies {
    windowsRuntimeClasspath(compose.desktop.windows_x64)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}

android {
    namespace = "app.reseam.manager"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 0 }
    }

    defaultConfig {
        applicationId = "app.reseam.manager"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = managerVersionCode
        versionName = managerVersion
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            isUniversalApk = false
        }
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    androidResources {
        generateLocaleConfig = true
    }
    val keystore = providers.environmentVariable("RESEAM_KEYSTORE").orNull
    if (keystore != null) {
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = providers.environmentVariable("RESEAM_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("RESEAM_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("RESEAM_KEY_PASSWORD").get()
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
}

licensee {
    allow("Apache-2.0")
    allow("MIT")
    allowUrl("https://opensource.org/license/mit") { because("MIT") }
    allowUrl("https://github.com/vinceglb/FileKit/blob/main/LICENSE") { because("MIT, linked from the repository") }
    allowUrl("https://github.com/hypfvieh/dbus-java/blob/master/LICENSE") { because("MIT, linked from the repository") }
    allowUrl("https://github.com/RikkaApps/Shizuku-API/blob/master/LICENSE") { because("MIT, linked from the repository") }
    ignoreDependencies("app.reseam") { because("the Reseam engine, part of this project") }
}

fun bundledLicenses(variant: String, report: String): Provider<Directory> {
    val directory = layout.buildDirectory.dir("generated/licenses/$variant")
    val task = tasks.register<Copy>("bundle${variant.replaceFirstChar(Char::uppercase)}Licenses") {
        from(tasks.named(report)) { include("artifacts.json") }
        rename { "licenses.json" }
        into(directory.map { it.dir("files") })
    }
    return task.map { directory.get() }
}

compose.resources {
    packageOfResClass = "app.reseam.manager.resources"
    customDirectory("androidMain", bundledLicenses("androidRelease", "licenseeAndroidRelease"))
    customDirectory("jvmMain", bundledLicenses("jvm", "licenseeJvm"))
}

// Android and the shared composeResources folders name Indonesian "in"; Java 17+ reports "id" unless told to keep the old ISO codes.
val desktopJvmArgs = listOf("-Djava.locale.useOldISOCodes=true")

compose.desktop {
    application {
        mainClass = "app.reseam.manager.MainKt"
        jvmArgs += desktopJvmArgs
        javaHome = javaToolchains.launcherFor(java.toolchain).get().metadata.installationPath.asFile.path
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "app.reseam.manager"
            packageVersion = managerRelease
            fileAssociation("application/vnd.reseam.bundle", "reseam", "Reseam patch source", linuxIconFile = project.file("packaging/icon.png"))
            linux {
                // rpm takes no dash, and both sort 1.15.0~dev.1 before 1.15.0.
                debPackageVersion = managerVersion.replace('-', '~')
                rpmPackageVersion = managerVersion.replace('-', '~')
                modules("jdk.security.auth")
                iconFile.set(project.file("packaging/icon.png"))
            }
        }
    }
}

val packageArch by tasks.registering(Exec::class) {
    dependsOn("createDistributable")
    val output = layout.buildDirectory.dir("compose/binaries/main/arch")
    outputs.dir(output)
    workingDir("packaging/arch")
    // pkgver takes no dash, and pacman sorts 1.15.0dev.1 before 1.15.0.
    environment("MANAGER_VERSION", managerVersion.replace("-", ""))
    environment("APP_IMAGE", layout.buildDirectory.dir("compose/binaries/main/app/app.reseam.manager").get().asFile.path)
    environment("BUILDDIR", layout.buildDirectory.dir("tmp/makepkg").get().asFile.path)
    environment("PKGDEST", output.get().asFile.path)
    environment("PKGEXT", ".pkg.tar.zst")
    commandLine("makepkg", "--force", "--nodeps")
}

fun temurinJdk(platform: String) = layout.buildDirectory.dir("tools/$platform-jdk")
fun downloadTemurinJdk(platform: String) = tasks.register<Exec>("download${platform.replaceFirstChar(Char::uppercase)}Jdk") {
    inputs.property("version", libs.versions.packaging.jdk)
    inputs.file("packaging/download-jdk.sh")
    outputs.dir(temurinJdk(platform))
    onlyIf {
        val cached = outputs.files.singleFile
        val release = cached.resolve("release")
        !cached.resolve("jmods/java.base.jmod").isFile || !release.isFile ||
            !release.readText().contains("IMPLEMENTOR_VERSION=\"Temurin-${inputs.properties.getValue("version")}\"")
    }
    commandLine("bash", "packaging/download-jdk.sh", libs.versions.packaging.jdk.get(), platform, temurinJdk(platform).get().asFile.path)
}

// jlink only links jmods from its own exact JDK build, so it runs from a Linux Temurin of the same version as the Windows jmods.
val downloadWindowsJdk = downloadTemurinJdk("windows")
val downloadLinuxJdk = downloadTemurinJdk("linux")

val windowsRuntime = layout.buildDirectory.dir("windows/runtime")
val linkWindowsRuntime by tasks.registering(Exec::class) {
    dependsOn(downloadWindowsJdk, downloadLinuxJdk)
    inputs.dir(temurinJdk("windows").map { it.dir("jmods") })
    outputs.dir(windowsRuntime)
    doFirst { outputs.files.singleFile.deleteRecursively() }
    commandLine(
        temurinJdk("linux").get().file("bin/jlink").asFile.path,
        "--module-path", temurinJdk("windows").get().dir("jmods").asFile.path,
        "--add-modules", "java.desktop,java.net.http,java.logging,java.management,jdk.crypto.ec,jdk.security.auth,jdk.unsupported,jdk.zipfs",
        "--strip-debug", "--no-header-files", "--no-man-pages", "--compress=zip-6",
        "--output", windowsRuntime.get().asFile.path,
    )
}

val windowsApp = layout.buildDirectory.dir("windows/app")
val nsis = providers.environmentVariable("MAKENSIS").orElse("makensis")
val windowsLauncherFile = layout.buildDirectory.file("windows/launcher/Reseam Manager.exe")
val windowsLauncher by tasks.registering(Exec::class) {
    inputs.files("packaging/windows/launcher.nsi", "packaging/windows/icon.ico")
    inputs.property("jvmArgs", desktopJvmArgs)
    outputs.file(windowsLauncherFile)
    doFirst { outputs.files.singleFile.parentFile.mkdirs() }
    commandLine(
        nsis.get(), "-DOUTPUT_FILE=${windowsLauncherFile.get().asFile.path}", "-DJVM_ARGS=${desktopJvmArgs.joinToString(" ")}",
        "packaging/windows/launcher.nsi",
    )
}

abstract class VerifyWindowsSdk : DefaultTask() {
    @get:InputFiles
    abstract val classpath: ConfigurableFileCollection

    @TaskAction
    fun verify() {
        val native = "native/windows-x86_64/reseam_sdk_native_jni.dll"
        check(classpath.files.filter { it.extension == "jar" }.any { file -> ZipFile(file).use { it.getEntry(native) != null } }) {
            "The Reseam JVM SDK must bundle $native before a Windows installer can be released. Rebuild or update app.reseam:reseam-sdk."
        }
    }
}

val verifyWindowsSdk by tasks.registering(VerifyWindowsSdk::class) {
    classpath.from(windowsRuntimeClasspath)
}

val stageWindowsApp by tasks.registering(Sync::class) {
    dependsOn("jvmJar", linkWindowsRuntime, windowsLauncher)
    filePermissions { unix("rw-r--r--") }
    dirPermissions { unix("rwxr-xr-x") }
    from(tasks.named("jvmJar")) { into("lib") }
    from(windowsRuntimeClasspath) {
        into("lib")
        val artifacts = windowsRuntimeClasspath.incoming.artifacts.resolvedArtifacts
        eachFile {
            val component = artifacts.get().single { it.file == file }.id.componentIdentifier
            if (component is ModuleComponentIdentifier) name = "${component.group}-$name"
        }
    }
    from(windowsRuntime) { into("runtime") }
    from("packaging/windows/icon.ico")
    from(windowsLauncherFile)
    into(windowsApp)
}

val windowsPackages = layout.buildDirectory.dir("compose/binaries/main/windows")
val packageWindows by tasks.registering(Exec::class) {
    dependsOn(stageWindowsApp)
    inputs.dir(windowsApp)
    inputs.file("packaging/windows/installer.nsi")
    inputs.property("version", managerVersion)
    outputs.file(windowsPackages.map { it.file("reseam-manager-$managerVersion-windows-x64.exe") })
    doFirst { outputs.files.singleFile.parentFile.mkdirs() }
    commandLine(
        nsis.get(), "-DAPP_DIR=${windowsApp.get().asFile.path}", "-DVERSION=$managerVersion", "-DRELEASE=$managerRelease",
        "-DOUTPUT_DIR=${windowsPackages.get().asFile.path}", "packaging/windows/installer.nsi",
    )
}

val stageRelease by tasks.registering(Sync::class) {
    dependsOn("assembleRelease", "packageDistributionForCurrentOS", packageArch, packageWindows, verifyWindowsSdk)
    from(layout.buildDirectory.dir("outputs/apk/release")) {
        include("*.apk")
        rename("composeApp-(.+)-release\\.apk", "reseam-manager-$managerVersion-$1.apk")
    }
    from(layout.buildDirectory.dir("compose/binaries/main/deb"))
    from(layout.buildDirectory.dir("compose/binaries/main/rpm"))
    from(layout.buildDirectory.dir("compose/binaries/main/arch"))
    from(windowsPackages)
    into(layout.buildDirectory.dir("release"))
}
