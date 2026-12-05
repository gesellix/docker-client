package de.gesellix.docker.client.container

import de.gesellix.docker.remote.api.EngineApiClient
import de.gesellix.docker.remote.api.client.ContainerApi
import de.gesellix.docker.remote.api.client.ExecApi
import de.gesellix.docker.remote.api.core.Frame
import de.gesellix.docker.remote.api.core.StreamCallback
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import spock.lang.Specification
import spock.lang.Timeout

import java.time.Duration
import java.util.function.Predicate

/**
 * Characterization tests for paths without unit test coverage,
 * including Groovy truthiness and default parameter semantics.
 */
class ManageContainerClientCharacterizationTest extends Specification {

  EngineApiClient client = Mock(EngineApiClient)
  ContainerApi containerApi = Mock(ContainerApi)
  ExecApi execApi = Mock(ExecApi)
  ManageContainerClient service = new ManageContainerClient(client)

  def setup() {
    client.containerApi >> containerApi
    client.execApi >> execApi
  }

  def "ps(Map) defaults and json-encoded filters"() {
    when:
    service.ps([:])
    service.ps((Map) null)
    service.ps([all: false, limit: 5, size: true, filters: [status: ["running"]]])

    then:
    2 * containerApi.containerList(true, null, false, null)
    1 * containerApi.containerList(false, 5, true, '{"status":["running"]}')
  }

  def "ps(Map) does not modify the caller's query"() {
    given:
    Map<String, Object> query = [filters: [status: ["running"]]]

    when:
    service.ps(query)

    then:
    query == [filters: [status: ["running"]]]
  }

  def "ps(Boolean, ...) maps null to defaults"() {
    when:
    service.ps()
    service.ps(null, null, null, null)
    service.ps(false)

    then:
    2 * containerApi.containerList(true, null, false, null)
    1 * containerApi.containerList(false, null, false, null)
  }

  def "stop with seconds, null, and default timeout"() {
    when:
    service.stop("c", 3)
    service.stop("c", (Integer) null)
    service.stop("c", (Duration) null)
    service.stop("c")

    then:
    1 * containerApi.containerStop("c", 3)
    3 * containerApi.containerStop("c", 10)
  }

  def "top treats an empty psArgs like null"() {
    when:
    service.top("c", "")
    service.top("c")

    then:
    2 * containerApi.containerTop("c", null)
  }

  def "rm with default query"() {
    when:
    service.rm("c")
    service.rm("c", [v: true, force: true, link: false])

    then:
    1 * containerApi.containerDelete("c", null, null, null)
    1 * containerApi.containerDelete("c", true, true, false)
  }

  def "createContainer and run default to empty name and auth"() {
    given:
    def request = new de.gesellix.docker.remote.api.ContainerCreateRequest().tap { image = "img" }

    when:
    service.createContainer(request)

    then:
    1 * containerApi.containerCreate(request, "")
  }

  def "createContainer requires an image"() {
    when:
    service.createContainer(new de.gesellix.docker.remote.api.ContainerCreateRequest(), "name")

    then:
    def e = thrown(IllegalArgumentException)
    e.message == "'Image' missing in containerCreateRequest"
  }

  def "logs with null query uses defaults"() {
    given:
    def callback = Mock(StreamCallback)

    when:
    service.logs("c", null, callback, Duration.ofSeconds(1))

    then:
    1 * containerApi.containerLogs("c", true, true, true, 0, null, false, "all", callback, 1000L)
  }

  def "exec with default and partial execConfig"() {
    given:
    def callback = Mock(StreamCallback)

    when:
    service.exec("c", ["ls"], callback, Duration.ofSeconds(1))
    service.exec("c", ["ls"], callback, Duration.ofSeconds(1), [Tty: true])

    then:
    1 * execApi.containerExec("c", { it.attachStdin == false && it.attachStdout && it.attachStderr && it.tty == false && it.cmd == ["ls"] }) >> new de.gesellix.docker.remote.api.IDResponse("e1")
    1 * execApi.execStart("e1", { it.detach == false && it.tty == false }, callback, 1000L)
    1 * execApi.containerExec("c", { it.tty == true }) >> new de.gesellix.docker.remote.api.IDResponse("e2")
    1 * execApi.execStart("e2", { it.detach == false && it.tty == true }, callback, 1000L)
  }

