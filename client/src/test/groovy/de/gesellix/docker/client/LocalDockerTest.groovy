package de.gesellix.docker.client

import de.gesellix.docker.remote.api.SystemInfo
import de.gesellix.docker.remote.api.SystemVersion
import spock.lang.Specification
import spock.lang.Unroll

/**
 * Covers the LocalDocker helpers that accept a DockerClient.
 * The variants without a client create a DockerClientImpl and need a Docker engine.
 */
class LocalDockerTest extends Specification {

  @Unroll
  def "isNativeWindows for #os/#arch is #expected"() {
    given:
    DockerClient client = Mock(DockerClient)
    client.version() >> new EngineResponseContent<SystemVersion>(new SystemVersion().tap { it.os = os; it.arch = arch })

    expect:
    LocalDocker.isNativeWindows(client) == expected

    where:
    os        | arch    | expected
    "windows" | "amd64" | true
    "windows" | "arm64" | false
    "linux"   | "amd64" | false
    null      | null    | false
  }

  def "isNativeWindows wraps failures"() {
    given:
    DockerClient client = Mock(DockerClient)
    client.version() >> { throw new IllegalStateException("boom") }

    when:
    LocalDocker.isNativeWindows(client)

    then:
    def e = thrown(RuntimeException)
    e.cause instanceof IllegalStateException
  }

  @Unroll
  def "isPausable for #platform/#isolation is #expected"() {
    given:
    DockerClient client = Mock(DockerClient)
    client.info() >> new EngineResponseContent<SystemInfo>(new SystemInfo().tap { it.osType = platform; it.isolation = isolation })

    expect:
    LocalDocker.isPausable(client) == expected

    where:
    platform  | isolation                       | expected
    "linux"   | null                            | true
    "windows" | SystemInfo.Isolation.Hyperv     | true
    "windows" | SystemInfo.Isolation.Process    | false
  }

  def "getDaemonPlatform and getDaemonIsolation read the system info"() {
    given:
    DockerClient client = Mock(DockerClient)
    client.info() >> new EngineResponseContent<SystemInfo>(new SystemInfo().tap { it.osType = "linux"; it.isolation = SystemInfo.Isolation.Default })

    expect:
    LocalDocker.getDaemonPlatform(client) == "linux"
    LocalDocker.getDaemonIsolation(client) == SystemInfo.Isolation.Default
  }
}
