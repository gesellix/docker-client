package de.gesellix.docker.client.authentication

import de.gesellix.docker.authentication.AuthConfig
import de.gesellix.docker.authentication.AuthConfigReader
import de.gesellix.docker.engine.DockerConfigReader
import de.gesellix.docker.engine.DockerEnv
import de.gesellix.docker.remote.api.EngineApiClient
import spock.lang.Specification
import spock.lang.Unroll

/**
 * Characterization tests for the image reference to registry resolution,
 * which had no unit test coverage.
 */
class ManageAuthenticationClientCharacterizationTest extends Specification {

  AuthConfigReader authConfigReader = Mock(AuthConfigReader)
  ManageAuthenticationClient service = new ManageAuthenticationClient(Mock(EngineApiClient), authConfigReader, Mock(DockerConfigReader))

  static final String OFFICIAL_INDEX = new DockerEnv().indexUrl_v1
  static final String HEX64 = "a" * 64

  @Unroll
  def "splitDockerDomain('#name') -> [#domain, #remainder]"() {
    expect:
    service.splitDockerDomain(name) == [domain, remainder]

    where:
    name                         | domain              | remainder
    "ubuntu"                     | "docker.io"         | "library/ubuntu"
    "ubuntu:22.04"               | "docker.io"         | "library/ubuntu:22.04"
    "foo/bar"                    | "docker.io"         | "foo/bar"
    "index.docker.io/foo"        | "docker.io"         | "library/foo"
    "docker.io/foo/bar"          | "docker.io"         | "foo/bar"
    "localhost/foo"              | "localhost"         | "foo"
    "localhost:5000/foo:tag"     | "localhost:5000"    | "foo:tag"
    "example.com/foo/bar"        | "example.com"       | "foo/bar"
    "quay.io/org/img@sha256:abc" | "quay.io"           | "org/img@sha256:abc"
  }

  def "validateIndexName maps the legacy domain"() {
    expect:
    service.validateIndexName("index.docker.io") == "docker.io"
    service.validateIndexName("quay.io") == "quay.io"
  }

  @Unroll
  def "validateIndexName rejects '#name'"() {
    when:
    service.validateIndexName(name)

    then:
    def e = thrown(IllegalStateException)
    e.message == "Invalid index name (${name}). Cannot begin or end with a hyphen."

    where:
    name << ["-foo", "foo-"]
  }

  def "getNamed returns the reference or its repo"() {
    expect:
    service.getNamed([domain: "d", path: "p"]) == [domain: "d", path: "p"]
    service.getNamed([repo: [domain: "d", path: "p"], tag: "t"]) == [domain: "d", path: "p"]
  }

  def "getNamed fails without domain"() {
    when:
    service.getNamed([repo: [domain: "", path: "p"], tag: "t"])

    then:
    thrown(IllegalStateException)
  }

  @Unroll
  def "resolveAuthConfigForImage('#image') reads auth for '#expectedKey'"() {
    given:
    def authConfig = new AuthConfig(username: "user")

    when:
    def result = service.resolveAuthConfigForImage(image)

    then:
    1 * authConfigReader.readAuthConfig(expectedKey, null) >> authConfig
    result == authConfig

    where:
    image                                | expectedKey
    "ubuntu"                             | OFFICIAL_INDEX
    "ubuntu:latest"                      | OFFICIAL_INDEX
    "index.docker.io/foo/bar"            | OFFICIAL_INDEX
    "docker.io/foo/bar"                  | OFFICIAL_INDEX
    "localhost:5000/foo:tag"             | "localhost:5000"
    "quay.io/org/img"                    | "quay.io"
    "quay.io/org/img@sha256:${"0" * 64}" | "quay.io"
  }

  @Unroll
  def "resolveAuthConfigForImage('#image') fails with #exception.simpleName"() {
    when:
    service.resolveAuthConfigForImage(image)

    then:
    def e = thrown(exception)
    e.message == message

    where:
    image                      | exception                | message
    "Ubuntu"                   | IllegalArgumentException | "invalid reference format: repository name must be lowercase"
    "example.com/Foo"          | IllegalArgumentException | "invalid reference format: repository name must be lowercase"
    "-example.com/foo"         | IllegalArgumentException | "invalid reference format"
  }

  def "a 64-byte hex string is NOT rejected (current behaviour, looks like a bug: String.matches() is called on the regex)"() {
    when:
    service.resolveAuthConfigForImage(HEX64)

    then:
    notThrown(IllegalArgumentException)
    1 * authConfigReader.readAuthConfig(OFFICIAL_INDEX, null)
  }

  def "retrieveEncodedAuthTokenForImage encodes the resolved auth config"() {
    given:
    def authConfig = new AuthConfig(username: "user", password: "secret", serveraddress: "quay.io")

    when:
    def token = service.retrieveEncodedAuthTokenForImage("quay.io/org/img")

    then:
    1 * authConfigReader.readAuthConfig("quay.io", null) >> authConfig
    token == service.encodeAuthConfig(authConfig)
    new String(Base64.decoder.decode(token)) == '{"password":"secret","serveraddress":"quay.io","username":"user"}'
  }

  def "encodeAuthConfig uses standard base64 with padding"() {
    expect:
    service.encodeAuthConfig(new AuthConfig(username: "u")) == Base64.encoder.encodeToString('{"username":"u"}'.bytes)
    service.encodeAuthConfig(new AuthConfig(username: "u")) == "eyJ1c2VybmFtZSI6InUifQ=="
  }

  def "encodeAuthConfigs encodes a map of auth configs"() {
    expect:
    new String(Base64.decoder.decode(service.encodeAuthConfigs(["a": new AuthConfig(username: "u")]))) == '{"a":{"username":"u"}}'
    new String(Base64.decoder.decode(service.encodeAuthConfigs([:]))) == '{}'
  }

  def "getAllAuthConfigs returns an empty map for a missing or empty docker config"() {
    given:
    DockerConfigReader dockerConfigReader = Mock(DockerConfigReader)
    def client = new ManageAuthenticationClient(Mock(EngineApiClient), authConfigReader, dockerConfigReader)

    when:
    def none = client.getAllAuthConfigs()
    def empty = client.getAllAuthConfigs(new File("config.json"))

    then:
    1 * dockerConfigReader.readDockerConfigFile(null) >> null
    1 * dockerConfigReader.readDockerConfigFile(new File("config.json")) >> [:]
    0 * authConfigReader.getCredentialsStore(_)
    none == [:]
    empty == [:]
  }

  def "getAllAuthConfigs delegates to the credentials store of the docker config"() {
    given:
    DockerConfigReader dockerConfigReader = Mock(DockerConfigReader)
    def client = new ManageAuthenticationClient(Mock(EngineApiClient), authConfigReader, dockerConfigReader)
    def parsed = [auths: ["quay.io": [auth: "x"]]]
    def credsStore = Mock(de.gesellix.docker.authentication.CredsStore)
    def authConfigs = ["quay.io": new AuthConfig(username: "u")]

    when:
    def result = client.getAllAuthConfigs()

    then:
    1 * dockerConfigReader.readDockerConfigFile(null) >> parsed
    1 * authConfigReader.getCredentialsStore(parsed) >> credsStore
    1 * credsStore.getAuthConfigs() >> authConfigs
    result == authConfigs
  }

  def "validateIndexName fails for null (current behaviour)"() {
    when:
    service.validateIndexName(null)

    then:
    thrown(NullPointerException)
  }
}
