package de.gesellix.docker.client.stack;

import de.gesellix.docker.client.DockerClient;
import de.gesellix.docker.client.EnvFileParser;
import de.gesellix.docker.client.LocalDocker;
import de.gesellix.docker.client.stack.types.StackConfig;
import de.gesellix.docker.client.stack.types.StackSecret;
import de.gesellix.docker.compose.ComposeFileReader;
import de.gesellix.docker.compose.types.ComposeConfig;
import de.gesellix.docker.compose.types.Deploy;
import de.gesellix.docker.compose.types.Environment;
import de.gesellix.docker.compose.types.ExtraHosts;
import de.gesellix.docker.compose.types.Healthcheck;
import de.gesellix.docker.compose.types.Ipam;
import de.gesellix.docker.compose.types.IpamConfig;
import de.gesellix.docker.compose.types.Labels;
import de.gesellix.docker.compose.types.Limits;
import de.gesellix.docker.compose.types.Logging;
import de.gesellix.docker.compose.types.Placement;
import de.gesellix.docker.compose.types.PlacementPreferences;
import de.gesellix.docker.compose.types.PortConfig;
import de.gesellix.docker.compose.types.PortConfigs;
import de.gesellix.docker.compose.types.Reservations;
import de.gesellix.docker.compose.types.Resources;
import de.gesellix.docker.compose.types.RestartPolicy;
import de.gesellix.docker.compose.types.ServiceConfig;
import de.gesellix.docker.compose.types.ServiceNetwork;
import de.gesellix.docker.compose.types.ServiceSecret;
import de.gesellix.docker.compose.types.ServiceVolume;
import de.gesellix.docker.compose.types.ServiceVolumeBind;
import de.gesellix.docker.compose.types.ServiceVolumeType;
import de.gesellix.docker.compose.types.StackNetwork;
import de.gesellix.docker.compose.types.StackService;
import de.gesellix.docker.compose.types.StackVolume;
import de.gesellix.docker.compose.types.UpdateConfig;
import de.gesellix.docker.remote.api.EndpointPortConfig;
import de.gesellix.docker.remote.api.EndpointSpec;
import de.gesellix.docker.remote.api.HealthConfig;
import de.gesellix.docker.remote.api.IPAM;
import de.gesellix.docker.remote.api.IPAMConfig;
import de.gesellix.docker.remote.api.Limit;
import de.gesellix.docker.remote.api.Mount;
import de.gesellix.docker.remote.api.MountBindOptions;
import de.gesellix.docker.remote.api.MountVolumeOptions;
import de.gesellix.docker.remote.api.MountVolumeOptionsDriverConfig;
import de.gesellix.docker.remote.api.NetworkAttachmentConfig;
import de.gesellix.docker.remote.api.NetworkCreateRequest;
import de.gesellix.docker.remote.api.NetworkInspect;
import de.gesellix.docker.remote.api.ResourceObject;
import de.gesellix.docker.remote.api.ServiceSpec;
import de.gesellix.docker.remote.api.ServiceSpecMode;
import de.gesellix.docker.remote.api.ServiceSpecModeReplicated;
import de.gesellix.docker.remote.api.ServiceSpecUpdateConfig;
import de.gesellix.docker.remote.api.TaskSpec;
import de.gesellix.docker.remote.api.TaskSpecContainerSpec;
import de.gesellix.docker.remote.api.TaskSpecContainerSpecConfigsInner;
import de.gesellix.docker.remote.api.TaskSpecContainerSpecConfigsInnerFile;
import de.gesellix.docker.remote.api.TaskSpecContainerSpecSecretsInner;
import de.gesellix.docker.remote.api.TaskSpecContainerSpecSecretsInnerFile;
import de.gesellix.docker.remote.api.TaskSpecLogDriver;
import de.gesellix.docker.remote.api.TaskSpecPlacement;
import de.gesellix.docker.remote.api.TaskSpecPlacementPreferencesInner;
import de.gesellix.docker.remote.api.TaskSpecPlacementPreferencesInnerSpread;
import de.gesellix.docker.remote.api.TaskSpecResources;
import de.gesellix.docker.remote.api.TaskSpecRestartPolicy;
import de.gesellix.util.GroovyTruth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static de.gesellix.docker.client.stack.ManageStack.LabelNamespace;

public class DeployConfigReader {

  private final Logger log = LoggerFactory.getLogger(DeployConfigReader.class);

  private DockerClient dockerClient;

  private ComposeFileReader composeFileReader = new ComposeFileReader();

  private Map<String, ChronoUnit> unitBySymbol = new LinkedHashMap<>();

  {
    unitBySymbol.put("ns", ChronoUnit.NANOS);
    unitBySymbol.put("us", ChronoUnit.MICROS);
    unitBySymbol.put("µs", ChronoUnit.MICROS); // U+00B5 = micro symbol
    unitBySymbol.put("μs", ChronoUnit.MICROS); // U+03BC = Greek letter mu
    unitBySymbol.put("ms", ChronoUnit.MILLIS);
    unitBySymbol.put("s", ChronoUnit.SECONDS);
    unitBySymbol.put("m", ChronoUnit.MINUTES);
    unitBySymbol.put("h", ChronoUnit.HOURS);
  }

  private final String numberWithUnitRegex = "(\\d*)\\.?(\\d*)(\\D+)";
  private final Pattern pattern = Pattern.compile(numberWithUnitRegex);

  public DeployConfigReader(DockerClient dockerClient) {
    this.dockerClient = dockerClient;
  }

  private static boolean isEmpty(String s) {
    return s == null || s.isEmpty();
  }

