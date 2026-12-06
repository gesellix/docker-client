package de.gesellix.docker.testutil

import de.gesellix.docker.client.DockerClient
import de.gesellix.docker.client.LocalDocker
import de.gesellix.docker.remote.api.SwarmInitRequest
import groovy.util.logging.Slf4j

import java.time.Duration
import java.time.Instant

import static de.gesellix.docker.client.TestConstants.CONSTANTS

/**
 * Provides the addresses for swarm init, and changes the swarm mode like {@link DockerClient#initSwarm} and {@link DockerClient#leaveSwarm},
 * and waits on Windows until the engine can reach the registry again.
 * <p>
 * On Windows, changing the swarm mode reconfigures the host's networking: the IP and DNS configuration
 * moves between the network adapter and a Hyper-V switch, and DNS lookups fail for about a second.
 * Tests that pull images right after the change (e.g. by creating services) would fail.
 * <p>
 * Duplicated in docker-remote-api-client (testutil.SwarmUtil), keep both in sync.
 */
@Slf4j
class SwarmUtil {

  /**
   * Upper bound for waiting until the registry is reachable again after a swarm mode change.
   */
  static final Duration REGISTRY_WAIT_TIMEOUT = Duration.ofSeconds(60)

  /**
   * Number of consecutive successful registry requests required, so that a network drop
   * that only starts a few seconds after the swarm mode change is noticed as well.
   */
  static final int REGISTRY_REQUIRED_SUCCESSES = 3

  String getAdvertiseAddr() {
    return "127.0.0.1"
//    return new NetworkInterfaces().getFirstInet4Address()
  }

  String getListenAddr() {
    return "0.0.0.0"
  }

  private static final Map<DockerClient, Boolean> windowsEngines = Collections.synchronizedMap(new WeakHashMap<>())

  static <T> T initSwarm(DockerClient dockerClient, SwarmInitRequest request) {
    def result = dockerClient.initSwarm(request)
    awaitRegistryReachable(dockerClient, "swarm init")
    return result
  }

  static <T> T leaveSwarm(DockerClient dockerClient, Boolean force) {
    def result = dockerClient.leaveSwarm(force)
    awaitRegistryReachable(dockerClient, "swarm leave")
    return result
  }

  static void awaitRegistryReachable(DockerClient dockerClient, String afterAction) {
    if (!isWindowsEngine(dockerClient)) {
      return
    }
    Instant start = Instant.now()
    Instant deadline = start.plus(REGISTRY_WAIT_TIMEOUT)
    int successes = 0
    int failures = 0
    Exception lastFailure = null
    while (Instant.now().isBefore(deadline)) {
      try {
        dockerClient.descriptor(CONSTANTS.imageName)
        successes++
        if (successes >= REGISTRY_REQUIRED_SUCCESSES) {
          log.info("Registry reachable after {} ({} failed checks), waited {}", afterAction, failures, Duration.between(start, Instant.now()))
          return
        }
      }
      catch (Exception e) {
        successes = 0
        failures++
        lastFailure = e
        log.info("Registry not reachable after {} ({}): {}", afterAction, Duration.between(start, Instant.now()), e.message)
      }
      Thread.sleep(1000)
    }
    log.warn("Registry still not reachable after {}, giving up after {} ({} failed checks)", afterAction, REGISTRY_WAIT_TIMEOUT, failures, lastFailure)
  }

  private static boolean isWindowsEngine(DockerClient dockerClient) {
    return windowsEngines.computeIfAbsent(dockerClient) { LocalDocker.isNativeWindows(it) }
  }
}
