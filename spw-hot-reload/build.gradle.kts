plugins { java }

sourceSets.test { java.setSrcDirs(listOf("test")) }

dependencies {
    implementation(project(":spw-hook-helper"))
    compileOnly(libs.kotlin.stdlib)
    compileOnly(libs.spw.workshop.api) { isTransitive = false }
    compileOnly("org.pf4j:pf4j:3.12.0")
}

val plugin = tasks.register<Zip>("plugin") {
    archiveExtension.set("spmod")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    into("classes") {
        from(sourceSets.main.get().output)
        from(rootProject.files("LICENSE", "NOTICE"))
        from("manifest") { expand("version" to project.version) }
    }
    into("lib") { from(configurations.runtimeClasspath) }
}
tasks.assemble { dependsOn(plugin) }

val verifyReload = tasks.register<JavaExec>("verifyReload") {
    dependsOn(tasks.testClasses, plugin)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.gaboron.reload.VerifyReload")
    args(plugin.get().archiveFile.get().asFile)
}
tasks.test {
    enabled = false
    dependsOn(verifyReload)
}
