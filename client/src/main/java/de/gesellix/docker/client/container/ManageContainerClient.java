package de.gesellix.docker.client.container;

import de.gesellix.docker.client.EngineResponseContent;
import de.gesellix.docker.client.repository.RepositoryAndTag;
import de.gesellix.docker.client.repository.RepositoryTagParser;
import de.gesellix.docker.remote.api.ContainerConfig;
import de.gesellix.docker.remote.api.ContainerCreateRequest;
import de.gesellix.docker.remote.api.ContainerCreateResponse;
import de.gesellix.docker.remote.api.ContainerInspectResponse;
import de.gesellix.docker.remote.api.ContainerPruneResponse;
import de.gesellix.docker.remote.api.ContainerSummary;
import de.gesellix.docker.remote.api.ContainerTopResponse;
import de.gesellix.docker.remote.api.ContainerUpdateRequest;
import de.gesellix.docker.remote.api.ContainerUpdateResponse;
import de.gesellix.docker.remote.api.ContainerWaitResponse;
import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.ExecConfig;
import de.gesellix.docker.remote.api.ExecInspectResponse;
import de.gesellix.docker.remote.api.ExecStartConfig;
import de.gesellix.docker.remote.api.FilesystemChange;
import de.gesellix.docker.remote.api.HealthConfig;
import de.gesellix.docker.remote.api.IDResponse;
import de.gesellix.docker.remote.api.client.ContainerApi;
import de.gesellix.docker.remote.api.core.ClientException;
import de.gesellix.docker.remote.api.core.Frame;
import de.gesellix.docker.remote.api.core.StreamCallback;
import de.gesellix.util.QueryParameterEncoder;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static de.gesellix.util.GroovyCasts.asInteger;
import static de.gesellix.util.GroovyCasts.asList;
import static de.gesellix.util.GroovyCasts.asMap;
import static de.gesellix.util.GroovyCasts.asString;
import static de.gesellix.util.GroovyTruth.asBoolean;

public class ManageContainerClient implements ManageContainer {

  private final Logger log = LoggerFactory.getLogger(ManageContainerClient.class);

  private final EngineApiClient client;
  private final QueryParameterEncoder queryParameterEncoder;
  private final ArchiveUtil archiveUtil;
  private final RepositoryTagParser repositoryTagParser;

  public ManageContainerClient(EngineApiClient client) {
    this.client = client;
    this.repositoryTagParser = new RepositoryTagParser();
    this.queryParameterEncoder = new QueryParameterEncoder();
    this.archiveUtil = new ArchiveUtil();
  }

  private static boolean isEmpty(String s) {
    return s == null || s.isEmpty();
  }

  private static boolean isTruthy(Map<?, ?> map) {
    return map != null && !map.isEmpty();
  }

  @Override
  public void attach(String containerId, String detachKeys, Boolean logs, Boolean stream,
                     Boolean stdin, Boolean stdout, Boolean stderr,
                     StreamCallback<Frame> callback, Duration timeout) {
    log.info("docker attach");
    client.getContainerApi().containerAttach(containerId, detachKeys, logs, stream, stdin, stdout, stderr, callback, timeout.toMillis());
  }

  @Override
  public WebSocket attachWebsocket(String containerId, String detachKeys,
                                   Boolean logs, Boolean stream, Boolean stdin, Boolean stdout, Boolean stderr,
                                   WebSocketListener listener) {
    log.info("docker attach via websocket");
    return client.getContainerApi().containerAttachWebsocket(
        containerId, detachKeys,
        logs, stream, stdin, stdout, stderr,
        listener
    );
  }

  @Override
  public void resizeTTY(String container, Integer height, Integer width) {
    log.info("docker resize container");
    client.getContainerApi().containerResize(container, height, width);
  }

  @Override
  @SuppressWarnings("rawtypes")
  public EngineResponseContent<IDResponse> commit(String container, Map query) {
    return commit(container, query, new LinkedHashMap());
  }

