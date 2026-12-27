package de.gesellix.docker.client.filesocket

import de.gesellix.docker.client.DockerClient
import de.gesellix.docker.client.DockerClientImpl
import de.gesellix.docker.client.LocalDocker
import de.gesellix.docker.engine.DockerClientConfig
import de.gesellix.docker.remote.api.EngineApiClient
import de.gesellix.docker.remote.api.EngineApiClientImpl
import de.gesellix.docker.testutil.NpipeExecutable
import groovy.util.logging.Slf4j
import org.apache.commons.lang3.SystemUtils
import spock.lang.Requires
import spock.lang.Specification

import java.util.concurrent.CountDownLatch

import static java.util.concurrent.TimeUnit.SECONDS

/**
 * Talks HTTP to a test server (npipe.exe, see https://github.com/docker-client/test-images) listening on a named pipe.
 * The server isn't a Docker engine: it echoes requests as plain text, prefixed with "[echo]".
 */
@Slf4j
@Requires({ SystemUtils.IS_OS_WINDOWS && LocalDocker.available() })
class HttpOverNamedPipeIntegrationTest extends Specification {

  def "http over named pipe"() {
    given:
    DockerClient docker = new DockerClientImpl()
    File npipeExe = new NpipeExecutable().createNpipeExe(docker)

    // unique, so that a leftover server from an aborted run can't answer instead of ours
    String pipePath = "//./pipe/echo_pipe_${UUID.randomUUID()}"
    Process process = startNpipe(npipeExe, pipePath)

    EngineApiClient httpClient = new EngineApiClientImpl(new DockerClientConfig("npipe://${pipePath}"))

    when:
    // a plain text endpoint, the echo server doesn't return the JSON a typed endpoint would expect
    String response = httpClient.systemApi.systemPing()

    then:
    response.startsWith("[echo]")

    cleanup:
    // npipe.exe is started directly (not via `cmd /c`), so that destroying the process stops the server itself
    process?.destroyForcibly()
    process?.waitFor(5, SECONDS)
  }

  Process startNpipe(File npipeExe, String pipePath) {
    CountDownLatch listening = new CountDownLatch(1)
    def logProcessOutput = { String line ->
      log.info(line)
      if (line.contains(pipePath)) {
        listening.countDown()
      }
    }

    Process process = [npipeExe.absolutePath, pipePath].execute()
    Thread.start { process.in.eachLine logProcessOutput }
    Thread.start { process.err.eachLine logProcessOutput }
    if (!listening.await(10, SECONDS)) {
      process.destroyForcibly()
      throw new IllegalStateException("npipe.exe didn't start listening on ${pipePath} (alive: ${process.alive})")
    }
    return process
  }
}
