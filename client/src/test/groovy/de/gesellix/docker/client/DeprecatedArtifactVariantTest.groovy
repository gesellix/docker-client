package de.gesellix.docker.client

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class DeprecatedArtifactVariantTest extends Specification {

  @TempDir
  Path tempDir

  ClassLoader loaderWith(String markerContent) {
    if (markerContent != null) {
      Path marker = tempDir.resolve(DeprecatedArtifactVariant.MARKER)
      Files.createDirectories(marker.parent)
      Files.write(marker, markerContent.getBytes("ISO-8859-1"))
    }
    return new URLClassLoader([tempDir.toUri().toURL()] as URL[], (ClassLoader) null)
  }

  def "no message without marker"() {
    expect:
    DeprecatedArtifactVariant.message(loaderWith(null)) == null
    DeprecatedArtifactVariant.message(null) == null
  }

  def "the message from the marker"() {
    expect:
    DeprecatedArtifactVariant.message(loaderWith("message=use the plain version\n")) == "use the plain version"
  }

  def "a fallback message for a marker without message"() {
    expect:
    DeprecatedArtifactVariant.message(loaderWith("")).startsWith("This variant of de.gesellix:docker-client is deprecated")
  }

  def "the regular artifact has no marker"() {
    expect:
    DeprecatedArtifactVariant.message(DeprecatedArtifactVariant.classLoader) == null
  }
}
