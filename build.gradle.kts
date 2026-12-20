import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20"
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
    }
}

dependencies {
    compileOnly(kotlin("stdlib"))
    // Metadata 解析使用宿主提供的反射运行时；独立测试补齐，不打入插件包。
    testRuntimeOnly(kotlin("reflect"))

    if (providers.gradleProperty("standalone").orNull == "true") {
        compileOnly("com.github.Moriafly.spw-workshop-api:spw-workshop-api:0.1.0-dev23") {
            isTransitive = false
        }
        compileOnly("org.pf4j:pf4j:3.12.0")
        testRuntimeOnly("org.slf4j:slf4j-simple:2.0.17")
        testRuntimeOnly("net.java.dev.jna:jna-platform:5.17.0")
    } else {
        compileOnly(files("tools/.cache/host-compile-only.jar"))
    }

    compileOnly("org.jetbrains.compose.runtime:runtime-desktop:1.12.2")
    compileOnly("org.jetbrains.compose.foundation:foundation-desktop:1.12.2")
    compileOnly("org.jetbrains.compose.ui:ui-desktop:1.12.2")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

configurations.testImplementation {
    extendsFrom(configurations.compileOnly.get())
}

val pythonExecutable = providers.gradleProperty("pythonExe").orElse("python")

tasks.register<JavaExec>("permissionLifecycleTest") {
    dependsOn("testClasses")
    classpath = sourceSets.test.get().runtimeClasspath
    providers.gradleProperty("spwHostJar").orNull?.let {
        classpath += files(it)
    }
    mainClass.set("io.github.ryanrrt.spw.emby.PermissionLifecycleTest")
    enableAssertions = true
}

mapOf(
        "coreTest" to "io.github.ryanrrt.spw.emby.CoreTest",
        "i18nTest" to "io.github.ryanrrt.spw.emby.i18n.I18nTest",
        "syncTest" to "io.github.ryanrrt.spw.emby.sync.SyncTest",
        "viewRequestTest" to "io.github.ryanrrt.spw.emby.ui.ViewRequestTest",
        "credentialStoreTest" to "io.github.ryanrrt.spw.emby.credentials.CredentialStoreTest",
    )
    .forEach { (taskName, entryPoint) ->
        tasks.register<JavaExec>(taskName) {
            dependsOn("testClasses")
            classpath = sourceSets.test.get().runtimeClasspath
            mainClass.set(entryPoint)
            enableAssertions = true
            jvmArgs("--enable-native-access=ALL-UNNAMED")
        }
    }

tasks.register<JavaExec>("nativeStateTest") {
    dependsOn("testClasses")
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.ryanrrt.spw.emby.NativeStateTest")
    enableAssertions = true
}

tasks.register<JavaExec>("nativeThemeTest") {
    dependsOn("testClasses")
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.ryanrrt.spw.emby.ui.NativeThemeTest")
    enableAssertions = true
}

val remapMetadataFixture =
    tasks.register<Exec>("remapMetadataFixture") {
        dependsOn("testClasses")
        commandLine(
            pythonExecutable.get(),
            "tools/remap_fixture.py",
            "build/classes/kotlin/test",
            "build/fixtures/metadata-renamed.jar",
            "--prefix",
            "io/github/ryanrrt/spw/emby/host/fixtures/",
        )
    }

tasks.register<JavaExec>("metadataRenamingTest") {
    dependsOn(remapMetadataFixture)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.ryanrrt.spw.emby.host.MetadataRenamingTest")
    args("build/fixtures/metadata-renamed.jar")
    enableAssertions = true
}

tasks.register<JavaExec>("hostUiResolverTest") {
    dependsOn(remapMetadataFixture)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.ryanrrt.spw.emby.ui.HostUiResolverTest")
    args("build/fixtures/metadata-renamed.jar")
    enableAssertions = true
}

tasks.register<JavaExec>("hostUiAbiTest") {
    dependsOn("testClasses")
    val hostJar = providers.gradleProperty("spwHostJar").orNull
    classpath =
        if (hostJar != null) {
            files(
                sourceSets.test.get().output,
                sourceSets.main.get().output,
                hostJar,
            )
        } else {
            sourceSets.test.get().runtimeClasspath
        }
    mainClass.set("io.github.ryanrrt.spw.emby.ui.HostUiAbiTest")
    hostJar?.let { args(it) }
    enableAssertions = true
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
