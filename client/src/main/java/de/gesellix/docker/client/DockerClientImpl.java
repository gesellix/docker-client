package de.gesellix.docker.client;

import de.gesellix.docker.authentication.AuthConfig;
import de.gesellix.docker.authentication.AuthConfigReader;
import de.gesellix.docker.client.authentication.ManageAuthentication;
import de.gesellix.docker.client.authentication.ManageAuthenticationClient;
import de.gesellix.docker.client.config.ManageConfig;
import de.gesellix.docker.client.config.ManageConfigClient;
import de.gesellix.docker.client.container.ManageContainer;
import de.gesellix.docker.client.container.ManageContainerClient;
import de.gesellix.docker.client.distribution.ManageDistribution;
import de.gesellix.docker.client.distribution.ManageDistributionService;
import de.gesellix.docker.client.image.ManageImage;
import de.gesellix.docker.client.image.ManageImageClient;
import de.gesellix.docker.client.network.ManageNetwork;
import de.gesellix.docker.client.network.ManageNetworkClient;
import de.gesellix.docker.client.node.ManageNode;
import de.gesellix.docker.client.node.ManageNodeClient;
import de.gesellix.docker.client.node.NodeUtil;
import de.gesellix.docker.client.repository.RepositoryTagParser;
import de.gesellix.docker.client.secret.ManageSecret;
import de.gesellix.docker.client.secret.ManageSecretClient;
import de.gesellix.docker.client.service.ManageService;
import de.gesellix.docker.client.service.ManageServiceClient;
import de.gesellix.docker.client.stack.DeployStackConfig;
import de.gesellix.docker.client.stack.DeployStackOptions;
import de.gesellix.docker.client.stack.ManageStack;
import de.gesellix.docker.client.stack.ManageStackClient;
import de.gesellix.docker.client.stack.Stack;
import de.gesellix.docker.client.swarm.ManageSwarm;
import de.gesellix.docker.client.swarm.ManageSwarmClient;
import de.gesellix.docker.client.system.ManageSystem;
import de.gesellix.docker.client.system.ManageSystemClient;
import de.gesellix.docker.client.system.SystemEventsRequest;
import de.gesellix.docker.client.tasks.ManageTask;
import de.gesellix.docker.client.tasks.ManageTaskClient;
import de.gesellix.docker.client.volume.ManageVolume;
import de.gesellix.docker.client.volume.ManageVolumeClient;
import de.gesellix.docker.engine.DockerClientConfig;
import de.gesellix.docker.engine.DockerEnv;
import de.gesellix.docker.remote.api.AuthResponse;
import de.gesellix.docker.remote.api.BuildInfo;
import de.gesellix.docker.remote.api.Config;
import de.gesellix.docker.remote.api.ConfigSpec;
import de.gesellix.docker.remote.api.ContainerCreateRequest;
import de.gesellix.docker.remote.api.ContainerCreateResponse;
import de.gesellix.docker.remote.api.ContainerInspectResponse;
import de.gesellix.docker.remote.api.ContainerPruneResponse;
import de.gesellix.docker.remote.api.ContainerSummary;
import de.gesellix.docker.remote.api.ContainerTopResponse;
import de.gesellix.docker.remote.api.ContainerUpdateRequest;
import de.gesellix.docker.remote.api.ContainerUpdateResponse;
import de.gesellix.docker.remote.api.ContainerWaitResponse;
import de.gesellix.docker.remote.api.CreateImageInfo;
import de.gesellix.docker.remote.api.DistributionInspect;
import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.EngineApiClientImpl;
import de.gesellix.docker.remote.api.EventMessage;
import de.gesellix.docker.remote.api.ExecConfig;
import de.gesellix.docker.remote.api.ExecInspectResponse;
import de.gesellix.docker.remote.api.ExecStartConfig;
import de.gesellix.docker.remote.api.FilesystemChange;
import de.gesellix.docker.remote.api.HistoryResponseItem;
import de.gesellix.docker.remote.api.IDResponse;
import de.gesellix.docker.remote.api.ImageDeleteResponseItem;
import de.gesellix.docker.remote.api.ImageInspect;
import de.gesellix.docker.remote.api.ImagePruneResponse;
import de.gesellix.docker.remote.api.ImageSearchResponseItem;
import de.gesellix.docker.remote.api.ImageSummary;
import de.gesellix.docker.remote.api.NetworkCreateRequest;
import de.gesellix.docker.remote.api.NetworkCreateResponse;
import de.gesellix.docker.remote.api.NetworkInspect;
import de.gesellix.docker.remote.api.NetworkPruneResponse;
import de.gesellix.docker.remote.api.NetworkSummary;
import de.gesellix.docker.remote.api.Node;
import de.gesellix.docker.remote.api.NodeSpec;
import de.gesellix.docker.remote.api.PushImageInfo;
import de.gesellix.docker.remote.api.Secret;
import de.gesellix.docker.remote.api.SecretSpec;
import de.gesellix.docker.remote.api.Service;
import de.gesellix.docker.remote.api.ServiceCreateRequest;
import de.gesellix.docker.remote.api.ServiceCreateResponse;
import de.gesellix.docker.remote.api.ServiceUpdateRequest;
import de.gesellix.docker.remote.api.ServiceUpdateResponse;
import de.gesellix.docker.remote.api.Swarm;
import de.gesellix.docker.remote.api.SwarmInitRequest;
import de.gesellix.docker.remote.api.SwarmJoinRequest;
import de.gesellix.docker.remote.api.SwarmSpec;
import de.gesellix.docker.remote.api.SystemDataUsageResponse;
import de.gesellix.docker.remote.api.SystemInfo;
import de.gesellix.docker.remote.api.SystemVersion;
import de.gesellix.docker.remote.api.Task;
import de.gesellix.docker.remote.api.Volume;
import de.gesellix.docker.remote.api.VolumeCreateRequest;
import de.gesellix.docker.remote.api.VolumeListResponse;
import de.gesellix.docker.remote.api.VolumePruneResponse;
import de.gesellix.docker.remote.api.client.ContainerApi;
import de.gesellix.docker.remote.api.core.Frame;
import de.gesellix.docker.remote.api.core.StreamCallback;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.InputStream;
import java.net.Proxy;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static java.net.Proxy.NO_PROXY;