  private static boolean isEmpty(Map<?, ?> map) {
    return map == null || map.isEmpty();
  }

  private static boolean isEmpty(List<?> list) {
    return list == null || list.isEmpty();
  }

  private static <T> List<T> orEmpty(List<T> list) {
    return isEmpty(list) ? new ArrayList<>() : list;
  }

  private static Long toLong(Integer value) {
    return value == null ? null : value.longValue();
  }

  /**
   * @see #loadCompose(String, InputStream, String, Map)
   * @deprecated uses the environment of this process, pass an explicit environment instead
   */
  @Deprecated
  public DeployStackConfig loadCompose(String namespace, InputStream composeFile, String workingDir) {
    return loadCompose(namespace, composeFile, workingDir, System.getenv());
  }

  public DeployStackConfig loadCompose(String namespace, InputStream composeFile, String workingDir, Map<String, String> environment) {
    ComposeConfig composeConfig = composeFileReader.load(composeFile, workingDir, environment);
    log.info("composeContent: {}}", composeConfig);

    Set<String> uniqueServiceNetworkNames = new LinkedHashSet<>();
    if (composeConfig.getServices() != null) {
      for (StackService service : composeConfig.getServices().values()) {
        if (isEmpty(service.getNetworks())) {
          uniqueServiceNetworkNames.add("default");
        } else {
          uniqueServiceNetworkNames.addAll(service.getNetworks().keySet());
        }
      }
    }
    List<String> serviceNetworkNames = new ArrayList<>(uniqueServiceNetworkNames);
    log.info("service network names: {}", serviceNetworkNames);

    Networks networks = networks(namespace, serviceNetworkNames, isEmpty(composeConfig.getNetworks()) ? new LinkedHashMap<>() : composeConfig.getNetworks());
    Map<String, StackSecret> secrets = secrets(namespace, composeConfig.getSecrets(), workingDir);
    Map<String, StackConfig> configs = configs(namespace, composeConfig.getConfigs(), workingDir);
    Map<String, ServiceSpec> services = services(namespace, composeConfig.getServices(), composeConfig.getNetworks(), composeConfig.getVolumes());

    DeployStackConfig cfg = new DeployStackConfig();
    cfg.setNetworks(networks.getNetworkConfigs());
    cfg.setSecrets(secrets);
    cfg.setConfigs(configs);
    cfg.setServices(services);
    return cfg;
  }

  public Map<String, ServiceSpec> services(
      String namespace,
      Map<String, StackService> services,
      Map<String, StackNetwork> networks,
      Map<String, StackVolume> volumes) {
    Map<String, ServiceSpec> serviceSpec = new LinkedHashMap<>();
    if (services == null) {
      log.info("services {}", serviceSpec);
      return serviceSpec;
    }
    for (Map.Entry<String, StackService> entry : services.entrySet()) {
      String name = entry.getKey();
      StackService service = entry.getValue();
      Deploy deploy = service.getDeploy();

      // the labels of the compose model are reused, when not empty
      Map<String, String> serviceLabels = labelEntriesOrNew(deploy != null ? deploy.getLabels() : null);
      serviceLabels.put(LabelNamespace, namespace);

      Map<String, String> containerLabels = labelEntriesOrNew(service.getLabels());
      containerLabels.put(LabelNamespace, namespace);

      Long stopGracePeriod = null;
      if (!isEmpty(service.getStopGracePeriod())) {
        stopGracePeriod = parseDuration(service.getStopGracePeriod()).toNanos();
      }

      List<String> env = convertEnvironment(service.getWorkingDir(), service.getEnvFile(), service.getEnvironment());
      Collections.sort(env);

      List<String> extraHosts = convertExtraHosts(service.getExtraHosts());
      Collections.sort(extraHosts);

      ServiceSpec serviceConfig = new ServiceSpec();
      serviceConfig.setName(namespace + "_" + name);
      serviceConfig.setLabels(serviceLabels);
      serviceConfig.setEndpointSpec(serviceEndpoints(deploy != null ? deploy.getEndpointMode() : null, service.getPorts()));
      serviceConfig.setMode(serviceMode(deploy != null ? deploy.getMode() : null, deploy != null ? deploy.getReplicas() : null));
      List<NetworkAttachmentConfig> serviceNetworks = convertServiceNetworks(isEmpty(service.getNetworks()) ? new LinkedHashMap<>() : service.getNetworks(), networks, namespace, name);
      serviceConfig.setNetworks(serviceNetworks);
      serviceConfig.setUpdateConfig(convertUpdateConfig(deploy != null ? deploy.getUpdateConfig() : null));
      Placement placement = deploy != null ? deploy.getPlacement() : null;
      serviceConfig.setTaskTemplate(new TaskSpec(
          null,
          new TaskSpecContainerSpec(
              service.getImage(),
              containerLabels,
              service.getEntrypoint() != null ? orEmpty(service.getEntrypoint().getParts()) : new ArrayList<>(),
              service.getCommand() != null ? orEmpty(service.getCommand().getParts()) : new ArrayList<>(),
              service.getHostname(),
              env,
              service.getWorkingDir(),
              service.getUser(),
              new ArrayList<>(),
              null,
              service.getTty(),
              service.getStdinOpen(),
              null,
              volumesToMounts(namespace, service.getVolumes(), volumes),
              service.getStopSignal(),
              stopGracePeriod,
              convertHealthcheck(service.getHealthcheck()),
              extraHosts,
              null,
              prepareServiceSecrets(namespace, service.getSecrets()),
              null,
              prepareServiceConfigs(namespace, service.getConfigs()),
              null,
              null,
              new LinkedHashMap<>(),
              new ArrayList<>(),
              new ArrayList<>(),
              new ArrayList<>()
          ),
          null,
          serviceResources(deploy != null ? deploy.getResources() : null),
          restartPolicy(service.getRestart(), deploy != null ? deploy.getRestartPolicy() : null),
          new TaskSpecPlacement(
              placement != null ? placement.getConstraints() : null,
              placementPreferences(placement != null ? placement.getPreferences() : null),
              deploy != null ? toLong(deploy.getMaxReplicasPerNode()) : null,
              null
          ),
          null,
          null,
          serviceNetworks,
          logDriver(service.getLogging())
      ));
      serviceSpec.put(name, serviceConfig);
    }
    log.info("services {}", serviceSpec);
    return serviceSpec;
  }

