plugins {
    kotlin("jvm") version "2.4.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20"
    `maven-publish`
}
group = "io.github.gaboron"
version = "0.1.6"
java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))
sourceSets.test { java.setSrcDirs(listOf("test")) }
kotlin.sourceSets.test { kotlin.setSrcDirs(listOf("test")) }

repositories {
    maven("https://maven-central.storage-download.googleapis.com/maven2/")
    mavenCentral()
    google { content { includeGroupByRegex("androidx\\..*") } }
    maven("https://jitpack.io") { content { includeGroup("com.github.Moriafly.spw-workshop-api") } }
}

dependencies {
    compileOnly(kotlin("stdlib"))
    compileOnly(kotlin("metadata-jvm", "2.4.10"))
    testImplementation(kotlin("metadata-jvm", "2.4.10"))
    testImplementation(kotlin("stdlib"))
    compileOnly("org.jetbrains.compose.desktop:desktop:1.13.0-rc01")
    compileOnly("io.github.moriafly:salt-ui:3.1.0-alpha02")
    compileOnly("org.ow2.asm:asm:9.10.1")
    testImplementation("org.ow2.asm:asm:9.10.1")
    compileOnly("com.github.Moriafly.spw-workshop-api:spw-workshop-api:0.1.0-dev25") { isTransitive = false }
}

configurations.testCompileOnly { extendsFrom(configurations.compileOnly.get()) }
kotlin.compilerOptions.moduleName.set("spw-hook-helper")
java.withSourcesJar()
tasks.withType<Jar>().configureEach {
    // Consumers embed this package subtree, including the license and attribution.
    from(files("LICENSE", "NOTICE")) { into("io/github/gaboron/spwhooks") }
}

publishing.publications.create<MavenPublication>("library") {
    from(components["java"])
    pom.licenses {
        license {
            name.set("GPL-3.0-only")
            url.set("https://www.gnu.org/licenses/gpl-3.0.html")
        }
    }
}

val verifyPoints = tasks.register<JavaExec>("verifyPoints") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.gaboron.spwhooks.Verify")
    val archive = providers.gradleProperty("spwArchive").orNull?.let { file(it) }
    archive?.let { inputs.file(it) }
    args(project.version, archive?.absolutePath.orEmpty())
}
// The suite has a main entry point and needs no test framework.
tasks.test {
    dependsOn(verifyPoints)
    enabled = false
}