public class DockerClientImpl implements DockerClient {

  static {
    DeprecatedArtifactVariant.warnOnce();
  }

  private final Logger log = LoggerFactory.getLogger(DockerClientImpl.class);

  private RepositoryTagParser repositoryTagParser;

  private Proxy proxy;
  private DockerClientConfig dockerClientConfig;
  private DockerEnv env;
  private EngineApiClient engineApiClient;

  private ManageSystem manageSystem;
  private ManageAuthentication manageAuthentication;
  private ManageImage manageImage;
  private ManageContainer manageContainer;
  private ManageVolume manageVolume;
  private ManageNetwork manageNetwork;
  private ManageSwarm manageSwarm;
  private ManageSecret manageSecret;
  private ManageConfig manageConfig;
  private ManageService manageService;
  private ManageStack manageStack;
  private ManageNode manageNode;
  private ManageTask manageTask;
  private ManageDistribution manageDistribution;

  public DockerClientImpl() {
    this(new DockerClientConfig());
  }

  public DockerClientImpl(String dockerHost) {
    this(new DockerClientConfig(dockerHost));
  }

  public DockerClientImpl(DockerEnv env) {
    this(env, NO_PROXY);
  }

  public DockerClientImpl(DockerEnv env, Proxy proxy) {
    this(new DockerClientConfig(env), proxy);
  }

  public DockerClientImpl(DockerClientConfig dockerClientConfig) {
    this(dockerClientConfig, NO_PROXY);
  }

  public DockerClientImpl(DockerClientConfig dockerClientConfig, Proxy proxy) {
    apply(dockerClientConfig, proxy);
  }

  public void apply(DockerClientConfig dockerClientConfig) {
    apply(dockerClientConfig, NO_PROXY);
  }

  public void apply(DockerClientConfig dockerClientConfig, Proxy proxy) {
    this.dockerClientConfig = dockerClientConfig;
    this.env = dockerClientConfig.getEnv();
    this.proxy = proxy;

    AuthConfigReader authConfigReader = new AuthConfigReader(env);
    this.engineApiClient = new EngineApiClientImpl(dockerClientConfig, proxy);
    log.info("using docker at '{}'", env.getDockerHost());

    this.repositoryTagParser = new RepositoryTagParser();

    this.manageSystem = new ManageSystemClient(engineApiClient);
    this.manageAuthentication = new ManageAuthenticationClient(engineApiClient, authConfigReader, env.getDockerConfigReader());
    this.manageImage = new ManageImageClient(engineApiClient, manageAuthentication);
    this.manageDistribution = new ManageDistributionService(engineApiClient);
    this.manageContainer = new ManageContainerClient(engineApiClient);
    this.manageVolume = new ManageVolumeClient(engineApiClient);
    this.manageNetwork = new ManageNetworkClient(engineApiClient);
    this.manageSwarm = new ManageSwarmClient(engineApiClient);
    this.manageSecret = new ManageSecretClient(engineApiClient);
    this.manageConfig = new ManageConfigClient(engineApiClient);
    this.manageTask = new ManageTaskClient(engineApiClient);
    NodeUtil nodeUtil = new NodeUtil(manageSystem);
    this.manageService = new ManageServiceClient(engineApiClient, manageTask, nodeUtil);
    this.manageNode = new ManageNodeClient(engineApiClient, manageTask, nodeUtil);
    this.manageStack = new ManageStackClient(
        manageService,
        manageTask,
        manageNode,
        manageNetwork,
        manageSecret,
        manageConfig,
        manageSystem,
        manageAuthentication);
  }

  public DockerClientConfig getDockerClientConfig() {
    return dockerClientConfig;
  }

  /**
   * Re-creates all internal clients for the new config, keeping the current proxy.
   */
  public void setDockerClientConfig(DockerClientConfig dockerClientConfig) {
    apply(dockerClientConfig, proxy);
  }

  public DockerEnv getEnv() {
    return env;
  }

  /**
   * Re-creates all internal clients for the new env, keeping the current proxy.
   */
  public void setEnv(DockerEnv env) {
    setDockerClientConfig(new DockerClientConfig(env));
  }

  public Proxy getProxy() {
    return proxy;
  }

  public void setProxy(Proxy proxy) {
    this.proxy = proxy;
  }

  public EngineApiClient getEngineApiClient() {
    return engineApiClient;
  }

  public void setEngineApiClient(EngineApiClient engineApiClient) {
    this.engineApiClient = engineApiClient;
  }

  public RepositoryTagParser getRepositoryTagParser() {
    return repositoryTagParser;
  }

