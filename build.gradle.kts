plugins { java }
group = "io.github.gaboron"
version = "1.21.0-dev25-r1"
java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))
sourceSets.test { java.setSrcDirs(listOf("test")) }

val verifyPoints = tasks.register<JavaExec>("verifyPoints") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.gaboron.spwhooks.Verify")
    providers.gradleProperty("spwArchive").orNull?.let { classpath += files(it) }
    args(project.version, providers.gradleProperty("spwArchive").isPresent)
}
// The suite has a main entry point and needs no test framework.
tasks.test {
    dependsOn(verifyPoints)
    enabled = false
}
