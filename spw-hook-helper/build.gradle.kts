plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    `maven-publish`
}

version = "0.1.9"

sourceSets.test { java.setSrcDirs(listOf("test")) }
kotlin.sourceSets.test { kotlin.setSrcDirs(listOf("test")) }

dependencies {
    compileOnly(libs.kotlin.stdlib)
    compileOnly(libs.kotlin.metadata.jvm)
    testImplementation(libs.kotlin.metadata.jvm)
    testImplementation(libs.kotlin.stdlib)
    compileOnly(libs.compose.desktop)
    compileOnly(libs.salt.ui)
    compileOnly(libs.asm)
    testImplementation(libs.asm)
    compileOnly(libs.spw.workshop.api) { isTransitive = false }
}

configurations.testCompileOnly { extendsFrom(configurations.compileOnly.get()) }
kotlin.compilerOptions.moduleName.set("spw-hook-helper")

tasks.withType<Jar>().configureEach {
    // Consumers embed this package subtree, including the license and attribution.
    from(rootProject.files("LICENSE", "NOTICE")) { into("io/github/gaboron/spwhooks") }
}

publishing.publications.create<MavenPublication>("library") {
    from(components["java"])
}

val verifyPoints = tasks.register<JavaExec>("verifyPoints") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.gaboron.spwhooks.Verify")
    val archive = providers.gradleProperty("spwArchive").orNull?.let { rootProject.file(it) }
    archive?.let { inputs.file(it) }
    args(project.version, archive?.absolutePath.orEmpty())
}

// The suite has a main entry point and needs no test framework.
tasks.test {
    dependsOn(verifyPoints)
    enabled = false
}