  public void setRepositoryTagParser(RepositoryTagParser repositoryTagParser) {
    this.repositoryTagParser = repositoryTagParser;
  }

  // TODO move to ManageSwarm?
  @Override
  public String getSwarmMangerAddress() {
    log.info("docker get swarm manager address");
    String swarmNodeId = info().getContent().getSwarm().getNodeID();
    Node node = inspectNode(swarmNodeId).getContent();
    return node.getManagerStatus().getAddr();
  }

  // delegates

  public ManageSystem getManageSystem() {
    return manageSystem;
  }

  public void setManageSystem(ManageSystem manageSystem) {
    this.manageSystem = manageSystem;
  }

  public ManageAuthentication getManageAuthentication() {
    return manageAuthentication;
  }

  public void setManageAuthentication(ManageAuthentication manageAuthentication) {
    this.manageAuthentication = manageAuthentication;
  }

  public ManageImage getManageImage() {
    return manageImage;
  }

  public void setManageImage(ManageImage manageImage) {
    this.manageImage = manageImage;
  }

  public ManageContainer getManageContainer() {
    return manageContainer;
  }

  public void setManageContainer(ManageContainer manageContainer) {
    this.manageContainer = manageContainer;
  }

  public ManageVolume getManageVolume() {
    return manageVolume;
  }

  public void setManageVolume(ManageVolume manageVolume) {
    this.manageVolume = manageVolume;
  }

  public ManageNetwork getManageNetwork() {
    return manageNetwork;
  }

  public void setManageNetwork(ManageNetwork manageNetwork) {
    this.manageNetwork = manageNetwork;
  }

  public ManageSwarm getManageSwarm() {
    return manageSwarm;
  }

  public void setManageSwarm(ManageSwarm manageSwarm) {
    this.manageSwarm = manageSwarm;
  }

  public ManageSecret getManageSecret() {
    return manageSecret;
  }

  public void setManageSecret(ManageSecret manageSecret) {
    this.manageSecret = manageSecret;
  }

  public ManageConfig getManageConfig() {
    return manageConfig;
  }

  public void setManageConfig(ManageConfig manageConfig) {
    this.manageConfig = manageConfig;
  }

  public ManageService getManageService() {
    return manageService;
  }

  public void setManageService(ManageService manageService) {
    this.manageService = manageService;
  }

  public ManageStack getManageStack() {
    return manageStack;
  }

  public void setManageStack(ManageStack manageStack) {
    this.manageStack = manageStack;
  }

  public ManageNode getManageNode() {
    return manageNode;
  }

  public void setManageNode(ManageNode manageNode) {
    this.manageNode = manageNode;
  }

  public ManageTask getManageTask() {
    return manageTask;
  }

  public void setManageTask(ManageTask manageTask) {
    this.manageTask = manageTask;
  }

  public ManageDistribution getManageDistribution() {
    return manageDistribution;
  }

  public void setManageDistribution(ManageDistribution manageDistribution) {
    this.manageDistribution = manageDistribution;
  }

  // ManageSystem
  @Override
  public EngineResponseContent<SystemDataUsageResponse> systemDf() {
    return manageSystem.systemDf();
  }

  @Override
  public void events(SystemEventsRequest request, StreamCallback<EventMessage> callback, Duration timeout) {
    manageSystem.events(request, callback, timeout);
  }

  @Override
  public EngineResponseContent<String> ping() {
    return manageSystem.ping();
  }

  @Override
  public EngineResponseContent<SystemVersion> version() {
    return manageSystem.version();
  }

  @Override
  public EngineResponseContent<SystemInfo> info() {
    return manageSystem.info();
  }


  // ManageAuthentication
  @Override
  public Map<String, AuthConfig> getAllAuthConfigs() {
    return manageAuthentication.getAllAuthConfigs();
  }

  @Override
  public Map<String, AuthConfig> getAllAuthConfigs(File dockerCfgOrNull) {
    return manageAuthentication.getAllAuthConfigs(dockerCfgOrNull);
  }

  @Override
  public AuthConfig readDefaultAuthConfig() {
    return manageAuthentication.readDefaultAuthConfig();
  }

  @Override
  public AuthConfig readAuthConfig(String hostnameOrNull, File dockerCfgOrNull) {
    return manageAuthentication.readAuthConfig(hostnameOrNull, dockerCfgOrNull);
  }

  @Override
  public AuthConfig resolveAuthConfigForImage(String image) {
    return manageAuthentication.resolveAuthConfigForImage(image);
  }

  @Override
  public String retrieveEncodedAuthTokenForImage(String image) {
    return manageAuthentication.retrieveEncodedAuthTokenForImage(image);
  }

  @Override
  public String encodeAuthConfig(AuthConfig authConfig) {
    return manageAuthentication.encodeAuthConfig(authConfig);
  }

  @Override
  public String encodeAuthConfigs(Map<String, AuthConfig> authConfigs) {
    return manageAuthentication.encodeAuthConfigs(authConfigs);
  }

  @Override
  public EngineResponseContent<AuthResponse> auth(de.gesellix.docker.remote.api.AuthConfig authDetails) {
    return manageAuthentication.auth(authDetails);
  }


  // ManageImage
  @Override
  public EngineResponseContent<List<ImageSearchResponseItem>> search(String term) {
    return manageImage.search(term);
  }

  @Override
  public EngineResponseContent<List<ImageSearchResponseItem>> search(String term, Integer limit) {
    return manageImage.search(term, limit);
  }