  /**
   * @return the entries of the given labels when not empty, otherwise a new map
   */
  private static Map<String, String> labelEntriesOrNew(Labels labels) {
    Map<String, String> entries = labels != null ? labels.getEntries() : null;
    return isEmpty(entries) ? new LinkedHashMap<>() : entries;
  }

  public List<TaskSpecContainerSpecConfigsInner> prepareServiceConfigs(String namespace, List<Map<String, ServiceConfig>> configs) {
    List<TaskSpecContainerSpecConfigsInner> result = new ArrayList<>();
    if (configs == null) {
      return result;
    }
    for (Map<String, ServiceConfig> item : configs) {
      if (item.size() > 1) {
        throw new RuntimeException("expected a unique config entry");
      }
      if (item.isEmpty()) {
        throw new java.util.NoSuchElementException("Cannot access first() element from an empty List");
      }
      Map.Entry<String, ServiceConfig> entry = item.entrySet().iterator().next();
      ServiceConfig value = entry.getValue();
      result.add(new TaskSpecContainerSpecConfigsInner(
          new TaskSpecContainerSpecConfigsInnerFile(
              fileName(value != null ? value.getTarget() : null, value != null ? value.getSource() : null, entry.getKey()),
              value != null && !isEmpty(value.getUid()) ? value.getUid() : "0",
              value != null && !isEmpty(value.getGid()) ? value.getGid() : "0",
              value != null && value.getMode() != 0 ? value.getMode() : 0444
          ),
          null,
          "<WILL_BE_PROVIDED_DURING_DEPLOY>",
          namespace + "_" + entry.getKey()
      ));
    }
    return result;
  }

  public List<TaskSpecContainerSpecSecretsInner> prepareServiceSecrets(String namespace, List<Map<String, ServiceSecret>> secrets) {
    List<TaskSpecContainerSpecSecretsInner> result = new ArrayList<>();
    if (secrets == null) {
      return result;
    }
    for (Map<String, ServiceSecret> item : secrets) {
      if (item.size() > 1) {
        throw new RuntimeException("expected a unique secret entry");
      }
      if (item.isEmpty()) {
        throw new java.util.NoSuchElementException("Cannot access first() element from an empty List");
      }
      Map.Entry<String, ServiceSecret> entry = item.entrySet().iterator().next();
      ServiceSecret value = entry.getValue();
      result.add(new TaskSpecContainerSpecSecretsInner(
          new TaskSpecContainerSpecSecretsInnerFile(
              fileName(value != null ? value.getTarget() : null, value != null ? value.getSource() : null, entry.getKey()),
              value != null && !isEmpty(value.getUid()) ? value.getUid() : "0",
              value != null && !isEmpty(value.getGid()) ? value.getGid() : "0",
              value != null && value.getMode() != 0 ? value.getMode() : 0444
          ),
          "<WILL_BE_PROVIDED_DURING_DEPLOY>",
          namespace + "_" + entry.getKey()
      ));
    }
    return result;
  }

  private static String fileName(String target, String source, String key) {
    if (!isEmpty(target)) {
      return target;
    }
    return !isEmpty(source) ? source : key;
  }

  /**
   * Note: relative env files are resolved against the given workingDir, which is the service's working_dir.
   */
  public List<String> convertEnvironment(String workingDir, List<String> envFiles, Environment environment) {
    List<String> entries = new ArrayList<>();
    if (envFiles != null) {
      for (String filename : envFiles) {
        File file = new File(filename);
        if (!file.isAbsolute()) {
          if (workingDir == null) {
            // the former implementation failed, too (ambiguous File constructor for a null parent)
            throw new IllegalArgumentException("relative env_file '" + filename + "' needs a working_dir");
          }
          file = new File(workingDir, filename);
        }
        entries.addAll(new EnvFileParser().parse(file));
      }
    }
    Map<String, String> environmentEntries = environment != null ? environment.getEntries() : null;
    if (environmentEntries != null) {
      environmentEntries.forEach((name, value) -> entries.add(name + "=" + value));
    }
    return entries;
  }

  public List<String> convertExtraHosts(ExtraHosts extraHosts) {
    List<String> hosts = new ArrayList<>();
    Map<String, String> entries = extraHosts != null ? extraHosts.getEntries() : null;
    if (entries != null) {
      entries.forEach((host, ip) -> hosts.add(host + " " + ip));
    }
    return hosts;
  }