  def "extractFile returns the content of the single tar entry"() {
    given:
    byte[] content = "file content".bytes
    ByteArrayOutputStream tar = new ByteArrayOutputStream()
    new TarArchiveOutputStream(tar).withCloseable { out ->
      TarArchiveEntry entry = new TarArchiveEntry("file.txt")
      entry.size = content.length
      out.putArchiveEntry(entry)
      out.write(content)
      out.closeArchiveEntry()
    }

    when:
    byte[] result = service.extractFile("c", "/path/to/file.txt")

    then:
    1 * containerApi.containerArchive("c", "/path/to/file.txt") >> new ByteArrayInputStream(tar.toByteArray())
    result == content
  }

  @Timeout(10)
  def "waitForLogEvent returns when a frame matches and sets tail=1 on the caller's query"() {
    given:
    Map<String, Object> query = [follow: true]
    Frame matching = new Frame(Frame.StreamType.STDOUT, "ready".bytes)

    when:
    service.waitForLogEvent("c", query, { Frame f -> new String(f.payload) == "ready" } as Predicate<Frame>, Duration.ofSeconds(5))

    then:
    1 * containerApi.containerLogs("c", true, true, true, 0, null, false, "1", _, 5000L) >> { args ->
      StreamCallback<Frame> callback = args[8]
      callback.onNext(new Frame(Frame.StreamType.STDOUT, "noise".bytes))
      callback.onNext(matching)
    }
    query.tail == 1
  }

  @Timeout(10)
  def "waitForLogEvent returns when the log stream finishes without a match"() {
    when:
    service.waitForLogEvent("c", [:], { Frame f -> false } as Predicate<Frame>, Duration.ofSeconds(5))

    then:
    1 * containerApi.containerLogs(*_) >> { args -> (args[8] as StreamCallback).onFinished() }
  }

  def "commit coerces Map values the Groovy way and adds the container to a non-empty query (current behaviour)"() {
    given:
    def imageApi = Mock(de.gesellix.docker.remote.api.client.ImageApi)
    client.imageApi >> imageApi
    Map query = [repo: "r", pause: "false", tag: 42]
    Map config = [Cmd: "sh", Tty: "", StopTimeout: "5", Env: ["A=1"], Entrypoint: ["a", "b"], Labels: [l: "v"], AttachStdin: 1]

    when:
    service.commit("c", query, config)

    then:
    1 * imageApi.imageCommit("c", "r", "42", null, null, true, null, { de.gesellix.docker.remote.api.ContainerConfig cfg ->
      cfg.cmd == ["sh"] && cfg.tty == false && cfg.stopTimeout == 5 && cfg.env == ["A=1"] &&
          cfg.entrypoint == ["a", "b"] && cfg.labels == [l: "v"] && cfg.attachStdin == true &&
          cfg.hostname == null && cfg.openStdin == null && cfg.healthcheck != null
    })
    query.container == "c"
  }

  def "commit with an empty query does not modify it"() {
    given:
    def imageApi = Mock(de.gesellix.docker.remote.api.client.ImageApi)
    client.imageApi >> imageApi
    Map query = [:]

    when:
    service.commit("c", query)

    then:
    1 * imageApi.imageCommit("c", null, null, null, null, null, null, _)
    query == [:]
  }

  def "logs and ps coerce Map values the Groovy way (current behaviour)"() {
    when:
    service.logs("c", [follow: "false", since: "10", until: 20L, timestamps: 1, tail: 5], Mock(StreamCallback), Duration.ofSeconds(1))
    service.ps([all: "false", limit: "3", size: ""])

    then:
    1 * containerApi.containerLogs("c", true, true, true, 10, 20, true, "5", _, 1000L)
    1 * containerApi.containerList(true, 3, false, null)
  }

  def "rm coerces query values with Groovy truth"() {
    when:
    service.rm("c", [v: "yes", force: 0])

    then:
    1 * containerApi.containerDelete("c", true, false, null)
  }

  def "exec coerces execConfig values with Groovy truth"() {
    given:
    def callback = Mock(StreamCallback)

    when:
    service.exec("c", ["ls"], callback, Duration.ofSeconds(1), [AttachStdin: "x", Tty: 0, Detach: "y"])

    then:
    1 * execApi.containerExec("c", { it.attachStdin == true && it.tty == false }) >> new de.gesellix.docker.remote.api.IDResponse("e1")
    1 * execApi.execStart("e1", { it.detach == true && it.tty == false }, callback, 1000L)
  }
}