  @Override
  public void build(InputStream buildContext) {
    manageImage.build(buildContext);
  }

  @Override
  public void build(StreamCallback<BuildInfo> callback, Duration timeout, InputStream buildContext) {
    manageImage.build(callback, timeout, buildContext);
  }

  @Override
  public void build(StreamCallback<BuildInfo> callback, Duration timeout, String tag, InputStream buildContext) {
    manageImage.build(callback, timeout, tag, buildContext);
  }

  @Override
  public void build(String tag, InputStream buildContext) {
    manageImage.build(tag, buildContext);
  }

  @Override
  public void build(String dockerfile, String tag, Boolean quiet, Boolean nocache, String pull, Boolean rm, String buildargs, String labels, String encodedRegistryConfig, String contentType, InputStream buildContext) {
    manageImage.build(dockerfile, tag, quiet, nocache, pull, rm, buildargs, labels, encodedRegistryConfig, contentType, buildContext);
  }

  @Override
  public void build(StreamCallback<BuildInfo> callback, Duration timeout, String dockerfile, String tag, Boolean quiet, Boolean nocache, String pull, Boolean rm, String buildargs, String labels, String encodedRegistryConfig, String contentType, InputStream buildContext) {
    manageImage.build(callback, timeout, dockerfile, tag, quiet, nocache, pull, rm, buildargs, labels, encodedRegistryConfig, contentType, buildContext);
  }

  @Override
  public EngineResponseContent<List<HistoryResponseItem>> history(String image) {
    return manageImage.history(image);
  }

  @Override
  public EngineResponseContent<ImageInspect> inspectImage(String image) {
    return manageImage.inspectImage(image);
  }

  @Override
  public void load(InputStream imagesTarball) {
    manageImage.load(imagesTarball);
  }

  @Override
  @Deprecated
  public EngineResponseContent<List<ImageSummary>> images(Map<String, Object> query) {
    return manageImage.images(query);
  }

  @Override
  public EngineResponseContent<List<ImageSummary>> images() {
    return manageImage.images();
  }

  @Override
  public EngineResponseContent<List<ImageSummary>> images(Boolean all, String filters, Boolean digests) {
    return manageImage.images(all, filters, digests);
  }

  @Override
  @Deprecated
  public EngineResponseContent<ImagePruneResponse> pruneImages(Map<String, Object> query) {
    return manageImage.pruneImages(query);
  }

  @Override
  public EngineResponseContent<ImagePruneResponse> pruneImages() {
    return manageImage.pruneImages();
  }

  @Override
  public EngineResponseContent<ImagePruneResponse> pruneImages(String filters) {
    return manageImage.pruneImages(filters);
  }

  @Override
  public void pull(StreamCallback<CreateImageInfo> callback, Duration timeout, String imageName) {
    manageImage.pull(callback, timeout, imageName);
  }

  @Override
  public void pull(StreamCallback<CreateImageInfo> callback, Duration timeout, String imageName, String tag) {
    manageImage.pull(callback, timeout, imageName, tag);
  }

  @Override
  public void pull(StreamCallback<CreateImageInfo> callback, Duration timeout, String imageName, String tag, String authBase64Encoded) {
    manageImage.pull(callback, timeout, imageName, tag, authBase64Encoded);
  }

  @Override
  public void importUrl(StreamCallback<CreateImageInfo> callback, Duration timeout, String url) {
    manageImage.importUrl(callback, timeout, url);
  }

  @Override
  public void importUrl(StreamCallback<CreateImageInfo> callback, Duration timeout, String url, String repository) {
    manageImage.importUrl(callback, timeout, url, repository);
  }

  @Override
  public void importUrl(StreamCallback<CreateImageInfo> callback, Duration timeout, String url, String repository, String tag) {
    manageImage.importUrl(callback, timeout, url, repository, tag);
  }

  @Override
  public void importStream(StreamCallback<CreateImageInfo> callback, Duration timeout, InputStream stream) {
    manageImage.importStream(callback, timeout, stream);
  }

  @Override
  public void importStream(StreamCallback<CreateImageInfo> callback, Duration timeout, InputStream stream, String repository) {
    manageImage.importStream(callback, timeout, stream, repository);
  }

  @Override
  public void importStream(StreamCallback<CreateImageInfo> callback, Duration timeout, InputStream stream, String repository, String tag) {
    manageImage.importStream(callback, timeout, stream, repository, tag);
  }

  @Override
  public void push(String image) {
    manageImage.push(image);
  }

  @Override
  public void push(StreamCallback<PushImageInfo> callback, Duration timeout, String image) {
    manageImage.push(callback, timeout, image);
  }

  @Override
  public void push(String image, String authBase64Encoded) {
    manageImage.push(image, authBase64Encoded);
  }

  @Override
  public void push(StreamCallback<PushImageInfo> callback, Duration timeout, String image, String authBase64Encoded) {
    manageImage.push(callback, timeout, image, authBase64Encoded);
  }

  @Override
  public void push(String image, String authBase64Encoded, String registry) {
    manageImage.push(image, authBase64Encoded, registry);
  }

  @Override
  public void push(StreamCallback<PushImageInfo> callback, Duration timeout, String image, String authBase64Encoded, String registry) {
    manageImage.push(callback, timeout, image, authBase64Encoded, registry);
  }

  @Override
  public EngineResponseContent<List<ImageDeleteResponseItem>> rmi(String image) {
    return manageImage.rmi(image);
  }