  /**
   * Note: fails when maxFailureRatio is missing (kept from the former implementation).
   */
  public ServiceSpecUpdateConfig convertUpdateConfig(UpdateConfig updateConfig) {
    if (updateConfig == null) {
      return null;
    }

    long parallel = 1;
    if (updateConfig.getParallelism() != null && updateConfig.getParallelism() != 0) {
      parallel = updateConfig.getParallelism();
    }

    long delay = 0;
    if (!isEmpty(updateConfig.getDelay())) {
      delay = parseDuration(updateConfig.getDelay()).toNanos();
    }

    long monitor = 0;
    if (!isEmpty(updateConfig.getMonitor())) {
      monitor = parseDuration(updateConfig.getMonitor()).toNanos();
    }

    Float maxFailureRatio = updateConfig.getMaxFailureRatio();
    if (maxFailureRatio == null) {
      throw new IllegalArgumentException("update_config needs a max_failure_ratio");
    }

    return new ServiceSpecUpdateConfig(
        parallel,
        delay,
        !isEmpty(updateConfig.getFailureAction())
            ? Arrays.stream(ServiceSpecUpdateConfig.FailureAction.values()).filter(action -> action.getValue().equals(updateConfig.getFailureAction())).findFirst().orElse(null)
            : null,
        monitor,
        // the exact binary value of the float, as in the former implementation
        new BigDecimal(maxFailureRatio.doubleValue()),
        !isEmpty(updateConfig.getOrder())
            ? Arrays.stream(ServiceSpecUpdateConfig.Order.values()).filter(order -> order.getValue().equals(updateConfig.getOrder())).findFirst().orElse(null)
            : null
    );
  }

  /**
   * Note: the aliases of the given service networks are modified, the service name is added for user defined networks.
   */
  public List<NetworkAttachmentConfig> convertServiceNetworks(
      Map<String, ServiceNetwork> serviceNetworks,
      Map<String, StackNetwork> networkConfigs,
      String namespace,
      String serviceName) {

    boolean isWindows = LocalDocker.isNativeWindows(dockerClient);

    if (serviceNetworks == null || serviceNetworks.isEmpty()) {
      serviceNetworks = new LinkedHashMap<>();
      serviceNetworks.put("default", null);
    }

    List<NetworkAttachmentConfig> serviceNetworkConfigs = new ArrayList<>();

    for (Map.Entry<String, ServiceNetwork> entry : serviceNetworks.entrySet()) {
      String networkName = entry.getKey();
      ServiceNetwork serviceNetwork = entry.getValue();
      if ((networkConfigs == null || !networkConfigs.containsKey(networkName)) && !"default".equals(networkName)) {
        throw new IllegalStateException("service " + serviceName + " references network " + networkName + ", which is not declared");
      }

      List<String> aliases = new ArrayList<>();
      if (serviceNetwork != null) {
        aliases = serviceNetwork.getAliases();
      }

      String target = getTargetNetworkName(namespace, networkName, networkConfigs);
      if (isUserDefined(target, isWindows)) {
        aliases.add(serviceName);
      }

      serviceNetworkConfigs.add(new NetworkAttachmentConfig(
          target,
          aliases,
          null
      ));
    }

    serviceNetworkConfigs.sort(new NetworkConfigByTargetComparator());
    return serviceNetworkConfigs;
  }

  public String getTargetNetworkName(String namespace, String networkName, Map<String, StackNetwork> networkConfigs) {
    if (networkConfigs != null && networkConfigs.containsKey(networkName)) {
      StackNetwork networkConfig = networkConfigs.get(networkName);
      if (networkConfig != null && !isEmpty(networkConfig.getName())) {
        return networkConfig.getName();
      } else if (networkConfig != null && networkConfig.getExternal() != null && networkConfig.getExternal().getExternal()) {
        if (!isEmpty(networkConfig.getExternal().getName())) {
          return networkConfig.getExternal().getName();
        } else {
          return networkName;
        }
      }
    }
    return namespace + "_" + networkName;
  }

  public static class NetworkConfigByTargetComparator implements Comparator<NetworkAttachmentConfig> {

    private static final Comparator<String> NULLS_FIRST = Comparator.nullsFirst(Comparator.naturalOrder());

    @Override
    public int compare(NetworkAttachmentConfig o1, NetworkAttachmentConfig o2) {
      return NULLS_FIRST.compare(o1.getTarget(), o2.getTarget());
    }
  }

  public TaskSpecLogDriver logDriver(Logging logging) {
    if (logging != null) {
      return new TaskSpecLogDriver(
          logging.getDriver(),
          logging.getOptions()
      );
    }
    return null;
  }

  public HealthConfig convertHealthcheck(Healthcheck healthcheck) {
    if (healthcheck == null) {
      return null;
    }

    Integer retries = null;
    Long timeout = null;
    Long interval = null;
    Long startPeriod = null;
    Long startInterval = null;

    if (Boolean.TRUE.equals(healthcheck.getDisable())) {
      if (healthcheck.getTest() != null && !isEmpty(healthcheck.getTest().getParts())) {
        throw new IllegalArgumentException("test and disable can't be set at the same time");
      }
      return new HealthConfig(new ArrayList<>(Collections.singletonList("NONE")), null, null, null, null, null);
    }

    if (!isEmpty(healthcheck.getTimeout())) {
      timeout = parseDuration(healthcheck.getTimeout()).toNanos();
    }
    if (!isEmpty(healthcheck.getInterval())) {
      interval = parseDuration(healthcheck.getInterval()).toNanos();
    }
    if (Boolean.TRUE.equals(GroovyTruth.asBoolean(healthcheck.getRetries()))) {
      retries = healthcheck.getRetries().intValue();
    }
    if (!isEmpty(healthcheck.getStartPeriod())) {
      startPeriod = parseDuration(healthcheck.getStartPeriod()).toNanos();
    }
    if (!isEmpty(healthcheck.getStartInterval())) {
      startInterval = parseDuration(healthcheck.getStartInterval()).toNanos();
    }

    return new HealthConfig(
        healthcheck.getTest().getParts(),
        interval != null ? interval : 0L,
        timeout != null ? timeout : 0L,
        retries,
        startPeriod,
        startInterval
    );
  }

