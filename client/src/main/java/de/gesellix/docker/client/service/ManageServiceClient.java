package de.gesellix.docker.client.service;

import de.gesellix.docker.client.EngineResponseContent;
import de.gesellix.docker.client.node.NodeUtil;
import de.gesellix.docker.client.tasks.ManageTask;
import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.Service;
import de.gesellix.docker.remote.api.ServiceCreateRequest;
import de.gesellix.docker.remote.api.ServiceCreateResponse;
import de.gesellix.docker.remote.api.ServiceSpecMode;
import de.gesellix.docker.remote.api.ServiceUpdateRequest;
import de.gesellix.docker.remote.api.ServiceUpdateResponse;
import de.gesellix.docker.remote.api.Task;
import de.gesellix.docker.remote.api.client.ServiceApi;
import de.gesellix.util.QueryParameterEncoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ManageServiceClient implements ManageService {

  private final Logger log = LoggerFactory.getLogger(ManageServiceClient.class);

  private final EngineApiClient client;
  private final QueryParameterEncoder queryParameterEncoder;
  private final ManageTask manageTask;
  private final NodeUtil nodeUtil;

  public ManageServiceClient(
      EngineApiClient client,
      ManageTask manageTask,
      NodeUtil nodeUtil) {
    this.client = client;
    this.queryParameterEncoder = new QueryParameterEncoder();
    this.manageTask = manageTask;
    this.nodeUtil = nodeUtil;
  }

  @Override
  public EngineResponseContent<List<Service>> services(Map<String, Object> query) {
    log.info("docker service ls");
    Map<String, Object> actualQuery = new HashMap<>();
    if (query != null) {
      actualQuery.putAll(query);
    }
    queryParameterEncoder.jsonEncodeQueryParameter(actualQuery, "filters");
    return services(
        (String) actualQuery.get("filters"),
        (Boolean) actualQuery.get("status"));
  }

  @Override
  public EngineResponseContent<List<Service>> services() {
    return services(null, null);
  }

  @Override
  public EngineResponseContent<List<Service>> services(String filters) {
    return services(filters, null);
  }

  @Override
  public EngineResponseContent<List<Service>> services(String filters, Boolean status) {
    log.info("docker service ls");
    List<Service> serviceList = client.getServiceApi().serviceList(filters, status);
    return new EngineResponseContent<>(serviceList);
  }

  @Override
  public EngineResponseContent<ServiceCreateResponse> createService(ServiceCreateRequest serviceSpec) {
    return createService(serviceSpec, null);
  }

  @Override
  public EngineResponseContent<ServiceCreateResponse> createService(ServiceCreateRequest serviceSpec, String encodedRegistryAuth) {
    log.info("docker service create");
    ServiceCreateResponse serviceCreate = client.getServiceApi().serviceCreate(serviceSpec, encodedRegistryAuth);
    return new EngineResponseContent<>(serviceCreate);
  }

  @Override
  public void rmService(String name) {
    log.info("docker service rm");
    client.getServiceApi().serviceDelete(name);
  }

  @Override
  public EngineResponseContent<Service> inspectService(String name) {
    log.info("docker service inspect");
    Service serviceInspect = client.getServiceApi().serviceInspect(name, null);
    return new EngineResponseContent<>(serviceInspect);
  }

  @Override
  public Service awaitServiceConverged(String name, Duration timeout) {
    log.info("docker service converge {}", name);
    return new ServiceConvergence(client).await(name, timeout);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, ServiceUpdateRequest serviceSpec) {
    return updateService(name, version, serviceSpec, null, null);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, ServiceUpdateRequest serviceSpec, String registryAuthFrom) {
    return updateService(name, version, serviceSpec, registryAuthFrom, null);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, ServiceUpdateRequest serviceSpec, String registryAuthFrom, String encodedRegistryAuth) {
    log.info("docker service update {}@{}", name, version);
    ServiceUpdateResponse serviceUpdate = client.getServiceApi().serviceUpdate(name, version, serviceSpec, toRegistryAuthFrom(registryAuthFrom), null, encodedRegistryAuth);
    return new EngineResponseContent<>(serviceUpdate);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, String rollback) {
    return updateService(name, version, rollback, null, null);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, String rollback, String registryAuthFrom) {
    return updateService(name, version, rollback, registryAuthFrom, null);
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, String rollback, String registryAuthFrom, String encodedRegistryAuth) {
    log.info("docker service update {}@{}", name, version);
    ServiceUpdateResponse serviceUpdate = client.getServiceApi().serviceUpdate(name, version, null, toRegistryAuthFrom(registryAuthFrom), rollback, encodedRegistryAuth);
    return new EngineResponseContent<>(serviceUpdate);
  }

  private static ServiceApi.RegistryAuthFromServiceUpdate toRegistryAuthFrom(String registryAuthFrom) {
    // null or empty means: use the default
    return registryAuthFrom != null && !registryAuthFrom.isEmpty()
        ? ServiceApi.RegistryAuthFromServiceUpdate.valueOf(registryAuthFrom)
        : ServiceApi.RegistryAuthFromServiceUpdate.Spec;
  }

  @Override
  public EngineResponseContent<ServiceUpdateResponse> scaleService(String name, int replicas) {
    log.info("docker service scale");
    Service service = inspectService(name).getContent();
    ServiceSpecMode mode = service.getSpec().getMode();
    if (mode.getReplicated() == null) {
      throw new IllegalStateException("scale can only be used with replicated mode");
    }
    mode.getReplicated().setReplicas((long) replicas);
    ServiceUpdateRequest serviceUpdateRequest = new ServiceUpdateRequest(
        null, null, null,
        mode,
        null, null,
        null, null);
    return updateService(name, service.getVersion().getIndex(), serviceUpdateRequest);
  }

  @Override
  public EngineResponseContent<List<Task>> tasksOfService(String service) {
    return tasksOfService(service, new HashMap<>());
  }

  @Override
  public EngineResponseContent<List<Task>> tasksOfService(String service, Map<String, Object> query) {
    log.info("docker service ps");
    // an empty query is replaced, too (so that the caller's empty map isn't modified)
    Map<String, Object> actualQuery = (query == null || query.isEmpty()) ? new HashMap<>() : query;
    if (!actualQuery.containsKey("filters")) {
      actualQuery.put("filters", new HashMap<>());
    }
    @SuppressWarnings("unchecked")
    Map<String, Object> filters = (Map<String, Object>) actualQuery.get("filters");
    filters.put("service", new ArrayList<>(Collections.singletonList(service)));
    if (filters.get("node") != null) {
      filters.put("node", nodeUtil.resolveNodeId(filters.get("node")));
    }
    queryParameterEncoder.jsonEncodeQueryParameter(actualQuery, "filters");
    return manageTask.tasks((String) actualQuery.get("filters"));
  }
}