  @Override
  public EngineResponseContent<InputStream> save(List<String> images) {
    return manageImage.save(images);
  }

  @Override
  public void tag(String image, String repository) {
    manageImage.tag(image, repository);
  }

  @Override
  public String findImageId(String imageName) {
    return manageImage.findImageId(imageName);
  }

  @Override
  public String findImageId(String imageName, String tag) {
    return manageImage.findImageId(imageName, tag);
  }


  // ManageContainer
  @Override
  public void attach(String containerId, String detachKeys, Boolean logs, Boolean stream, Boolean stdin, Boolean stdout, Boolean stderr, StreamCallback<Frame> callback, Duration timeout) {
    manageContainer.attach(containerId, detachKeys, logs, stream, stdin, stdout, stderr, callback, timeout);
  }

  @Override
  public void resizeTTY(String container, Integer height, Integer width) {
    manageContainer.resizeTTY(container, height, width);
  }

  @Override
  public WebSocket attachWebsocket(String containerId, String detachKeys, Boolean logs, Boolean stream, Boolean stdin, Boolean stdout, Boolean stderr, WebSocketListener listener) {
    return manageContainer.attachWebsocket(containerId, detachKeys, logs, stream, stdin, stdout, stderr, listener);
  }

  @Override
  public EngineResponseContent<IDResponse> commit(String container, Map query) {
    return manageContainer.commit(container, query);
  }

  @Override
  public EngineResponseContent<IDResponse> commit(String container, Map query, Map config) {
    return manageContainer.commit(container, query, config);
  }

  @Override
  public EngineResponseContent<Map<String, Object>> getArchiveStats(String container, String path) {
    return manageContainer.getArchiveStats(container, path);
  }

  @Override
  public byte[] extractFile(String container, String filename) {
    return manageContainer.extractFile(container, filename);
  }

  @Override
  public EngineResponseContent<InputStream> getArchive(String container, String path) {
    return manageContainer.getArchive(container, path);
  }

