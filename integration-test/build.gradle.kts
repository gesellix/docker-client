plugins {
  groovy
  id("io.github.ben-manes.versions")
}

java {
  toolchain {
    languageVersion.set(JavaLanguageVersion.of(17))
  }
}

dependencies {
  constraints {
    implementation("de.gesellix:docker-filesocket") {
      version {
        strictly("[2.0.0-202606131111,3)")
      }
    }
    implementation(libs.remoteApi) {
      version {
        strictly("[2.0.0-202606131148,3)")
      }
    }
    implementation(libs.slf4j) {
      version {
        strictly(libs.versions.slf4jVersionrange.get())
        prefer(libs.versions.slf4j.get())
      }
    }
    listOf(libs.bundles.okhttp).forEach {
      implementation(it) {
        version {
          strictly(libs.versions.okhttpVersionrange.get())
          prefer(libs.versions.okhttp.get())
        }
      }
    }
    listOf(libs.bundles.okio).forEach {
      implementation(it) {
        version {
          strictly(libs.versions.okioVersionrange.get())
        }
      }
    }
    listOf(libs.bundles.moshi).forEach {
      implementation(it) {
        version {
          strictly(libs.versions.moshiVersionrange.get())
        }
      }
    }
    listOf(libs.bundles.kotlin).forEach {
      implementation(it) {
        version {
          strictly(libs.versions.kotlinVersionrange.get())
          prefer(libs.versions.kotlin.get())
        }
      }
    }
  }
  implementation(project(":client"))
  testImplementation(libs.groovyJson)
  testImplementation("com.kohlschutter.junixsocket:junixsocket-core:[2.4,)")
  testImplementation("com.kohlschutter.junixsocket:junixsocket-common:[2.4,)")
  implementation(libs.remoteApi)
  implementation("de.gesellix:docker-filesocket:2.0.202612061116")

  testImplementation("net.jodah:failsafe:2.4.4")
  testImplementation("org.apache.commons:commons-compress:1.28.0")

  testImplementation("org.slf4j:slf4j-api:[1.7,)")
  runtimeOnly("ch.qos.logback:logback-classic:${libs.versions.logbackVersionrange.get()}!!${libs.versions.logback.get()}")

  testImplementation("de.gesellix:docker-registry:2.0.202612062222") {
    // docker-registry pins its own docker-remote-api-client version; use the one from :client
    exclude(group = "de.gesellix", module = "docker-remote-api-client")
  }
  testImplementation("de.gesellix:testutil:[2.0.0-202606131033,3)")
  testImplementation(libs.spock)
  testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.1.3")
  testRuntimeOnly("net.bytebuddy:byte-buddy:1.18.17")
  testImplementation("org.apache.commons:commons-lang3:3.22.0")
  testRuntimeOnly("ch.qos.logback:logback-classic:${libs.versions.logbackVersionrange.get()}!!${libs.versions.logback.get()}")
}

tasks{
  withType<JavaCompile> {
    options.encoding = "UTF-8"
  }

  withType<Test> {
    useJUnitPlatform()
  }
}

tasks.check.get().shouldRunAfter(project(":client").tasks.check)