  /**
   * Note: the query values are coerced like Groovy did, e.g. {@code pause: "false"} means {@code true}.
   * A non-empty query gets the container added as {@code container} entry (kept from the former implementation).
   */
  @Override
  @SuppressWarnings({"rawtypes", "unchecked"})
  public EngineResponseContent<IDResponse> commit(String container, Map query, Map config) {
    log.info("docker commit");

    Map finalQuery = isTruthy(query) ? query : new LinkedHashMap();
    finalQuery.put("container", container);

    config = isTruthy(config) ? config : new LinkedHashMap();

    Object cmd = config.get("Cmd");
    Object entrypoint = config.get("Entrypoint");
    IDResponse imageCommit = client.getImageApi().imageCommit(
        container,
        asString(query.get("repo")), asString(query.get("tag")),
        asString(query.get("comment")), asString(query.get("author")),
        asBoolean(query.get("pause")),
        asString(query.get("changes")),
        new ContainerConfig(
            asString(config.get("Hostname")), asString(config.get("Domainname")),
            asString(config.get("User")),
            asBoolean(config.get("AttachStdin")), asBoolean(config.get("AttachStdout")), asBoolean(config.get("AttachStderr")),
            asMap(config.get("ExposedPorts")), asBoolean(config.get("Tty")), asBoolean(config.get("OpenStdin")), asBoolean(config.get("StdinOnce")),
            asList(config.get("Env")),
            cmd instanceof String ? Collections.singletonList((String) cmd) : asList(cmd), new HealthConfig(),
            asBoolean(config.get("ArgsEscaped")), asString(config.get("Image")), asMap(config.get("Volumes")),
            asString(config.get("WorkingDir")),
            entrypoint instanceof String ? Collections.singletonList((String) entrypoint) : asList(entrypoint),
            asBoolean(config.get("NetworkDisabled")),
            asList(config.get("OnBuild")), asMap(config.get("Labels")),
            asString(config.get("StopSignal")), asInteger(config.get("StopTimeout")),
            asList(config.get("Shell"))
        ));
    return new EngineResponseContent<>(imageCommit);
  }

  @Override
  @SuppressWarnings("unchecked")
  public EngineResponseContent<Map<String, Object>> getArchiveStats(String container, String path) {
    log.info("docker archive stats {}|{}", container, path);

    Map<String, Object> archiveInfo = (Map<String, Object>) client.getContainerApi().containerArchiveInfo(container, path);
    return new EngineResponseContent<>(archiveInfo);
  }

  @Override
  public byte[] extractFile(String container, String filename) {
    log.info("extract '{}' from '{}'", filename, container);

    EngineResponseContent<InputStream> response = getArchive(container, filename);

    // TODO make this one a parameter so that the caller has a chance to reduce memory overhead
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    long bytesRead = archiveUtil.copySingleTarEntry(response.getContent(), filename, output);
    log.info("read {} bytes", bytesRead);
    return output.toByteArray();
  }

  @Override
  public EngineResponseContent<InputStream> getArchive(String container, String path) {
    log.info("docker download from {}|{}", container, path);

    InputStream archive = client.getContainerApi().containerArchive(container, path);
    return new EngineResponseContent<>(archive);
  }

