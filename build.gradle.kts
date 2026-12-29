plugins {
  id("maven-publish")
  id("io.github.ben-manes.versions") version "0.67.0"
  id("org.sonatype.gradle.plugins.scan") version "4.2.0-02"
  id("io.freefair.maven-central.validate-poms") version "9.8.3"
  id("io.github.gradle-nexus.publish-plugin") version "2.0.0"
}

val dependencyVersions = listOf(
  "net.bytebuddy:byte-buddy:1.18.17",
  "net.bytebuddy:byte-buddy-agent:1.18.17",
  "org.objenesis:objenesis:3.6",
  "org.apache.commons:commons-compress:1.28.0",
  "org.apache.commons:commons-lang3:3.22.0",
  "org.bouncycastle:bcpkix-jdk18on:1.87",
  "org.apache.groovy:groovy:${libs.versions.groovy.get()}",
  "org.apache.groovy:groovy-json:${libs.versions.groovy.get()}",
  "org.jetbrains:annotations:26.1.0",
  "org.junit:junit-bom:6.1.3",
  // also required by transitive dependencies (e.g. de.gesellix:docker-compose)
  "com.google.re2j:re2j:${libs.versions.re2j.get()}",
)

val dependencyVersionsByGroup = mapOf<String, String>()

subprojects {
  repositories {
//    mavenLocal()
//    fun findProperty(s: String) = project.findProperty(s) as String?
//    listOf(
//      "docker-client/*"
//    ).forEach { repo ->
//      maven {
//        name = "github"
//        setUrl("https://maven.pkg.github.com/$repo")
//        credentials {
//          username = System.getenv("PACKAGE_REGISTRY_USER") ?: findProperty("github.package-registry.username")
//          password = System.getenv("PACKAGE_REGISTRY_TOKEN") ?: findProperty("github.package-registry.password")
//        }
//      }
//    }
    mavenCentral()
  }
}

allprojects {
  configurations.all {
    resolutionStrategy {
      failOnVersionConflict()
      force(dependencyVersions)
      eachDependency {
        val forcedVersion = dependencyVersionsByGroup[requested.group]
        if (forcedVersion != null) {
          useVersion(forcedVersion)
        }
      }
      // https://docs.gradle.org/current/userguide/resolution_rules.html
      dependencySubstitution {
        substitute(module("org.bouncycastle:bcpkix-jdk15on"))
            .using(module("org.bouncycastle:bcpkix-jdk18on:1.87"))
      }
    }
  }
}

ossIndexAudit {
  username = System.getenv("SONATYPE_INDEX_USERNAME") ?: findProperty("sonatype.index.username")
  password = System.getenv("SONATYPE_INDEX_PASSWORD") ?: findProperty("sonatype.index.password")
}

fun findProperty(s: String) = project.findProperty(s) as String?

val isSnapshot = project.version == "unspecified"
nexusPublishing {
  repositories {
    if (!isSnapshot) {
      sonatype {
        // 'sonatype' is pre-configured for Sonatype Nexus (OSSRH) which is used for The Central Repository
        // optional, can reduce execution time by even 10 seconds; without it, the plugin looks the profile up by the group
        stagingProfileId.set((System.getenv("SONATYPE_STAGING_PROFILE_ID") ?: findProperty("sonatype.staging.profile.id"))?.ifBlank { null })
        username.set(System.getenv("SONATYPE_USERNAME") ?: findProperty("sonatype.username"))
        password.set(System.getenv("SONATYPE_PASSWORD") ?: findProperty("sonatype.password"))
        nexusUrl.set(uri("https://ossrh-staging-api.central.sonatype.com/service/local/"))
        snapshotRepositoryUrl.set(uri("https://central.sonatype.com/repository/maven-snapshots/"))
      }
    }
  }
}

//project.apply("debug.gradle.kts")
