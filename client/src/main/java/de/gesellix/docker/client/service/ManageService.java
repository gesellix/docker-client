package de.gesellix.docker.client.service;

import de.gesellix.docker.client.EngineResponseContent;
import de.gesellix.docker.remote.api.Service;
import de.gesellix.docker.remote.api.ServiceCreateRequest;
import de.gesellix.docker.remote.api.ServiceCreateResponse;
import de.gesellix.docker.remote.api.ServiceUpdateRequest;
import de.gesellix.docker.remote.api.ServiceUpdateResponse;
import de.gesellix.docker.remote.api.Task;

import java.time.Duration;
import java.util.List;
import java.util.Map;

public interface ManageService {

  EngineResponseContent<ServiceCreateResponse> createService(ServiceCreateRequest serviceSpec);

  EngineResponseContent<ServiceCreateResponse> createService(ServiceCreateRequest serviceSpec, String encodedRegistryAuth);

  EngineResponseContent<Service> inspectService(String name);

  /**
   * Waits until the service has converged, like {@code docker service create} or {@code docker service update}
   * without {@code --detach}: all its up-to-date tasks are running and stay running for the update monitor
   * period ({@code UpdateConfig.Monitor}, 5 seconds by default).
   * <p>
   * Supports replicated and global services. A rollback is not a failure: check the {@code UpdateStatus}
   * of the returned service.
   *
   * @param name    the service's id or name
   * @param timeout how long to wait at most
   * @return the service, as inspected after it converged
   * @throws ServiceConvergenceException when the update or its rollback was paused, the service mode isn't
   *                                     supported, or the service didn't converge before the timeout
   */
  Service awaitServiceConverged(String name, Duration timeout);

  EngineResponseContent<List<Service>> services(Map<String, Object> query);

  EngineResponseContent<List<Service>> services();

  EngineResponseContent<List<Service>> services(String filters);

  EngineResponseContent<List<Service>> services(String filters, Boolean status);

  EngineResponseContent<List<Task>> tasksOfService(String service);

  EngineResponseContent<List<Task>> tasksOfService(String service, Map<String, Object> query);

  void rmService(String name);

  EngineResponseContent<ServiceUpdateResponse> scaleService(String name, int replicas);

  EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, String rollback);

  EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, String rollback, String registryAuthFrom);

  EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, String rollback, String registryAuthFrom, String encodedRegistryAuth);

  EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, ServiceUpdateRequest serviceSpec);

  EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, ServiceUpdateRequest serviceSpec, String registryAuthFrom);

  EngineResponseContent<ServiceUpdateResponse> updateService(String name, int version, ServiceUpdateRequest serviceSpec, String registryAuthFrom, String encodedRegistryAuth);
}