  /**
   * Parses durations like {@code 1h30m} or {@code -1.5ms}.
   * <p>
   * Note: fractions are only applied for units smaller than a second (kept from the former implementation).
   */
  public Duration parseDuration(String durationAsString) {
    String sign = "+";
    if (durationAsString.matches("[-+].+")) {
      sign = durationAsString.substring(0, 1);
      durationAsString = durationAsString.substring(1);
    }
    Matcher matcher = pattern.matcher(durationAsString);

    Duration duration = Duration.of(0, ChronoUnit.NANOS);
    boolean ok = false;
    while (matcher.find()) {
      if (matcher.groupCount() != 3) {
        throw new IllegalStateException("expected 3 groups, but got " + matcher.groupCount());
      }
      String pre = isEmpty(matcher.group(1)) ? "0" : matcher.group(1);
      String post = isEmpty(matcher.group(2)) ? "0" : matcher.group(2);
      String symbol = matcher.group(3);
      if (isEmpty(symbol)) {
        throw new IllegalArgumentException("missing unit in duration '" + durationAsString + "'");
      }
      ChronoUnit unit = unitBySymbol.get(symbol);
      if (unit == null) {
        throw new IllegalArgumentException("unknown unit " + symbol + " in duration '" + durationAsString + "'");
      }

      double scale = Math.pow(10, post.length());

      duration = duration
          .plus(Integer.parseInt(pre), unit)
          .plus((int) (Integer.parseInt(post) * (unit.getDuration().getNano() / scale)), ChronoUnit.NANOS);

      ok = true;
    }

    if (!ok) {
      throw new IllegalStateException("duration couldn't be parsed: '" + durationAsString + "'");
    }
    return duration.multipliedBy("-".equals(sign) ? -1 : 1);
  }

  public TaskSpecRestartPolicy restartPolicy(String restart, RestartPolicy restartPolicy) {
    // TODO: log if restart is being ignored
    if (restartPolicy == null) {
      Map<String, String> policy = parseRestartPolicy(restart);
      String name = policy.get("name");
      switch (name) {
        case "":
        case "no":
          return null;

        case "always":
        case "unless-stopped":
          return new TaskSpecRestartPolicy(
              TaskSpecRestartPolicy.Condition.Any,
              null,
              null,
              null
          );

        case "on-failure":
          Object maximumRetryCount = ((Map<?, ?>) policy).get("maximumRetryCount");
          if (maximumRetryCount == null) {
            // as in the former implementation (Groovy's 'null as int')
            throw new ClassCastException("Cannot cast object 'null' with class 'null' to class 'int'. Try 'java.lang.Integer' instead");
          }
          return new TaskSpecRestartPolicy(
              TaskSpecRestartPolicy.Condition.OnFailure,
              null,
              ((Number) maximumRetryCount).longValue(),
              null
          );

        default:
          throw new IllegalArgumentException("unknown restart policy: " + restart);
      }
    } else {
      Long delay = null;
      if (!isEmpty(restartPolicy.getDelay())) {
        delay = parseDuration(restartPolicy.getDelay()).toNanos();
      }
      Long window = null;
      if (!isEmpty(restartPolicy.getWindow())) {
        window = parseDuration(restartPolicy.getWindow()).toNanos();
      }
      return new TaskSpecRestartPolicy(
          Arrays.stream(TaskSpecRestartPolicy.Condition.values()).filter(c -> c.getValue().equals(restartPolicy.getCondition())).findFirst().orElse(null),
          delay,
          toLong(restartPolicy.getMaxAttempts()),
          window
      );
    }
  }

  /**
   * @return a map with the policy {@code name}, and the {@code maximumRetryCount} as Integer value (sic) when given.
   */
  @SuppressWarnings({"unchecked", "rawtypes"})
  public Map<String, String> parseRestartPolicy(String policy) {
    Map restartPolicy = new LinkedHashMap();
    restartPolicy.put("name", "");
    if (isEmpty(policy)) {
      return restartPolicy;
    }

    String[] parts = policy.split(":");
    if (parts.length > 2) {
      throw new IllegalArgumentException("invalid restart policy format: '" + policy);
    }

    if (parts.length == 2) {
      if (!isInteger(parts[1])) {
        throw new IllegalArgumentException("maximum retry count must be an integer");
      }

      restartPolicy.put("maximumRetryCount", Integer.parseInt(parts[1]));
    }
    restartPolicy.put("name", parts[0]);
    return restartPolicy;
  }