  @Override
  public void putArchive(String container, String path, InputStream archive) {
    log.info("docker upload to {}|{}", container, path);
    client.getContainerApi().putContainerArchive(container, path, archive, null, null);
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> createContainer(ContainerCreateRequest containerCreateRequest) {
    return createContainer(containerCreateRequest, "", "");
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> createContainer(ContainerCreateRequest containerCreateRequest, String name) {
    return createContainer(containerCreateRequest, name, "");
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> createContainer(ContainerCreateRequest containerCreateRequest, String name, String authBase64Encoded) {
    log.info("docker create");
    if (isEmpty(containerCreateRequest.getImage())) {
      throw new IllegalArgumentException("'Image' missing in containerCreateRequest");
    }
    try {
      ContainerCreateResponse containerCreate = client.getContainerApi().containerCreate(containerCreateRequest, name);
      return new EngineResponseContent<>(containerCreate);
    } catch (ClientException exception) {
      if (exception.getStatusCode() == 404) {
        RepositoryAndTag repoAndTag = repositoryTagParser.parseRepositoryTag(containerCreateRequest.getImage());
        log.info("'{}:{}' not found locally.", repoAndTag.repo, repoAndTag.tag);
        client.getImageApi().imageCreate(repoAndTag.repo, null, null, repoAndTag.tag, null, authBase64Encoded, null, null, null);
        ContainerCreateResponse containerCreateWithPulledImage = client.getContainerApi().containerCreate(containerCreateRequest, name);
        return new EngineResponseContent<>(containerCreateWithPulledImage);
      }
      throw exception;
    }
  }

  @Override
  public EngineResponseContent<List<FilesystemChange>> diff(String containerId) {
    log.info("docker diff");
    List<FilesystemChange> containerChanges = client.getContainerApi().containerChanges(containerId);
    return new EngineResponseContent<>(containerChanges);
  }

  @Override
  public EngineResponseContent<IDResponse> createExec(String containerId, ExecConfig execConfig) {
    log.info("docker create exec on '{}'", containerId);
    IDResponse containerExec = client.getExecApi().containerExec(containerId, execConfig);
    return new EngineResponseContent<>(containerExec);
  }

  @Override
  public void startExec(String execId, ExecStartConfig execStartConfig, StreamCallback<Frame> callback, Duration timeout) {
    log.info("docker start exec '{}'", execId);
    client.getExecApi().execStart(execId, execStartConfig, callback, timeout != null ? timeout.toMillis() : null);
  }

  @Override
  public EngineResponseContent<ExecInspectResponse> inspectExec(String execId) {
    log.info("docker inspect exec '{}'", execId);
    ExecInspectResponse execInspect = client.getExecApi().execInspect(execId);
    return new EngineResponseContent<>(execInspect);
  }

  @Override
  public EngineResponseContent<IDResponse> exec(String containerId, List<String> command,
                                                StreamCallback<Frame> callback, Duration timeout) {
    Map<String, Object> execConfig = new LinkedHashMap<>();
    execConfig.put("Detach", false);
    execConfig.put("AttachStdin", false);
    execConfig.put("Tty", false);
    return exec(containerId, command, callback, timeout, execConfig);
  }

  /**
   * Note: the execConfig values are coerced like Groovy did, e.g. {@code Tty: "false"} means {@code true}.
   */
  @Override
  public EngineResponseContent<IDResponse> exec(String containerId, List<String> command,
                                                StreamCallback<Frame> callback, Duration timeout,
                                                Map<String, Object> execConfig) {
    log.info("docker exec '{}' '{}'", containerId, command);

    ExecConfig actualExecConfig = new ExecConfig(
        asBooleanOrFalse(execConfig.get("AttachStdin")),
        true,
        true,
        null,
        null,
        asBooleanOrFalse(execConfig.get("Tty")),
        null,
        command,
        null,
        null,
        null);

    EngineResponseContent<IDResponse> execCreateResult = createExec(containerId, actualExecConfig);
    String execId = execCreateResult.getContent().getId();
    ExecStartConfig execStartConfig = new ExecStartConfig(
        asBooleanOrFalse(execConfig.get("Detach")),
        actualExecConfig.getTty(),
        null);
    startExec(execId, execStartConfig, callback, timeout);
    return execCreateResult;
  }

  /**
   * {@code (value ?: false) as Boolean}
   */
  private static Boolean asBooleanOrFalse(Object value) {
    Boolean b = asBoolean(value);
    return b != null && b;
  }

  @Override
  public void resizeExec(String exec, Integer height, Integer width) {
    log.info("docker resize exec");
    client.getExecApi().execResize(exec, height, width);
  }

  @Override
  public EngineResponseContent<InputStream> export(String container) {
    log.info("docker export {}", container);
    InputStream containerExport = client.getContainerApi().containerExport(container);
    return new EngineResponseContent<>(containerExport);
  }

  @Override
  public EngineResponseContent<ContainerInspectResponse> inspectContainer(String containerId) {
    log.info("docker inspect container");
    ContainerInspectResponse containerInspect = client.getContainerApi().containerInspect(containerId, null);
    return new EngineResponseContent<>(containerInspect);
  }

  @Override
  public void kill(String containerId) {
    log.info("docker kill");
    client.getContainerApi().containerKill(containerId, null);
  }

  /**
   * Note: the query values are coerced like Groovy did, e.g. {@code follow: "false"} means {@code true}.
   */
  @Override
  public void logs(String container, Map<String, Object> query, StreamCallback<Frame> callback, Duration timeout) {
    log.info("docker logs");

    Map<String, Object> actualQuery = new HashMap<>();
    if (isTruthy(query)) {
      actualQuery.putAll(query);
    }

    client.getContainerApi().containerLogs(container,
        asBoolean(actualQuery.getOrDefault("follow", true)),
        asBoolean(actualQuery.getOrDefault("stdout", true)),
        asBoolean(actualQuery.getOrDefault("stderr", true)),
        asInteger(actualQuery.getOrDefault("since", 0)),
        asInteger(actualQuery.get("until")),
        asBoolean(actualQuery.getOrDefault("timestamps", false)),
        asString(actualQuery.getOrDefault("tail", "all")),
        callback, timeout.toMillis());
  }

  /**
   * Note: sets {@code tail} to {@code 1} in the given query.
   */
  @Override
  public void waitForLogEvent(String container, Map<String, Object> query, Predicate<Frame> matcher, Duration timeout) {
    CountDownLatch latch = new CountDownLatch(1);
    StreamCallback<Frame> frameHandler = new StreamCallback<Frame>() {

      @Override
      public void onNext(Frame element) {
        if (matcher.test(element)) {
          latch.countDown();
        }
      }

      @Override
      public void onFailed(Exception e) {
        log.error("Logs failed", e);
        latch.countDown();
      }

      @Override
      public void onFinished() {
        latch.countDown();
      }
    };

    new Thread(() -> {
      query.put("tail", 1); // "all"
      logs(container, query, frameHandler, timeout);
    }).start();
    boolean success;
    try {
      success = latch.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new RuntimeException(e);
    }
    if (!success) {
      log.warn("Timeout reached after {} while waiting for the expected log message", timeout);
    }
  }

  /**
   * Note: the query values are coerced like Groovy did, e.g. {@code all: "false"} means {@code true}.
   */
  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Map<String, Object> query) {
    log.info("docker ps");
    Map<String, Object> actualQuery = new HashMap<>();
    if (isTruthy(query)) {
      actualQuery.putAll(query);
    }
    queryParameterEncoder.jsonEncodeQueryParameter(actualQuery, "filters");
    List<ContainerSummary> containerList = client.getContainerApi().containerList(
        asBoolean(actualQuery.getOrDefault("all", true)),
        asInteger(actualQuery.get("limit")),
        asBoolean(actualQuery.getOrDefault("size", false)),
        asString(actualQuery.get("filters")));
    return new EngineResponseContent<>(containerList);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps() {
    return ps(true, null, false, null);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Boolean all) {
    return ps(all, null, false, null);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Boolean all, Integer limit) {
    return ps(all, limit, false, null);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Boolean all, Integer limit, Boolean size) {
    return ps(all, limit, size, null);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Boolean all, Integer limit, Boolean size, String filters) {
    log.info("docker ps");
    List<ContainerSummary> containerList = client.getContainerApi().containerList(
        all == null ? true : all,
        limit,
        size != null && size,
        filters);
    return new EngineResponseContent<>(containerList);
  }

  @Override
  public void pause(String containerId) {
    log.info("docker pause");
    client.getContainerApi().containerPause(containerId);
  }

  @Override
  public EngineResponseContent<ContainerPruneResponse> pruneContainers() {
    return pruneContainers(null);
  }

  @Override
  public EngineResponseContent<ContainerPruneResponse> pruneContainers(String filters) {
    log.info("docker container prune");
    ContainerPruneResponse containerPrune = client.getContainerApi().containerPrune(filters);
    return new EngineResponseContent<>(containerPrune);
  }

  @Override
  public void rename(String container, String newName) {
    log.info("docker rename");
    client.getContainerApi().containerRename(container, newName);
  }

  @Override
  public void restart(String containerIdOrName) {
    log.info("docker restart");
    client.getContainerApi().containerRestart(containerIdOrName, 5);
  }

  @Override
  public void rm(String containerIdOrName) {
    rm(containerIdOrName, new LinkedHashMap<>());
  }

  /**
   * Note: the query values are coerced like Groovy did, e.g. {@code force: "false"} means {@code true}.
   */
  @Override
  public void rm(String containerIdOrName, Map<String, Object> query) {
    log.info("docker rm");
    client.getContainerApi().containerDelete(containerIdOrName,
        asBoolean(query.get("v")),
        asBoolean(query.get("force")),
        asBoolean(query.get("link")));
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> run(ContainerCreateRequest containerCreateRequest) {
    return run(containerCreateRequest, "", "");
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> run(ContainerCreateRequest containerCreateRequest, String name) {
    return run(containerCreateRequest, name, "");
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> run(ContainerCreateRequest containerCreateRequest, String name, String authBase64Encoded) {
    log.info("docker run {}", containerCreateRequest.getImage());
/*
    http://docs.docker.com/reference/api/docker_remote_api_v1.13/#31-inside-docker-run

    Here are the steps of ‘docker run’ :
      Create the container
      If the status code is 404, it means the image doesn’t exist:
        - Try to pull it
        - Then retry to create the container
      Start the container
      If you are not in detached mode:
        - Attach to the container, using logs=1 (to have stdout and stderr from the container’s start) and stream=1
      If in detached mode or only stdin is attached:
        - Display the container’s id
*/
    EngineResponseContent<ContainerCreateResponse> createContainerResponse = createContainer(containerCreateRequest, name, authBase64Encoded);
    log.debug("create container result: {}", createContainerResponse);
    String containerId = createContainerResponse.getContent().getId();
    startContainer(containerId);
    return createContainerResponse;
  }

  @Override
  public void startContainer(String containerId) {
    log.info("docker start");
    client.getContainerApi().containerStart(containerId, null);
  }

  @Override
  public void stats(String container, Boolean stream, StreamCallback<Object> callback, Duration timeout) {
    log.info("docker stats");
    client.getContainerApi().containerStats(container, stream, null, callback, timeout.toMillis());
  }

  @Override
  public void stop(String containerIdOrName) {
    stop(containerIdOrName, Duration.of(10, ChronoUnit.SECONDS));
  }

  @Override
  public void stop(String containerIdOrName, Integer timeoutSeconds) {
    stop(containerIdOrName, timeoutSeconds != null ? Duration.of(timeoutSeconds, ChronoUnit.SECONDS) : null);
  }

  @Override
  public void stop(String containerIdOrName, Duration timeout) {
    log.info("docker stop");
    long timeoutInSeconds = (timeout != null ? timeout : Duration.of(10, ChronoUnit.SECONDS)).getSeconds();
    client.getContainerApi().containerStop(containerIdOrName, (int) timeoutInSeconds);
  }

  @Override
  public EngineResponseContent<ContainerTopResponse> top(String containerIdOrName) {
    return top(containerIdOrName, null);
  }

  @Override
  public EngineResponseContent<ContainerTopResponse> top(String containerIdOrName, String psArgs) {
    log.info("docker top");
    ContainerTopResponse containerTop = client.getContainerApi().containerTop(containerIdOrName, isEmpty(psArgs) ? null : psArgs);
    return new EngineResponseContent<>(containerTop);
  }

  @Override
  public void unpause(String containerId) {
    log.info("docker unpause");
    client.getContainerApi().containerUnpause(containerId);
  }

  @Override
  public EngineResponseContent<ContainerUpdateResponse> updateContainer(String container, ContainerUpdateRequest containerUpdateRequest) {
    log.info("docker update '{}'", container);
    ContainerUpdateResponse containerUpdate = client.getContainerApi().containerUpdate(container, containerUpdateRequest);
    return new EngineResponseContent<>(containerUpdate);
  }

  @Override
  public EngineResponseContent<ContainerWaitResponse> wait(String containerIdOrName) {
    return wait(containerIdOrName, null);
  }

  /**
   * ContainerWait waits until the specified container is in a certain state
   * indicated by the given condition, either "not-running" (default),
   * "next-exit", or "removed".
   * <p>
   * If this client's API version is before 1.30, condition is ignored and
   * ContainerWait will return immediately with the two channels, as the server
   * will wait as if the condition were "not-running".
   * <p>
   * TODO - not yet implemented
   * If this client's API version is at least 1.30, ContainerWait blocks until
   * the request has been acknowledged by the server (with a response header),
   * then returns two channels on which the caller can wait for the exit status
   * of the container or an error if there was a problem either beginning the
   * wait request or in getting the response. This allows the caller to
   * synchronize ContainerWait with other calls, such as specifying a
   * "next-exit" condition before issuing a ContainerStart request.
   */
  @Override
  public EngineResponseContent<ContainerWaitResponse> wait(String containerIdOrName, ContainerApi.ConditionContainerWait condition) {
    log.info("docker wait");
    ContainerWaitResponse containerWait = client.getContainerApi().containerWait(containerIdOrName, condition);
    return new EngineResponseContent<>(containerWait);
  }
}
