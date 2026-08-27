plugins {
    java
}

group = "mc.poormc"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Paper 26.1 uses the new versioning scheme: <mcversion>.build.<build>-<status>
    // "26.1.2.build.+" is the SNAPSHOT equivalent - it resolves the newest build.
    // Pin an exact build (e.g. "26.1.2.build.23-alpha") if you want reproducibility.
    compileOnly("io.papermc.paper:paper-api:26.1.2.build.+")
}

// Minecraft 26.1 and newer require Java 25, so that is what we compile against.
// Needs Gradle 9.1.0 or newer - that is the first release that runs on JDK 25.
java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.processResources {
    filteringCharset = "UTF-8"
}

tasks.jar {
    archiveFileName.set("PoorEChest-$version.jar")
}

// PoorEChest shades nothing, so the plain `jar` task produces the final plugin.
tasks.build {
    dependsOn(tasks.jar)
}