  /**
   * Groovy's {@code String.isInteger()}, which trims the value.
   */
  private static boolean isInteger(String s) {
    try {
      Integer.valueOf(s.trim());
      return true;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  public TaskSpecResources serviceResources(Resources resources) {
    if (resources != null && (resources.getLimits() != null || resources.getReservations() != null)) {
      double nanoMultiplier = Math.pow(10, 9);
      return new TaskSpecResources(
          getTaskSpecResourcesLimits(resources.getLimits(), nanoMultiplier),
          getTaskSpecResourcesReservation(resources.getReservations(), nanoMultiplier),
          null,
          null
      );
    }
    return new TaskSpecResources();
  }

  public Limit getTaskSpecResourcesLimits(Limits limits, double nanoMultiplier) {
    if (limits != null) {
      if (!isEmpty(limits.getNanoCpus())) {
        if (limits.getNanoCpus().contains("/")) {
          // TODO
          throw new UnsupportedOperationException("not supported, yet");
        } else {
          return new Limit(
              (long) (Double.parseDouble(limits.getNanoCpus()) * nanoMultiplier),
              Long.parseLong(limits.getMemory()),
              null
          );
        }
      }
      return new Limit(
          null,
          Long.parseLong(limits.getMemory()),
          null
      );
    }
    return null;
  }

  public ResourceObject getTaskSpecResourcesReservation(Reservations reservations, double nanoMultiplier) {
    if (reservations != null) {
      if (!isEmpty(reservations.getNanoCpus())) {
        if (reservations.getNanoCpus().contains("/")) {
          // TODO
          throw new UnsupportedOperationException("not supported, yet");
        } else {
          return new ResourceObject(
              (long) (Double.parseDouble(reservations.getNanoCpus()) * nanoMultiplier),
              Long.parseLong(reservations.getMemory()),
              null
          );
        }
      }
      return new ResourceObject(
          null,
          Long.parseLong(reservations.getMemory()),
          null
      );
    }
    return null;
  }

  public List<Mount> volumesToMounts(String namespace, List<ServiceVolume> serviceVolumes, Map<String, StackVolume> stackVolumes) {
    List<Mount> mounts = new ArrayList<>();
    if (serviceVolumes != null) {
      for (ServiceVolume serviceVolume : serviceVolumes) {
        mounts.add(volumeToMount(namespace, serviceVolume, stackVolumes));
      }
    }
    return mounts;
  }

  /**
   * Note: the labels of a named stack volume are modified, the namespace label is added.
   */
  public Mount volumeToMount(String namespace, ServiceVolume volumeSpec, Map<String, StackVolume> stackVolumes) {
    if ("".equals(volumeSpec.getSource())) {
      // Anonymous volume
      return new Mount(
          volumeSpec.getTarget(),
          null,
          Arrays.stream(Mount.Type.values()).filter(type -> type.getValue().equals(volumeSpec.getType())).findFirst().orElse(null),
          null,
          null,
          null,
          null,
          null,
          null
      );
    }

    if (Objects.equals(volumeSpec.getType(), ServiceVolumeType.TypeBind.getTypeName())) {
      return new Mount(
          volumeSpec.getTarget(),
          volumeSpec.getSource(),
          Mount.Type.Bind,
          volumeSpec.getReadOnly(),
          null,
          getBindOptions(volumeSpec.getBind()),
          null,
          null,
          null);
    }

    if (!stackVolumes.containsKey(volumeSpec.getSource())) {
      throw new IllegalArgumentException("undefined volume: " + volumeSpec.getSource());
    }
    StackVolume stackVolume = stackVolumes.get(volumeSpec.getSource());

    boolean noCopy = volumeSpec.getVolume() != null && volumeSpec.getVolume().getNocopy();
    String source;
    MountVolumeOptions volumeOptions = new MountVolumeOptions();
    if (stackVolume != null && stackVolume.getExternal() != null && !isEmpty(stackVolume.getExternal().getName())) {
      volumeOptions.setNoCopy(noCopy);
      source = stackVolume.getExternal().getName();
    } else {
      Map<String, String> labels = labelEntriesOrNew(stackVolume != null ? stackVolume.getLabels() : null);
      labels.put(LabelNamespace, namespace);
      volumeOptions.setNoCopy(noCopy);
      volumeOptions.setLabels(labels);
      volumeOptions.setDriverConfig(getMountVolumeOptionsDriverConfig(stackVolume));
      source = namespace + "_" + volumeSpec.getSource();
      if (stackVolume != null && !isEmpty(stackVolume.getName())) {
        source = stackVolume.getName();
      }
    }

    return new Mount(
        volumeSpec.getTarget(),
        source,
        Mount.Type.Volume,
        volumeSpec.getReadOnly(),
        null,
        null,
        volumeOptions,
        null,
        null
    );
  }

  public boolean isReadOnly(List<String> modes) {
    return modes.contains("ro");
  }

  public boolean isNoCopy(List<String> modes) {
    return modes.contains("nocopy");
  }

  public MountVolumeOptionsDriverConfig getMountVolumeOptionsDriverConfig(StackVolume stackVolume) {
    if (stackVolume != null && !isEmpty(stackVolume.getDriver())) {
      return new MountVolumeOptionsDriverConfig(
          stackVolume.getDriver(),
          stackVolume.getDriverOpts().getOptions()
      );
    }
    return null;
  }

  public MountBindOptions getBindOptions(ServiceVolumeBind bind) {
    if (bind != null && !isEmpty(bind.getPropagation())) {
      return new MountBindOptions(
          Arrays.stream(MountBindOptions.Propagation.values()).filter(propagation -> propagation.getValue().equals(bind.getPropagation())).findFirst().orElse(null),
          null, null, null, null);
    } else {
      return null;
    }
  }

  public EndpointSpec serviceEndpoints(String endpointMode, PortConfigs portConfigs) {
    List<EndpointPortConfig> ports = new ArrayList<>();
    if (portConfigs.getPortConfigs() != null) {
      for (PortConfig portConfig : portConfigs.getPortConfigs()) {
        ports.add(new EndpointPortConfig(
            null,
            !isEmpty(portConfig.getProtocol())
                ? Arrays.stream(EndpointPortConfig.Protocol.values()).filter(p -> p.getValue().equals(portConfig.getProtocol())).findFirst().orElse(null)
                : null,
            portConfig.getTarget(),
            portConfig.getPublished(),
            !isEmpty(portConfig.getMode())
                ? Arrays.stream(EndpointPortConfig.PublishMode.values()).filter(m -> m.getValue().equals(portConfig.getMode())).findFirst().orElse(null)
                : null
        ));
      }
    }
    return new EndpointSpec(
        !isEmpty(endpointMode)
            ? Arrays.stream(EndpointSpec.Mode.values()).filter(m -> m.getValue().equals(endpointMode)).findFirst().orElse(null)
            : EndpointSpec.Mode.Vip,
        ports
    );
  }

  public ServiceSpecMode serviceMode(String mode, Integer replicas) {
    boolean hasReplicas = replicas != null && replicas != 0;
    if ("global".equals(mode)) {
      if (hasReplicas) {
        throw new IllegalArgumentException("replicas can only be used with replicated mode");
      }
      return new ServiceSpecMode(null, new LinkedHashMap<>(), null, null);
    }
    if (mode == null || mode.isEmpty() || "replicated".equals(mode)) {
      return new ServiceSpecMode(new ServiceSpecModeReplicated(hasReplicas ? replicas.longValue() : 1L), null, null, null);
    }
    throw new IllegalArgumentException("Unknown mode: '" + mode + "'");
  }

  /**
   * The networks to create and the external networks, which have been validated.
   * <p>
   * Supports Groovy's multiple assignment: {@code def (networkConfigs, externalNetworkNames) = reader.networks(...)}.
   */
  public static class Networks {

    private final Map<String, NetworkCreateRequest> networkConfigs;
    private final List<String> externalNetworkNames;

    public Networks(Map<String, NetworkCreateRequest> networkConfigs, List<String> externalNetworkNames) {
      this.networkConfigs = networkConfigs;
      this.externalNetworkNames = externalNetworkNames;
    }

    /**
     * @return the networks to create, by their name in the compose file
     */
    public Map<String, NetworkCreateRequest> getNetworkConfigs() {
      return networkConfigs;
    }

    /**
     * @return the names of the external networks
     */
    public List<String> getExternalNetworkNames() {
      return externalNetworkNames;
    }

    /**
     * Supports Groovy's multiple assignment.
     *
     * @param index 0 for {@link #getNetworkConfigs()}, 1 for {@link #getExternalNetworkNames()}
     */
    public Object getAt(int index) {
      switch (index) {
        case 0:
          return networkConfigs;
        case 1:
          return externalNetworkNames;
        default:
          throw new IndexOutOfBoundsException("index " + index + " out of range [0, 1]");
      }
    }

    @Override
    public boolean equals(Object o) {
      if (this == o) {
        return true;
      }
      if (o == null || getClass() != o.getClass()) {
        return false;
      }
      Networks networks = (Networks) o;
      return Objects.equals(networkConfigs, networks.networkConfigs) && Objects.equals(externalNetworkNames, networks.externalNetworkNames);
    }

    @Override
    public int hashCode() {
      return Objects.hash(networkConfigs, externalNetworkNames);
    }

    @Override
    public String toString() {
      return "[" + networkConfigs + ", " + externalNetworkNames + "]";
    }
  }

  public Networks networks(
      String namespace,
      List<String> serviceNetworkNames,
      Map<String, StackNetwork> networks) {
    Map<String, NetworkCreateRequest> networkSpec = new LinkedHashMap<>();

    List<String> externalNetworkNames = new ArrayList<>();
    for (String internalName : serviceNetworkNames) {
      StackNetwork network = networks.get(internalName);
      String namespacedName = network != null && !isEmpty(network.getName()) ? network.getName() : namespace + "_" + internalName;
      if (network == null) {
        networkSpec.put(internalName, new NetworkCreateRequest(
            namespacedName,
            "overlay",
            null,
            null, null, null,
            null, null, null,
            null, null, null,
            getLabels(namespace, null)
        ));
      } else if (network.getExternal() != null && network.getExternal().getExternal()) {
        externalNetworkNames.add(!isEmpty(network.getExternal().getName()) ? network.getExternal().getName() : internalName);
      } else {
        networkSpec.put(internalName, new NetworkCreateRequest(
            namespacedName,
            !isEmpty(network.getDriver()) ? network.getDriver() : "overlay",
            null,
            // Groovy's Boolean.valueOf(null) resolved to valueOf(String) and returned false
            network.getInternal() != null && network.getInternal(),
            network.getAttachable(),
            null,
            null,
            null,
            getIpam(network),
            null,
            null,
            network.getDriverOpts().getOptions(),
            getLabels(namespace, network)
        ));
      }
    }

    log.info("network configs: {}", networkSpec);
    log.info("external networks: {}", externalNetworkNames);

    validateExternalNetworks(externalNetworkNames);

    return new Networks(networkSpec, externalNetworkNames);
  }

  public IPAM getIpam(StackNetwork network) {
    if (network == null) {
      return null;
    }
    Ipam ipam = network.getIpam();
    if ((ipam == null || isEmpty(ipam.getDriver())) && (ipam == null || isEmpty(ipam.getConfig()))) {
      return null;
    }
    List<IPAMConfig> ipamConfig = new ArrayList<>();
    if (!isEmpty(ipam.getConfig())) {
      for (IpamConfig config : ipam.getConfig()) {
        IPAMConfig converted = new IPAMConfig();
        converted.setSubnet(config.getSubnet());
        ipamConfig.add(converted);
      }
    }
    return new IPAM(
        ipam.getDriver(),
        ipamConfig,
        null
    );
  }

  public Map<String, String> getLabels(String namespace, StackNetwork network) {
    Map<String, String> labels = new LinkedHashMap<>();
    Map<String, String> entries = network != null && network.getLabels() != null ? network.getLabels().getEntries() : null;
    if (!isEmpty(entries)) {
      labels.putAll(entries);
    }
    labels.put(LabelNamespace, namespace);
    return labels;
  }

  public boolean isContainerNetwork(String networkName) {
    if (networkName == null) {
      return false;
    }
    String[] elements = networkName.split(":", 2);
    return elements.length > 1 && "container".equals(elements[0]);
  }

  public boolean isUserDefined(String networkName, boolean isWindows) {
    List<String> defaults = isWindows
        ? Arrays.asList("default", "none", "nat")
        : Arrays.asList("default", "bridge", "host", "none");
    return !(defaults.contains(networkName) || isContainerNetwork(networkName));
  }

  public void validateExternalNetworks(List<String> externalNetworks) {
    boolean isWindows = LocalDocker.isNativeWindows(dockerClient);
    for (String name : externalNetworks) {
      // Networks that are not user defined always exist on all nodes as
      // local-scoped networks, so there's no need to inspect them.
      if (!isUserDefined(name, isWindows)) {
        continue;
      }
      NetworkInspect network;
      try {
        network = dockerClient.inspectNetwork(name).getContent();
      } catch (Exception e) {
        log.error("network {} is declared as external, but could not be inspected. You need to create the network before the stack is deployed (with overlay driver)", name);
        throw new IllegalStateException("network " + name + " is declared as external, but could not be inspected.", e);
      }

      if (!"swarm".equals(network.getScope())) {
        log.error("network {} is declared as external, but it is not in the right scope: '{}' instead of 'swarm'", name, network.getScope());
        throw new IllegalStateException("network " + name + " is declared as external, but is not in 'swarm' scope.");
      }
    }
  }

  public Map<String, StackSecret> secrets(String namespace, Map<String, de.gesellix.docker.compose.types.StackSecret> secrets, String workingDir) {
    Map<String, StackSecret> secretSpec = new LinkedHashMap<>();
    if (secrets != null) {
      secrets.forEach((name, secret) -> {
        if (!secret.getExternal().getExternal()) {
          byte[] data = readAllBytes(Paths.get(workingDir, secret.getFile()));

          Map<String, String> labels = new HashMap<>();
          if (secret.getLabels() != null && !isEmpty(secret.getLabels().getEntries())) {
            labels.putAll(secret.getLabels().getEntries());
          }
          labels.put(LabelNamespace, namespace);

          StackSecret stackSecret = new StackSecret();
          stackSecret.setName(namespace + "_" + name);
          stackSecret.setData(data);
          stackSecret.setLabels(labels);
          secretSpec.put(name, stackSecret);
        }
      });
    }
    log.info("secrets {}", secretSpec.keySet());
    return secretSpec;
  }

  public Map<String, StackConfig> configs(String namespace, Map<String, de.gesellix.docker.compose.types.StackConfig> configs, String workingDir) {
    Map<String, StackConfig> configSpec = new LinkedHashMap<>();
    if (configs != null) {
      configs.forEach((name, config) -> {
        if (!config.getExternal().getExternal()) {
          byte[] data = readAllBytes(Paths.get(workingDir, config.getFile()));

          Map<String, String> labels = new HashMap<>();
          if (config.getLabels() != null && !isEmpty(config.getLabels().getEntries())) {
            labels.putAll(config.getLabels().getEntries());
          }
          labels.put(LabelNamespace, namespace);

          StackConfig stackConfig = new StackConfig();
          stackConfig.setName(namespace + "_" + name);
          stackConfig.setData(data);
          stackConfig.setLabels(labels);
          configSpec.put(name, stackConfig);
        }
      });
    }
    log.info("config {}", configSpec.keySet());
    return configSpec;
  }

  private static byte[] readAllBytes(Path filePath) {
    try {
      return Files.readAllBytes(filePath);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public List<TaskSpecPlacementPreferencesInner> placementPreferences(List<PlacementPreferences> preferences) {
    log.info("placementPreferences: {}", preferences);
    if (preferences == null) {
      return null;
    }
    // like Groovy's preferences[0], which is null for an empty list
    PlacementPreferences first = preferences.isEmpty() ? null : preferences.get(0);
    TaskSpecPlacementPreferencesInnerSpread spread = new TaskSpecPlacementPreferencesInnerSpread(first.getSpread());
    log.info("spread: {}", spread);
    List<TaskSpecPlacementPreferencesInner> result = new ArrayList<>();
    result.add(new TaskSpecPlacementPreferencesInner(spread));
    return result;
  }

  public DockerClient getDockerClient() {
    return dockerClient;
  }

  public void setDockerClient(DockerClient dockerClient) {
    this.dockerClient = dockerClient;
  }

  public ComposeFileReader getComposeFileReader() {
    return composeFileReader;
  }

  public void setComposeFileReader(ComposeFileReader composeFileReader) {
    this.composeFileReader = composeFileReader;
  }

  public Map<String, ChronoUnit> getUnitBySymbol() {
    return unitBySymbol;
  }

  public void setUnitBySymbol(Map<String, ChronoUnit> unitBySymbol) {
    this.unitBySymbol = unitBySymbol;
  }

  public String getNumberWithUnitRegex() {
    return numberWithUnitRegex;
  }

  public Pattern getPattern() {
    return pattern;
  }
}
