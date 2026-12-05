package de.gesellix.docker.client.stack;

import de.gesellix.docker.client.EngineResponseContent;
import de.gesellix.docker.client.authentication.ManageAuthentication;
import de.gesellix.docker.client.config.ManageConfig;
import de.gesellix.docker.client.network.ManageNetwork;
import de.gesellix.docker.client.node.ManageNode;
import de.gesellix.docker.client.secret.ManageSecret;
import de.gesellix.docker.client.service.ManageService;
import de.gesellix.docker.client.stack.types.StackConfig;
import de.gesellix.docker.client.stack.types.StackSecret;
import de.gesellix.docker.client.system.ManageSystem;
import de.gesellix.docker.client.tasks.ManageTask;
import de.gesellix.docker.remote.api.Config;
import de.gesellix.docker.remote.api.ConfigSpec;
import de.gesellix.docker.remote.api.NetworkCreateRequest;
import de.gesellix.docker.remote.api.NetworkSummary;
import de.gesellix.docker.remote.api.Node;
import de.gesellix.docker.remote.api.NodeState;
import de.gesellix.docker.remote.api.Secret;
import de.gesellix.docker.remote.api.SecretSpec;
import de.gesellix.docker.remote.api.Service;
import de.gesellix.docker.remote.api.ServiceCreateRequest;
import de.gesellix.docker.remote.api.ServiceSpec;
import de.gesellix.docker.remote.api.ServiceSpecModeReplicated;
import de.gesellix.docker.remote.api.ServiceUpdateRequest;
import de.gesellix.docker.remote.api.ServiceUpdateResponse;
import de.gesellix.docker.remote.api.SystemInfo;
import de.gesellix.docker.remote.api.Task;
import de.gesellix.docker.remote.api.TaskSpec;
import de.gesellix.docker.remote.api.TaskSpecContainerSpec;
import de.gesellix.docker.remote.api.TaskSpecContainerSpecConfigsInner;
import de.gesellix.docker.remote.api.TaskSpecContainerSpecSecretsInner;
import de.gesellix.docker.remote.api.TaskState;
import de.gesellix.util.GroovyTruth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class ManageStackClient implements ManageStack {

  private final Logger log = LoggerFactory.getLogger(ManageStackClient.class);

  private final ManageService manageService;
  private final ManageTask manageTask;
  private final ManageNode manageNode;
  private final ManageNetwork manageNetwork;
  private final ManageSecret manageSecret;
  private final ManageConfig manageConfig;
  private final ManageSystem manageSystem;
  private final ManageAuthentication manageAuthentication;

  public ManageStackClient(
      ManageService manageService,
      ManageTask manageTask,
      ManageNode manageNode,
      ManageNetwork manageNetwork,
      ManageSecret manageSecret,
      ManageConfig manageConfig,
      ManageSystem manageSystem,
      ManageAuthentication manageAuthentication) {
    this.manageService = manageService;
    this.manageTask = manageTask;
    this.manageNode = manageNode;
    this.manageNetwork = manageNetwork;
    this.manageSecret = manageSecret;
    this.manageConfig = manageConfig;
    this.manageSystem = manageSystem;
    this.manageAuthentication = manageAuthentication;
  }

  private static boolean isEmpty(String s) {
    return s == null || s.isEmpty();
  }

  private static boolean isEmpty(Map<?, ?> map) {
    return map == null || map.isEmpty();
  }

  /**
   * @return {@code [filters: [label: [(label): true]]]}
   */
  private static Map<String, Object> labelFilter(String label) {
    Map<String, Object> labels = new LinkedHashMap<>();
    labels.put(label, true);
    Map<String, Object> filters = new LinkedHashMap<>();
    filters.put("label", labels);
    Map<String, Object> query = new LinkedHashMap<>();
    query.put("filters", filters);
    return query;
  }

  /**
   * @return {@code [filters: [name: [name]]]}
   */
  private static Map<String, Object> nameFilter(String name) {
    List<String> names = new ArrayList<>();
    names.add(name);
    Map<String, Object> filters = new LinkedHashMap<>();
    filters.put("name", names);
    Map<String, Object> query = new LinkedHashMap<>();
    query.put("filters", filters);
    return query;
  }

  @Override
  public Collection<Stack> lsStacks() {
    log.info("docker stack ls");

    Map<String, Stack> stacksByName = new LinkedHashMap<>();

    EngineResponseContent<List<Service>> services = manageService.services(labelFilter(LabelNamespace));
    if (services.getContent() != null) {
      for (Service service : services.getContent()) {
        String stackName = service.getSpec().getLabels().get(LabelNamespace);
        if (stacksByName.get(stackName) == null) {
          Stack stack = new Stack();
          stack.setName(stackName);
          stack.setServices(0);
          stacksByName.put(stackName, stack);
        }
        Stack stack = stacksByName.get(stackName);
        stack.setServices(stack.getServices() + 1);
      }
    }

    return stacksByName.values();
  }

  @Override
  public void stackDeploy(String namespace, DeployStackConfig config, DeployStackOptions options) {
    log.info("docker stack deploy");

    checkDaemonIsSwarmManager();

    if (options.isPruneServices()) {
      Set<String> serviceNames = config.getServices().keySet();
      pruneServices(namespace, serviceNames);
    }

    createNetworks(namespace, config.getNetworks());
    Map<String, String> changedSecrets = createSecrets(namespace, config.getSecrets());
    Map<String, String> changedConfigs = createConfigs(namespace, config.getConfigs());

    if (config.getServices() != null) {
      for (ServiceSpec serviceSpec : config.getServices().values()) {
        TaskSpec taskTemplate = serviceSpec.getTaskTemplate();
        TaskSpecContainerSpec containerSpec = taskTemplate != null ? taskTemplate.getContainerSpec() : null;

        List<TaskSpecContainerSpecSecretsInner> containerSpecSecrets = containerSpec != null ? containerSpec.getSecrets() : null;
        if (containerSpecSecrets != null && !containerSpecSecrets.isEmpty()) {
          changedSecrets.forEach((String name, String secretId) -> {
            int index = indexOfSecret(containerSpecSecrets, name);
            if (index >= 0) {
              containerSpecSecrets.set(index, new TaskSpecContainerSpecSecretsInner(
                  containerSpecSecrets.get(index).getFile(),
                  secretId,
                  name
              ));
            }
          });
        }

        List<TaskSpecContainerSpecConfigsInner> containerSpecConfigs = containerSpec != null ? containerSpec.getConfigs() : null;
        if (containerSpecConfigs != null && !containerSpecConfigs.isEmpty()) {
          changedConfigs.forEach((String name, String configId) -> {
            int index = indexOfConfig(containerSpecConfigs, name);
            if (index >= 0) {
              containerSpecConfigs.set(index, new TaskSpecContainerSpecConfigsInner(
                  containerSpecConfigs.get(index).getFile(),
                  containerSpecConfigs.get(index).getRuntime(),
                  configId,
                  name
              ));
            }
          });
        }
      }
    }

    createOrUpdateServices(namespace, config.getServices(), options.isSendRegistryAuth());
  }

  private static int indexOfSecret(List<TaskSpecContainerSpecSecretsInner> secrets, String name) {
    for (int i = 0; i < secrets.size(); i++) {
      if (Objects.equals(secrets.get(i).getSecretName(), name)) {
        return i;
      }
    }
    return -1;
  }

  private static int indexOfConfig(List<TaskSpecContainerSpecConfigsInner> configs, String name) {
    for (int i = 0; i < configs.size(); i++) {
      if (Objects.equals(configs.get(i).getConfigName(), name)) {
        return i;
      }
    }
    return -1;
  }

  /**
   * Creates the networks which don't exist, yet. The map keys are ignored, networks are identified by their name.
   * Adds the namespace label to the given network.
   */
  public void createNetworks(String namespace, Map<String, NetworkCreateRequest> networks) {
    EngineResponseContent<List<NetworkSummary>> existingNetworks = manageNetwork.networks(labelFilter(LabelNamespace + "=" + namespace));
    List<String> existingNetworkNames = new ArrayList<>();
    if (existingNetworks.getContent() != null) {
      for (NetworkSummary network : existingNetworks.getContent()) {
        existingNetworkNames.add(network.getName());
      }
    }
    if (networks == null) {
      return;
    }
    for (NetworkCreateRequest network : networks.values()) {
      String name = network.getName();
      if (!existingNetworkNames.contains(name)) {
        log.info("create network {}: {}", name, network);
        if (isEmpty(network.getLabels())) {
          network.setLabels(new LinkedHashMap<>());
        }
        network.getLabels().put(LabelNamespace, namespace);
        manageNetwork.createNetwork(network);
      }
    }
  }

  /**
   * Creates or updates the secrets, identified by their name. Adds the namespace label to the given secret.
   *
   * @return the secret ids by secret name
   */
  public Map<String, String> createSecrets(String namespace, Map<String, StackSecret> secrets) {
    Map<String, String> secretIdsByName = new LinkedHashMap<>();
    for (StackSecret secret : secrets.values()) {
      List<Secret> knownSecrets = manageSecret.secrets(nameFilter(secret.getName())).getContent();
      log.debug("known: {}", knownSecrets);

      if (isEmpty(secret.getLabels())) {
        secret.setLabels(new HashMap<>());
      }
      secret.getLabels().put(LabelNamespace, namespace);

      String secretId;
      if (knownSecrets.isEmpty()) {
        log.info("create secret {}: {}", secret.getName(), secret);
        secretId = manageSecret.createSecret(secret.getName(), secret.getData(), secret.getLabels()).getContent().getId();
      } else {
        if (knownSecrets.size() != 1) {
          throw new IllegalStateException("ambiguous secret name '" + secret.getName() + "'");
        }
        Secret knownSecret = knownSecrets.get(0);
        log.info("update secret {}: {}", secret.getName(), secret);
        secretId = knownSecret.getID();
        manageSecret.updateSecret(
            knownSecret.getID(),
            knownSecret.getVersion().getIndex(),
            new SecretSpec(
                secret.getName(),
                secret.getLabels(),
                // platform charset, as in the former implementation
                new String(secret.getData()),
                secret.getDriver(),
                secret.getTemplating()));
      }
      secretIdsByName.put(secret.getName(), secretId);
    }
    return secretIdsByName;
  }

  /**
   * Creates or updates the configs, identified by their name. Adds the namespace label to the given config.
   *
   * @return the config ids by config name
   */
  public Map<String, String> createConfigs(String namespace, Map<String, StackConfig> configs) {
    Map<String, String> configIdsByName = new LinkedHashMap<>();
    for (StackConfig config : configs.values()) {
      List<Config> knownConfigs = manageConfig.configs(nameFilter(config.getName())).getContent();
      log.debug("known: {}", knownConfigs);

      if (isEmpty(config.getLabels())) {
        config.setLabels(new HashMap<>());
      }
      config.getLabels().put(LabelNamespace, namespace);

      String configId;
      if (knownConfigs.isEmpty()) {
        log.info("create config {}: {}", config.getName(), config);
        configId = manageConfig.createConfig(config.getName(), config.getData(), config.getLabels()).getContent().getId();
      } else {
        if (knownConfigs.size() != 1) {
          throw new IllegalStateException("ambiguous config name '" + config.getName() + "'");
        }
        Config knownConfig = knownConfigs.get(0);
        log.info("update config {}: {}", config.getName(), config);
        configId = knownConfig.getID();
        manageConfig.updateConfig(
            knownConfig.getID(),
            knownConfig.getVersion().getIndex(),
            new ConfigSpec(
                config.getName(),
                config.getLabels(),
                // platform charset, as in the former implementation
                new String(config.getData()),
                config.getTemplating()));
      }
      configIdsByName.put(config.getName(), configId);
    }
    return configIdsByName;
  }

  /**
   * Removes the services of the stack which are not part of the given services.
   *
   * @param services the service names without the namespace prefix
   */
  public void pruneServices(String namespace, Collection<String> services) {
    EngineResponseContent<List<Service>> oldServices = stackServices(namespace);
    List<Service> pruneServices = new ArrayList<>();
    for (Service service : oldServices.getContent()) {
      // descope returns the name without the namespace prefix
      String descoped = service.getSpec().getName().substring((namespace + "_").length());
      if (!services.contains(descoped)) {
        pruneServices.add(service);
      }
    }

    for (Service service : pruneServices) {
      manageService.rmService(service.getID());
    }
  }

  public void createOrUpdateServices(String namespace, Map<String, ServiceSpec> services, boolean sendRegistryAuth) {
    Map<String, Service> existingServicesByName = new HashMap<>();
    EngineResponseContent<List<Service>> existingServices = stackServices(namespace);
    if (existingServices.getContent() != null) {
      for (Service service : existingServices.getContent()) {
        existingServicesByName.put(service.getSpec().getName(), service);
      }
    }

    if (services == null) {
      return;
    }
    for (Map.Entry<String, ServiceSpec> entry : services.entrySet()) {
      String internalName = entry.getKey();
      ServiceSpec serviceSpec = entry.getValue();

      String name = namespace + "_" + internalName;
      serviceSpec.setName(isEmpty(serviceSpec.getName()) ? name : serviceSpec.getName());
      if (isEmpty(serviceSpec.getLabels())) {
        serviceSpec.setLabels(new HashMap<>());
      }
      serviceSpec.getLabels().put(LabelNamespace, namespace);

      String encodedAuth = "";
      if (sendRegistryAuth) {
        // Retrieve encoded auth token from the image reference
        String image = serviceSpec.getTaskTemplate().getContainerSpec().getImage();
        encodedAuth = manageAuthentication.retrieveEncodedAuthTokenForImage(image);
      }

      Service service = existingServicesByName.get(name);
      if (service != null) {
        log.info("Updating service {} (id {}): {}", name, service.getID(), serviceSpec);

        ServiceUpdateRequest updateRequest = new ServiceUpdateRequest(
            serviceSpec.getName(),
            serviceSpec.getLabels(),
            serviceSpec.getTaskTemplate(),
            serviceSpec.getMode(),
            serviceSpec.getUpdateConfig(),
            serviceSpec.getRollbackConfig(),
            serviceSpec.getNetworks(),
            serviceSpec.getEndpointSpec());
        EngineResponseContent<ServiceUpdateResponse> response = manageService.updateService(
            service.getID(),
            service.getVersion().getIndex(),
            updateRequest,
            null,
            sendRegistryAuth ? encodedAuth : null);
        List<String> warnings = response.getContent().getWarnings();
        if (warnings != null) {
          for (String warning : warnings) {
            log.warn(warning);
          }
        }
      } else {
        log.info("Creating service {}: {}", name, serviceSpec);

        ServiceCreateRequest createRequest = new ServiceCreateRequest(
            serviceSpec.getName(),
            serviceSpec.getLabels(),
            serviceSpec.getTaskTemplate(),
            serviceSpec.getMode(),
            serviceSpec.getUpdateConfig(),
            serviceSpec.getRollbackConfig(),
            serviceSpec.getNetworks(),
            serviceSpec.getEndpointSpec());
        manageService.createService(createRequest, sendRegistryAuth ? encodedAuth : null);
      }
    }
  }

  /**
   * checkDaemonIsSwarmManager does an Info API call to verify that the daemon is
   * a swarm manager. This is necessary because we must create networks before we
   * create services, but the API call for creating a network does not return a
   * proper status code when it can't create a network in the "global" scope.
   */
  public void checkDaemonIsSwarmManager() {
    EngineResponseContent<SystemInfo> info = manageSystem.info();
    SystemInfo systemInfo = info != null ? info.getContent() : null;
    Boolean controlAvailable = systemInfo != null && systemInfo.getSwarm() != null
        ? systemInfo.getSwarm().getControlAvailable()
        : null;
    if (controlAvailable == null || !controlAvailable) {
      throw new IllegalStateException("This node is not a swarm manager. Use \"docker swarm init\" or \"docker swarm join\" to connect this node to swarm and try again.");
    }
  }

  @Override
  public EngineResponseContent<List<Task>> stackPs(String namespace) {
    return stackPs(namespace, new HashMap<>());
  }

  /**
   * Note: a non-empty filters map is modified, the namespace label filter is added to it.
   */
  @Override
  @SuppressWarnings("rawtypes")
  public EngineResponseContent<List<Task>> stackPs(String namespace, Map filters) {
    log.info("docker stack ps");

    Map<String, Object> actualFilters = withNamespaceFilter(namespace, filters);
    Map<String, Object> query = new LinkedHashMap<>();
    query.put("filters", actualFilters);
    return manageTask.tasks(query);
  }

  @Override
  public void stackRm(String namespace) {
    log.info("docker stack rm");

    String namespaceFilter = LabelNamespace + "=" + namespace;

    EngineResponseContent<List<Service>> services = manageService.services(labelFilter(namespaceFilter));
    EngineResponseContent<List<NetworkSummary>> networks = manageNetwork.networks(labelFilter(namespaceFilter));
    EngineResponseContent<List<Secret>> secrets = manageSecret.secrets(labelFilter(namespaceFilter));
    EngineResponseContent<List<Config>> configs = manageConfig.configs(labelFilter(namespaceFilter));

    if (services.getContent() != null) {
      for (Service service : services.getContent()) {
        manageService.rmService(service.getID());
      }
    }
    if (networks.getContent() != null) {
      for (NetworkSummary network : networks.getContent()) {
        manageNetwork.rmNetwork(network.getId());
      }
    }
    if (secrets.getContent() != null) {
      for (Secret secret : secrets.getContent()) {
        manageSecret.rmSecret(secret.getID());
      }
    }
    if (configs.getContent() != null) {
      for (Config config : configs.getContent()) {
        manageConfig.rmConfig(config.getID());
      }
    }
  }

  @Override
  public EngineResponseContent<List<Service>> stackServices(String namespace) {
    return stackServices(namespace, new HashMap<>());
  }

  /**
   * Note: a non-empty filters map is modified, the namespace label filter is added to it.
   */
  @Override
  @SuppressWarnings("rawtypes")
  public EngineResponseContent<List<Service>> stackServices(String namespace, Map filters) {
    log.info("docker stack services");

    Map<String, Object> actualFilters = withNamespaceFilter(namespace, filters);
    Map<String, Object> query = new LinkedHashMap<>();
    query.put("filters", actualFilters);
    return manageService.services(query);
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static Map<String, Object> withNamespaceFilter(String namespace, Map filters) {
    String namespaceFilter = LabelNamespace + "=" + namespace;

    Map<String, Object> actualFilters = isEmpty(filters) ? new HashMap<>() : (Map<String, Object>) filters;
    Object label = actualFilters.get("label");
    if (Boolean.TRUE.equals(GroovyTruth.asBoolean(label))) {
      ((Map<String, Object>) label).put(namespaceFilter, true);
    } else {
      Map<String, Object> labels = new LinkedHashMap<>();
      labels.put(namespaceFilter, true);
      actualFilters.put("label", labels);
    }
    return actualFilters;
  }

  /**
   * Note: services in global mode are skipped (kept from the former implementation).
   */
  public Map<String, ServiceInfo> getInfoByServiceId(EngineResponseContent<List<Service>> services) {
    EngineResponseContent<List<Node>> nodes = manageNode.nodes();
    List<String> activeNodes = new ArrayList<>();
    for (Node node : nodes.getContent()) {
      String activeNodeId = node.getStatus().getState() != NodeState.Down ? node.getID() : null;
      if (activeNodeId != null) {
        activeNodes.add(activeNodeId);
      }
    }

    Map<String, Integer> running = new HashMap<>();
    Map<String, Integer> tasksNoShutdown = new HashMap<>();

    Map<String, Object> serviceIds = new LinkedHashMap<>();
    if (services.getContent() != null) {
      for (Service service : services.getContent()) {
        serviceIds.put(service.getID(), true);
      }
    }
    Map<String, Object> serviceFilter = new LinkedHashMap<>();
    serviceFilter.put("service", serviceIds);
    Map<String, Object> query = new LinkedHashMap<>();
    query.put("filters", serviceFilter);
    EngineResponseContent<List<Task>> tasks = manageTask.tasks(query);
    if (tasks.getContent() != null) {
      for (Task task : tasks.getContent()) {
        if (task.getDesiredState() != TaskState.Shutdown) {
          tasksNoShutdown.merge(task.getServiceID(), 1, Integer::sum);
        }
        if (activeNodes.contains(task.getNodeID()) && task.getStatus().getState() == TaskState.Running) {
          running.merge(task.getServiceID(), 1, Integer::sum);
        }
      }
    }

    Map<String, ServiceInfo> infoByServiceId = new LinkedHashMap<>();
    if (services.getContent() != null) {
      for (Service service : services.getContent()) {
        ServiceSpecModeReplicated replicated = service.getSpec().getMode().getReplicated();
        int runningTasks = running.getOrDefault(service.getID(), 0);
        if (replicated != null && replicated.getReplicas() != null && replicated.getReplicas() != 0) {
          infoByServiceId.put(service.getID(), new ServiceInfo("replicated", runningTasks + "/" + replicated.getReplicas()));
        } else if (Boolean.TRUE.equals(GroovyTruth.asBoolean(service.getSpec().getMode().getGlobal()))) {
          // the stray '}' is kept from the former implementation
          infoByServiceId.put(service.getID(), new ServiceInfo("global", runningTasks + "}/" + tasksNoShutdown.get(service.getID())));
        }
      }
    }
    return infoByServiceId;
  }

  public static class ServiceInfo {

    private String mode;
    private String replicas;

    public ServiceInfo() {
    }

    private ServiceInfo(String mode, String replicas) {
      this.mode = mode;
      this.replicas = replicas;
    }

    public String getMode() {
      return mode;
    }

    public void setMode(String mode) {
      this.mode = mode;
    }

    public String getReplicas() {
      return replicas;
    }

    public void setReplicas(String replicas) {
      this.replicas = replicas;
    }

    @Override
    public String toString() {
      return mode + ", " + replicas;
    }
  }
}
