package de.gesellix.docker.client

import de.gesellix.docker.engine.DockerClientConfig
import de.gesellix.docker.engine.DockerEnv
import spock.lang.Specification

/**
 * Covers the DockerClientImpl constructors and setters used by consumers
 * like the gradle-docker-plugin (e.g. `new DockerClientImpl(DockerEnv, Proxy)` and `dockerClient.env`).
 */
class DockerClientImplCharacterizationTest extends Specification {

  def "constructor with dockerHost"() {
    when:
    def client = new DockerClientImpl("tcp://example.com:2375")

    then:
    client.env.dockerHost == "tcp://example.com:2375"
    client.dockerClientConfig.env.is(client.env)
    client.proxy == Proxy.NO_PROXY
  }

  def "constructor with env and proxy"() {
    given:
    def env = new DockerEnv("tcp://example.com:2375")
    def proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("proxy.example.com", 3128))

    when:
    def client = new DockerClientImpl(env, proxy)

    then:
    client.env.is(env)
    client.proxy.is(proxy)
  }

  def "setEnv re-creates the internal clients and keeps the proxy"() {
    given:
    def proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("proxy.example.com", 3128))
    def client = new DockerClientImpl(new DockerEnv("tcp://one.example.com:2375"), proxy)
    def oldEngineApiClient = client.engineApiClient
    def oldManageContainer = client.manageContainer

    when:
    client.setEnv(new DockerEnv("tcp://two.example.com:2375"))

    then:
    client.env.dockerHost == "tcp://two.example.com:2375"
    client.proxy.is(proxy)
    !client.engineApiClient.is(oldEngineApiClient)
    !client.manageContainer.is(oldManageContainer)
  }

  def "setDockerClientConfig re-applies the config"() {
    given:
    def client = new DockerClientImpl("tcp://one.example.com:2375")
    def config = new DockerClientConfig("tcp://two.example.com:2375")

    when:
    client.setDockerClientConfig(config)

    then:
    client.dockerClientConfig.is(config)
    client.env.dockerHost == "tcp://two.example.com:2375"
  }
}
