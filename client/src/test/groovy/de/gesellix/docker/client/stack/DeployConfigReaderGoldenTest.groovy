package de.gesellix.docker.client.stack

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.Moshi
import de.gesellix.docker.client.DockerClient
import de.gesellix.docker.client.EngineResponseContent
import de.gesellix.docker.remote.api.NetworkInspect
import de.gesellix.docker.remote.api.SystemVersion
import de.gesellix.testutil.ResourceReader
import spock.lang.Specification

/**
 * Characterization test: pins the complete output of {@link DeployConfigReader#loadCompose}
 * for a feature-rich compose file, so that a re-implementation (e.g. Groovy to Java)
 * can be verified to behave identically, including map ordering.
 *
 * When the output changes intentionally, copy
 * client/build/golden/deploy-stack-config.actual.json
 * over client/src/test/resources/stack-fixture/deploy-stack-config.golden.json.
 */
class DeployConfigReaderGoldenTest extends Specification {

  def "loadCompose converts a feature-rich compose file"() {
    given:
    File composeFile = new ResourceReader().getClasspathResourceAsFile('/stack-fixture/docker-stack.yml', DeployConfigReaderGoldenTest)
    String workingDir = composeFile.parent
    // forward slashes: compose interpolation drops backslashes of Windows paths
    String fixtureDir = workingDir.replace('\\', '/')
    DockerClient dockerClient = Mock(DockerClient)
    dockerClient.version() >> new EngineResponseContent<SystemVersion>(new SystemVersion())
    dockerClient.inspectNetwork("an-ext-network") >> new EngineResponseContent<NetworkInspect>(new NetworkInspect().tap { scope = "swarm" })
    DeployConfigReader reader = new DeployConfigReader(dockerClient)
    Map<String, String> environment = [
        IMAGE_VERSION: "1.2.3",
        SOME_VAR     : "some-value",
        FIXTURE_DIR  : fixtureDir,
    ]

    when:
    DeployStackConfig config = reader.loadCompose("ns", composeFile.newInputStream(), workingDir, environment)

    then:
    String actual = toJson(config)
    String expected = readGolden()
    if (actual != expected) {
      File out = new File("build/golden/deploy-stack-config.actual.json")
      out.parentFile.mkdirs()
      out.text = actual
    }
    actual == expected
  }

  def "loadCompose fails for an external network outside of swarm scope"() {
    given:
    File composeFile = new ResourceReader().getClasspathResourceAsFile('/stack-fixture/docker-stack.yml', DeployConfigReaderGoldenTest)
    DockerClient dockerClient = Mock(DockerClient)
    dockerClient.version() >> new EngineResponseContent<SystemVersion>(new SystemVersion())
    dockerClient.inspectNetwork("an-ext-network") >> new EngineResponseContent<NetworkInspect>(new NetworkInspect().tap { scope = "local" })

    when:
    new DeployConfigReader(dockerClient).loadCompose("ns", composeFile.newInputStream(), composeFile.parent, [IMAGE_VERSION: "1", SOME_VAR: "x", FIXTURE_DIR: composeFile.parent.replace('\\', '/')])

    then:
    def e = thrown(IllegalStateException)
    e.message == "network an-ext-network is declared as external, but is not in 'swarm' scope."
  }

  static String toJson(DeployStackConfig config) {
    // Stable, human-readable representation. Maps keep their insertion order,
    // which is part of the pinned behaviour.
    Map<String, Object> view = new LinkedHashMap<>()
    view.services = config.services
    view.networks = config.networks
    view.secrets = config.secrets.collectEntries { k, v -> [(k): [name: v.name, data: new String(v.data, "UTF-8"), labels: v.labels, driver: v.driver, templating: v.templating]] }
    view.configs = config.configs.collectEntries { k, v -> [(k): [name: v.name, data: new String(v.data, "UTF-8"), labels: v.labels, templating: v.templating]] }
    return new Moshi.Builder().add(BigDecimal, new BigDecimalAdapter()).build().adapter(Map).serializeNulls().indent("  ").toJson(view) + "\n"
  }

  static String readGolden() {
    URL golden = DeployConfigReaderGoldenTest.getResource('/stack-fixture/deploy-stack-config.golden.json')
    return golden ? golden.getText("UTF-8") : "<missing golden file>"
  }

  // toPlainString() makes the exact value visible, e.g. new BigDecimal(0.3) vs. BigDecimal.valueOf(0.3)
  static class BigDecimalAdapter extends JsonAdapter<BigDecimal> {

    @Override
    BigDecimal fromJson(JsonReader reader) {
      return new BigDecimal(reader.nextString())
    }

    @Override
    void toJson(JsonWriter writer, BigDecimal value) {
      if (value == null) {
        writer.nullValue()
      }
      else {
        writer.value(value.toPlainString())
      }
    }
  }
}
