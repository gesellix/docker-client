package de.gesellix.docker.client;

import de.gesellix.docker.engine.DockerVersion;
import de.gesellix.docker.remote.api.SystemInfo;
import de.gesellix.docker.remote.api.SystemVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static de.gesellix.docker.engine.DockerVersion.parseDockerVersion;

public class LocalDocker {

  static {
    DeprecatedArtifactVariant.warnOnce();
  }

  private static final Logger log = LoggerFactory.getLogger(LocalDocker.class);

  public static void main(String... args) {
    log.debug(available() ? "connection success" : "failed to connect");
  }

  public static boolean available() {
    try {
      return "OK".equals(new DockerClientImpl().ping().getContent());
    } catch (Exception e) {
      log.info("Docker not available", e);
      return false;
    }
  }

  public static boolean supportsSwarmMode() {
    try {
      DockerVersion version = getDockerVersion();
      return (version.getMajor() >= 1 && version.getMinor() >= 12) || version.getMajor() >= 17;
    } catch (Exception e) {
      log.info("Docker not available", e);
      return false;
    }
  }

  public static boolean supportsSecrets() {
    try {
      DockerVersion version = getDockerVersion();
      return (version.getMajor() >= 1 && version.getMinor() >= 13) || version.getMajor() >= 17;
    } catch (Exception e) {
      log.info("Docker not available", e);
      return false;
    }
  }

  public static boolean supportsConfigs() {
    try {
      DockerVersion version = getDockerVersion();
      return version.getMajor() >= 17 && version.getMinor() >= 6;
    } catch (Exception e) {
      log.info("Docker not available", e);
      return false;
    }
  }

  public static boolean supportsStack() {
    try {
      DockerVersion version = getDockerVersion();
      return (version.getMajor() >= 1 && version.getMinor() >= 13) || version.getMajor() >= 17;
    } catch (Exception e) {
      log.info("Docker not available", e);
      return false;
    }
  }

  public static DockerVersion getDockerVersion() {
    try {
      String version = new DockerClientImpl().version().getContent().getVersion();
      return parseDockerVersion(version);
    } catch (Exception e) {
      log.info("Docker not available", e);
      throw new RuntimeException(e);
    }
  }

  public static boolean isNativeWindows() {
    return isNativeWindows(null);
  }

  public static boolean isNativeWindows(DockerClient client) {
    try {
      DockerClient dockerClient = client != null ? client : new DockerClientImpl();
      SystemVersion version = dockerClient.version().getContent();
      return (version.getOs() + "/" + version.getArch()).equals("windows/amd64");
    } catch (Exception e) {
      log.info("Docker not available", e);
      throw new RuntimeException(e);
    }
  }

  public static boolean isPausable() {
    return isPausable(null);
  }

  public static boolean isPausable(DockerClient client) {
    DockerClient dockerClient = client != null ? client : new DockerClientImpl();
    String daemonPlatform = getDaemonPlatform(dockerClient);
    SystemInfo.Isolation daemonIsolation = getDaemonIsolation(dockerClient);
    return !"windows".equals(daemonPlatform) || daemonIsolation != SystemInfo.Isolation.Process;
  }

  public static boolean isLinuxContainersOnWindows() {
    String clientOS = System.getProperty("os.name");
    return clientOS != null && clientOS.toLowerCase().contains("windows") && !isNativeWindows();
  }

  public static String getDaemonPlatform() {
    return getDaemonPlatform(null);
  }

  public static String getDaemonPlatform(DockerClient client) {
    try {
      DockerClient dockerClient = client != null ? client : new DockerClientImpl();
      return dockerClient.info().getContent().getOsType();
    } catch (Exception e) {
      log.info("Docker not available", e);
      throw new RuntimeException(e);
    }
  }

  public static SystemInfo.Isolation getDaemonIsolation() {
    return getDaemonIsolation(null);
  }

  public static SystemInfo.Isolation getDaemonIsolation(DockerClient client) {
    try {
      DockerClient dockerClient = client != null ? client : new DockerClientImpl();
      return dockerClient.info().getContent().getIsolation();
    } catch (Exception e) {
      log.info("Docker not available", e);
      throw new RuntimeException(e);
    }
  }

  public static boolean isNamedPipe() {
    String dockerHost = new DockerClientImpl().getEnv().getDockerHost();
    return dockerHost.startsWith("npipe://");
  }

  public static boolean isUnixSocket() {
    String dockerHost = new DockerClientImpl().getEnv().getDockerHost();
    return dockerHost.startsWith("unix://");
  }

  public static boolean isTcpSocket() {
    String dockerHost = new DockerClientImpl().getEnv().getDockerHost();
    return dockerHost.startsWith("tcp://") || dockerHost.startsWith("http://") || dockerHost.startsWith("https://");
  }
}