  @Override
  public void putArchive(String container, String path, InputStream archive) {
    manageContainer.putArchive(container, path, archive);
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> createContainer(ContainerCreateRequest containerCreateRequest) {
    return manageContainer.createContainer(containerCreateRequest);
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> createContainer(ContainerCreateRequest containerCreateRequest, String name) {
    return manageContainer.createContainer(containerCreateRequest, name);
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> createContainer(ContainerCreateRequest containerCreateRequest, String name, String authBase64Encoded) {
    return manageContainer.createContainer(containerCreateRequest, name, authBase64Encoded);
  }

  @Override
  public EngineResponseContent<List<FilesystemChange>> diff(String container) {
    return manageContainer.diff(container);
  }

  @Override
  public EngineResponseContent<IDResponse> createExec(String container, ExecConfig execConfig) {
    return manageContainer.createExec(container, execConfig);
  }

  @Override
  public void startExec(String execId, ExecStartConfig execStartConfig, StreamCallback<Frame> callback, Duration timeout) {
    manageContainer.startExec(execId, execStartConfig, callback, timeout);
  }

  @Override
  public EngineResponseContent<ExecInspectResponse> inspectExec(String execId) {
    return manageContainer.inspectExec(execId);
  }

  @Override
  public EngineResponseContent<IDResponse> exec(String container, List<String> command, StreamCallback<Frame> callback, Duration timeout) {
    return manageContainer.exec(container, command, callback, timeout);
  }

  @Override
  public EngineResponseContent<IDResponse> exec(String container, List<String> command, StreamCallback<Frame> callback, Duration timeout, Map<String, Object> execConfig) {
    return manageContainer.exec(container, command, callback, timeout, execConfig);
  }

  @Override
  public void resizeExec(String exec, Integer height, Integer width) {
    manageContainer.resizeExec(exec, height, width);
  }

  @Override
  public EngineResponseContent<InputStream> export(String container) {
    return manageContainer.export(container);
  }

  @Override
  public EngineResponseContent<ContainerInspectResponse> inspectContainer(String container) {
    return manageContainer.inspectContainer(container);
  }

  @Override
  public void kill(String container) {
    manageContainer.kill(container);
  }

  @Override
  public void logs(String container, Map<String, Object> query, StreamCallback<Frame> callback, Duration timeout) {
    manageContainer.logs(container, query, callback, timeout);
  }

  @Override
  public void waitForLogEvent(String container, Map<String, Object> query, Predicate<Frame> matcher, Duration timeout) {
    manageContainer.waitForLogEvent(container, query, matcher, timeout);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Map<String, Object> query) {
    return manageContainer.ps(query);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps() {
    return manageContainer.ps();
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Boolean all) {
    return manageContainer.ps(all);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Boolean all, Integer limit) {
    return manageContainer.ps(all, limit);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Boolean all, Integer limit, Boolean size) {
    return manageContainer.ps(all, limit, size);
  }

  @Override
  public EngineResponseContent<List<ContainerSummary>> ps(Boolean all, Integer limit, Boolean size, String filters) {
    return manageContainer.ps(all, limit, size, filters);
  }

  @Override
  public void pause(String container) {
    manageContainer.pause(container);
  }

  @Override
  public EngineResponseContent<ContainerPruneResponse> pruneContainers() {
    return manageContainer.pruneContainers();
  }

  @Override
  public EngineResponseContent<ContainerPruneResponse> pruneContainers(String filters) {
    return manageContainer.pruneContainers(filters);
  }

  @Override
  public void rename(String container, String newName) {
    manageContainer.rename(container, newName);
  }

  @Override
  public void restart(String containerIdOrName) {
    manageContainer.restart(containerIdOrName);
  }

  @Override
  public void rm(String containerIdOrName) {
    manageContainer.rm(containerIdOrName);
  }

  @Override
  public void rm(String containerIdOrName, Map<String, Object> query) {
    manageContainer.rm(containerIdOrName, query);
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> run(ContainerCreateRequest containerCreateRequest) {
    return manageContainer.run(containerCreateRequest);
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> run(ContainerCreateRequest containerCreateRequest, String name) {
    return manageContainer.run(containerCreateRequest, name);
  }

  @Override
  public EngineResponseContent<ContainerCreateResponse> run(ContainerCreateRequest containerCreateRequest, String name, String authBase64Encoded) {
    return manageContainer.run(containerCreateRequest, name, authBase64Encoded);
  }

  @Override
  public void startContainer(String container) {
    manageContainer.startContainer(container);
  }

  @Override
  public void stats(String container, Boolean stream, StreamCallback<Object> callback, Duration timeout) {
    manageContainer.stats(container, stream, callback, timeout);
  }

  @Override
  public void stop(String containerIdOrName) {
    manageContainer.stop(containerIdOrName);
  }

  @Override
  public void stop(String containerIdOrName, Integer timeoutSeconds) {
    manageContainer.stop(containerIdOrName, timeoutSeconds);
  }

  @Override
  public void stop(String containerIdOrName, Duration timeout) {
    manageContainer.stop(containerIdOrName, timeout);
  }

  @Override
  public EngineResponseContent<ContainerTopResponse> top(String containerIdOrName) {
    return manageContainer.top(containerIdOrName);
  }

  @Override
  public EngineResponseContent<ContainerTopResponse> top(String containerIdOrName, String psArgs) {
    return manageContainer.top(containerIdOrName, psArgs);
  }

  @Override
  public void unpause(String container) {
    manageContainer.unpause(container);
  }

  @Override
  public EngineResponseContent<ContainerUpdateResponse> updateContainer(String container, ContainerUpdateRequest containerUpdateRequest) {
    return manageContainer.updateContainer(container, containerUpdateRequest);
  }

  @Override
  public EngineResponseContent<ContainerWaitResponse> wait(String containerIdOrName) {
    return manageContainer.wait(containerIdOrName);
  }

  @Override
  public EngineResponseContent<ContainerWaitResponse> wait(String containerIdOrName, ContainerApi.ConditionContainerWait condition) {
    return manageContainer.wait(containerIdOrName, condition);
  }


  // ManageVolume
  @Override
  public EngineResponseContent<Volume> createVolume() {
    return manageVolume.createVolume();
  }

  @Override
  public EngineResponseContent<Volume> createVolume(VolumeCreateRequest volumeCreateOptions) {
    return manageVolume.createVolume(volumeCreateOptions);
  }

  @Override
  public EngineResponseContent<Volume> inspectVolume(String name) {
    return manageVolume.inspectVolume(name);
  }

  @Override
  @Deprecated
  public EngineResponseContent<VolumeListResponse> volumes(Map<String, Object> query) {
    return manageVolume.volumes(query);
  }

  @Override
  public EngineResponseContent<VolumeListResponse> volumes() {
    return manageVolume.volumes();
  }

  @Override
  public EngineResponseContent<VolumeListResponse> volumes(String filters) {
    return manageVolume.volumes(filters);
  }

  @Override
  @Deprecated
  public EngineResponseContent<VolumePruneResponse> pruneVolumes(Map<String, Object> query) {
    return manageVolume.pruneVolumes(query);
  }

  @Override
  public EngineResponseContent<VolumePruneResponse> pruneVolumes() {
    return manageVolume.pruneVolumes();
  }

  @Override
  public EngineResponseContent<VolumePruneResponse> pruneVolumes(String filters) {
    return manageVolume.pruneVolumes(filters);
  }

  @Override
  public void rmVolume(String name) {
    manageVolume.rmVolume(name);
  }


  // ManageNetwork
  @Override
  public void connectNetwork(String network, String container) {
    manageNetwork.connectNetwork(network, container);
  }

  @Override
  public void disconnectNetwork(String network, String container) {
    manageNetwork.disconnectNetwork(network, container);
  }

  @Override
  public EngineResponseContent<NetworkCreateResponse> createNetwork(String name) {
    return manageNetwork.createNetwork(name);
  }

  @Override
  public EngineResponseContent<NetworkCreateResponse> createNetwork(NetworkCreateRequest networkCreateRequest) {
    return manageNetwork.createNetwork(networkCreateRequest);
  }

  @Override
  public EngineResponseContent<NetworkInspect> inspectNetwork(String name) {
    return manageNetwork.inspectNetwork(name);
  }

  @Override
  @Deprecated
  public EngineResponseContent<List<NetworkSummary>> networks(Map<String, Object> query) {
    return manageNetwork.networks(query);
  }

  @Override
  public EngineResponseContent<List<NetworkSummary>> networks() {
    return manageNetwork.networks();
  }

  @Override
  public EngineResponseContent<List<NetworkSummary>> networks(String filters) {
    return manageNetwork.networks(filters);
  }

  @Override
  @Deprecated
  public EngineResponseContent<NetworkPruneResponse> pruneNetworks(Map<String, Object> query) {
    return manageNetwork.pruneNetworks(query);
  }

  @Override
  public EngineResponseContent<NetworkPruneResponse> pruneNetworks() {
    return manageNetwork.pruneNetworks();
  }

  @Override
  public EngineResponseContent<NetworkPruneResponse> pruneNetworks(String filters) {
    return manageNetwork.pruneNetworks(filters);
  }

  @Override
  public void rmNetwork(String name) {
    manageNetwork.rmNetwork(name);
  }


  // ManageSwarm
  @Override
  public SwarmInitRequest newSwarmInitRequest() {
    return manageSwarm.newSwarmInitRequest();
  }

  @Override
  public EngineResponseContent<String> initSwarm() {
    return manageSwarm.initSwarm();
  }

  @Override
  public EngineResponseContent<String> initSwarm(SwarmInitRequest swarmInitRequest) {
    return manageSwarm.initSwarm(swarmInitRequest);
  }

  @Override
  public void joinSwarm(SwarmJoinRequest swarmJoinRequest) {
    manageSwarm.joinSwarm(swarmJoinRequest);
  }

  @Override
  public EngineResponseContent<Swarm> inspectSwarm() {
    return manageSwarm.inspectSwarm();
  }

  @Override
  public String getSwarmWorkerToken() {
    return manageSwarm.getSwarmWorkerToken();
  }

  @Override
  public String rotateSwarmWorkerToken() {
    return manageSwarm.rotateSwarmWorkerToken();
  }

  @Override
  public String getSwarmManagerToken() {
    return manageSwarm.getSwarmManagerToken();
  }

  @Override
  public String rotateSwarmManagerToken() {
    return manageSwarm.rotateSwarmManagerToken();
  }

  @Override
  public void leaveSwarm() {
    manageSwarm.leaveSwarm();
  }

  @Override
  public void leaveSwarm(Boolean force) {
    manageSwarm.leaveSwarm(force);
  }

  @Override
  public void unlockSwarm(String unlockKey) {
    manageSwarm.unlockSwarm(unlockKey);
  }

  @Override
  public String getSwarmManagerUnlockKey() {
    return manageSwarm.getSwarmManagerUnlockKey();
  }

  @Override
  public String rotateSwarmManagerUnlockKey() {
    return manageSwarm.rotateSwarmManagerUnlockKey();
  }

  @Override
  public void updateSwarm(long version, SwarmSpec spec) {
    manageSwarm.updateSwarm(version, spec);
  }

  @Override
  public void updateSwarm(long version, SwarmSpec spec, Boolean rotateWorkerToken) {
    manageSwarm.updateSwarm(version, spec, rotateWorkerToken);
  }

  @Override
  public void updateSwarm(long version, SwarmSpec spec, Boolean rotateWorkerToken, Boolean rotateManagerToken) {
    manageSwarm.updateSwarm(version, spec, rotateWorkerToken, rotateManagerToken);
  }

  @Override
  public void updateSwarm(long version, SwarmSpec spec, Boolean rotateWorkerToken, Boolean rotateManagerToken, Boolean rotateManagerUnlockKey) {
    manageSwarm.updateSwarm(version, spec, rotateWorkerToken, rotateManagerToken, rotateManagerUnlockKey);
  }


  // ManageSecret
  @Override
  public EngineResponseContent<IDResponse> createSecret(String name, byte[] secretData) {
    return manageSecret.createSecret(name, secretData);
  }

  @Override
  public EngineResponseContent<IDResponse> createSecret(String name, byte[] secretData, Map<String, String> labels) {
    return manageSecret.createSecret(name, secretData, labels);
  }

  @Override
  public EngineResponseContent<Secret> inspectSecret(String secretId) {
    return manageSecret.inspectSecret(secretId);
  }

  @Override
  @Deprecated
  public EngineResponseContent<List<Secret>> secrets(Map<String, Object> query) {
    return manageSecret.secrets(query);
  }

  @Override
  public EngineResponseContent<List<Secret>> secrets() {
    return manageSecret.secrets();
  }

  @Override
  public EngineResponseContent<List<Secret>> secrets(String filters) {
    return manageSecret.secrets(filters);
  }

  @Override
  public void rmSecret(String secretId) {
    manageSecret.rmSecret(secretId);
  }

  @Override
  public void updateSecret(String secretId, long version, SecretSpec secretSpec) {
    manageSecret.updateSecret(secretId, version, secretSpec);
  }


  // ManageConfig
  @Override
  public EngineResponseContent<IDResponse> createConfig(String name, byte[] configData) {
    return manageConfig.createConfig(name, configData);
  }

  @Override
  public EngineResponseContent<IDResponse> createConfig(String name, byte[] configData, Map<String, String> labels) {
    return manageConfig.createConfig(name, configData, labels);
  }

  @Override
  public EngineResponseContent<Config> inspectConfig(String configId) {
    return manageConfig.inspectConfig(configId);
  }

  @Override
  @Deprecated
  public EngineResponseContent<List<Config>> configs(Map<String, Object> query) {
    return manageConfig.configs(query);
  }

  @Override
  public EngineResponseContent<List<Config>> configs() {
    return manageConfig.configs();
  }

  @Override
  public EngineResponseContent<List<Config>> configs(String filters) {
    return manageConfig.configs(filters);
  }

  @Override
  public void rmConfig(String configId) {
    manageConfig.rmConfig(configId);
  }

  @Override
  public void updateConfig(String configId, long version, ConfigSpec configSpec) {
    manageConfig.updateConfig(configId, version, configSpec);
  }


  // ManageService
  @Override
  public EngineResponseContent<ServiceCreateResponse> createService(ServiceCreateRequest serviceSpec) {
    return manageService.createService(serviceSpec);
  }

  @Override
  public EngineResponseContent<ServiceCreateResponse> createService(ServiceCreateRequest serviceSpec, String encodedRegistryAuth) {
    return manageService.createService(serviceSpec, encodedRegistryAuth);
  }

  @Override
  public EngineResponseContent<Service> inspectService(String name) {
    return manageService.inspectService(name);
  }

  @Override
  public Service awaitServiceConverged(String name, Duration timeout) {
    return manageService.awaitServiceConverged(name, timeout);
  }

  @Override
  public EngineResponseContent<List<Service>> services(Map<String, Object> query) {
    return manageService.services(query);
  }

  @Override
  public EngineResponseContent<List<Service>> services() {
    return manageService.services();
  }

  @Override
  public EngineResponseContent<List<Service>> services(String filters) {
    return manageService.services(filters);
  }

  @Override
  public EngineResponseContent<List<Service>> services(String filters, Boolean status) {
    return manageService.services(filters, status);
  }

  @Override
  public EngineResponseContent<List<Task>> tasksOfService(String service) {
    return manageService.tasksOfService(service);
  }

  @Override
  public EngineResponseContent<List<Task>> tasksOfService(String service, Map<String, Object> query) {
    return manageService.tasksOfService(service, query);
  }

  @Override
  public void rmService(String name) {
    manageService.rmService(name);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> scaleService(String name, int replicas) {
    return manageService.scaleService(name, replicas);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, String rollback) {
    return manageService.updateService(name, version, rollback);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, String rollback, String registryAuthFrom) {
    return manageService.updateService(name, version, rollback, registryAuthFrom);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, String rollback, String registryAuthFrom, String encodedRegistryAuth) {
    return manageService.updateService(name, version, rollback, registryAuthFrom, encodedRegistryAuth);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, ServiceUpdateRequest serviceSpec) {
    return manageService.updateService(name, version, serviceSpec);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, ServiceUpdateRequest serviceSpec, String registryAuthFrom) {
    return manageService.updateService(name, version, serviceSpec, registryAuthFrom);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, ServiceUpdateRequest serviceSpec, String registryAuthFrom, String encodedRegistryAuth) {
    return manageService.updateService(name, version, serviceSpec, registryAuthFrom, encodedRegistryAuth);
  }


  // ManageStack
  @Override
  public void stackDeploy(String namespace, DeployStackConfig deployConfig, DeployStackOptions options) {
    manageStack.stackDeploy(namespace, deployConfig, options);
  }

  @Override
  public Collection<Stack> lsStacks() {
    return manageStack.lsStacks();
  }

  @Override
  public EngineResponseContent<List<Task>> stackPs(String namespace) {
    return manageStack.stackPs(namespace);
  }

  @Override
  public EngineResponseContent<List<Task>> stackPs(String namespace, Map filters) {
    return manageStack.stackPs(namespace, filters);
  }

  @Override
  public void stackRm(String namespace) {
    manageStack.stackRm(namespace);
  }

  @Override
  public EngineResponseContent<List<Service>> stackServices(String namespace) {
    return manageStack.stackServices(namespace);
  }

  @Override
  public EngineResponseContent<List<Service>> stackServices(String namespace, Map filters) {
    return manageStack.stackServices(namespace, filters);
  }


  // ManageNode
  @Override
  public EngineResponseContent<Node> inspectNode(String name) {
    return manageNode.inspectNode(name);
  }

  @Override
  @Deprecated
  public EngineResponseContent<List<Node>> nodes(Map<String, Object> query) {
    return manageNode.nodes(query);
  }

  @Override
  public EngineResponseContent<List<Node>> nodes() {
    return manageNode.nodes();
  }

  @Override
  public EngineResponseContent<List<Node>> nodes(String filters) {
    return manageNode.nodes(filters);
  }

  @Override
  public void promoteNodes(String[] node) {
    manageNode.promoteNodes(node);
  }

  @Override
  public void demoteNodes(String[] node) {
    manageNode.demoteNodes(node);
  }

  @Override
  public void rmNode(String name) {
    manageNode.rmNode(name);
  }

  @Override
  public void updateNode(String name, long version, NodeSpec nodeSpec) {
    manageNode.updateNode(name, version, nodeSpec);
  }

  @Override
  public EngineResponseContent<List<Task>> tasksOnNode(String node) {
    return manageNode.tasksOnNode(node);
  }

  @Override
  public EngineResponseContent<List<Task>> tasksOnNode(String node, Map<String, Object> query) {
    return manageNode.tasksOnNode(node, query);
  }


  // ManageTask
  @Override
  @Deprecated
  public EngineResponseContent<List<Task>> tasks(Map<String, Object> query) {
    return manageTask.tasks(query);
  }

  @Override
  public EngineResponseContent<List<Task>> tasks() {
    return manageTask.tasks();
  }

  @Override
  public EngineResponseContent<List<Task>> tasks(String filters) {
    return manageTask.tasks(filters);
  }

  @Override
  public EngineResponseContent<Task> inspectTask(String name) {
    return manageTask.inspectTask(name);
  }


  // ManageDistribution
  @Override
  public EngineResponseContent<DistributionInspect> descriptor(String image) {
    return manageDistribution.descriptor(image);
  }
}
