// Deprecated variant: publishes the library as de.gesellix:docker-client:<version>-groovy-4.
//
// The library doesn't depend on Groovy anymore, so the -groovy-4 versions are obsolete.
// They are still published for a while, so that consumers pinned to the suffix get updates and see why
// they should switch. The variant contains the same classes as :client, plus a marker resource that makes
// the library log a deprecation warning (see de.gesellix.docker.client.DeprecatedArtifactVariant).
// Its POM relocates Maven users to the plain version, Maven logs that as a warning at build time.
//
// The variant can't depend on :client's artifact: both are the same module (de.gesellix:docker-client),
// so Gradle and Maven would drop such a dependency. That's why the sources are compiled here, too,
// with the same dependencies as :client.

plugins {
  id("java-library")
  id("maven-publish")
  id("signing")
  id("io.github.ben-manes.versions")
  id("org.sonatype.gradle.plugins.scan")
  id("io.freefair.maven-central.validate-poms")
}

evaluationDependsOn(":client")

val clientProject = project(":client")
val clientVersion = clientProject.extra["artifactVersion"] as String
val variantVersion = "${clientVersion}-groovy-4"
val deprecationMessage = "de.gesellix:docker-client:${variantVersion} is deprecated:" +
    " the library doesn't depend on Groovy anymore." +
    " Please use de.gesellix:docker-client:${clientVersion} instead," +
    " the -groovy-4 versions will be discontinued."

// Same dependencies and constraints as :client (main only), so that both artifacts behave the same.
listOf("api", "implementation", "compileOnly", "runtimeOnly").forEach { name ->
  val source = clientProject.configurations[name]
  source.dependencies.forEach { dependencies.add(name, it.copy()) }
  source.dependencyConstraints.forEach { dependencies.constraints.add(name, it) }
}

java {
  toolchain {
    languageVersion.set(JavaLanguageVersion.of(17))
  }
}

val deprecationMarker by tasks.registering {
  val outputDir = layout.buildDirectory.dir("generated/deprecation-marker")
  val message = deprecationMessage
  inputs.property("message", message)
  outputs.dir(outputDir)
  doLast {
    outputDir.get().asFile.deleteRecursively()
    // must match de.gesellix.docker.client.DeprecatedArtifactVariant.MARKER (checked by DeprecatedVariantMarkerTest)
    val marker = outputDir.get().file("META-INF/de.gesellix/docker-client/deprecated-variant.properties").asFile
    marker.parentFile.mkdirs()
    marker.writeText("message=${message}\n", Charsets.ISO_8859_1)
  }
}

sourceSets {
  main {
    java {
      setSrcDirs(clientProject.sourceSets["main"].java.srcDirs)
    }
    resources {
      setSrcDirs(clientProject.sourceSets["main"].resources.srcDirs)
      srcDir(deprecationMarker)
    }
  }
}

dependencies {
  testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.1.3")
}

tasks {
  withType<JavaCompile> {
    options.encoding = "UTF-8"
  }

  withType<Test> {
    useJUnitPlatform()
  }
}

val javadocJar by tasks.registering(Jar::class) {
  dependsOn("classes")
  archiveClassifier.set("javadoc")
  from(tasks.javadoc)
}

val sourcesJar by tasks.registering(Jar::class) {
  dependsOn("classes")
  archiveClassifier.set("sources")
  from(sourceSets.main.get().allSource)
}

artifacts {
  add("archives", sourcesJar.get())
  add("archives", javadocJar.get())
}

fun findProperty(s: String) = project.findProperty(s) as String?

val publicationName = "dockerClient"
publishing {
  repositories {
    maven {
      name = "GitHubPackages"
      url = uri("https://maven.pkg.github.com/${property("github.package-registry.owner")}/${property("github.package-registry.repository")}")
      credentials {
        username = System.getenv("GITHUB_ACTOR") ?: findProperty("github.package-registry.username")
        password = System.getenv("GITHUB_TOKEN") ?: findProperty("github.package-registry.password")
      }
    }
  }
  publications {
    register(publicationName, MavenPublication::class) {
      pom {
        name.set("docker-client")
        description.set("Deprecated variant of de.gesellix:docker-client, please use the version without the -groovy-4 suffix")
        url.set("https://github.com/gesellix/docker-client")
        licenses {
          license {
            name.set("MIT")
            url.set("https://opensource.org/licenses/MIT")
          }
        }
        developers {
          developer {
            id.set("gesellix")
            name.set("Tobias Gesellchen")
            email.set("tobias@gesellix.de")
          }
        }
        scm {
          connection.set("scm:git:github.com/gesellix/docker-client.git")
          developerConnection.set("scm:git:ssh://github.com/gesellix/docker-client.git")
          url.set("https://github.com/gesellix/docker-client")
        }
        distributionManagement {
          relocation {
            groupId.set("de.gesellix")
            artifactId.set("docker-client")
            version.set(clientVersion)
            message.set(deprecationMessage)
          }
        }
      }
      artifactId = "docker-client"
      version = variantVersion
      from(components["java"])
      artifact(sourcesJar.get())
      artifact(javadocJar.get())
    }
  }
}

signing {
  // snapshots are published without a signature
  isRequired = project.version != "unspecified"
  val signingKey: String? by project
  val signingPassword: String? by project
  useInMemoryPgpKeys(signingKey, signingPassword)
  sign(publishing.publications[publicationName])
}
