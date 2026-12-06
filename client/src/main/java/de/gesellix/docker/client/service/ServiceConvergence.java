package de.gesellix.docker.client.service;

import com.squareup.moshi.Moshi;
import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.Node;
import de.gesellix.docker.remote.api.NodeState;
import de.gesellix.docker.remote.api.Service;
import de.gesellix.docker.remote.api.ServiceSpec;
import de.gesellix.docker.remote.api.ServiceSpecMode;
import de.gesellix.docker.remote.api.ServiceUpdateStatus;
import de.gesellix.docker.remote.api.Task;
import de.gesellix.docker.remote.api.TaskState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static java.util.Collections.singletonMap;

/**
 * Waits until a service has converged, like {@code docker service create} and
 * {@code docker service update} do without {@code --detach}.
 * <p>
 * A service has converged when all its up-to-date tasks are running: one per replica for
 * replicated services, one per eligible node for global services. After converging, the tasks
 * must stay running for the update monitor period ({@code UpdateConfig.Monitor}, 5 seconds by
 * default). A rollback is not a failure: the service converges to its previous spec, and the
 * returned service reports the rollback in its {@code UpdateStatus}.
 * <p>
 * Follows the Docker CLI, see
 * <a href="https://github.com/docker/cli/blob/master/cli/command/service/progress/progress.go">progress.go</a>.
 */
class ServiceConvergence {

  private static final Logger log = LoggerFactory.getLogger(ServiceConvergence.class);

  static final Duration DEFAULT_MONITOR = Duration.ofSeconds(5);
  static final Duration DEFAULT_POLL_INTERVAL = Duration.ofMillis(200);

  // Orders the task states like the Docker CLI does. States missing here (e.g. "remove", "orphaned")
  // are ignored.
  private static final Map<TaskState, Integer> numberedStates = new EnumMap<>(TaskState.class);

  static {
    TaskState[] states = {
        TaskState.New, TaskState.Allocated, TaskState.Pending, TaskState.Assigned, TaskState.Accepted,
        TaskState.Preparing, TaskState.Ready, TaskState.Starting, TaskState.Running,
        TaskState.Complete, TaskState.Shutdown, TaskState.Failed, TaskState.Rejected};
    for (int i = 0; i < states.length; i++) {
      numberedStates.put(states[i], i + 1);
    }
  }

  private final EngineApiClient client;
  private final Duration pollInterval;

  ServiceConvergence(EngineApiClient client) {
    this(client, DEFAULT_POLL_INTERVAL);
  }

  ServiceConvergence(EngineApiClient client, Duration pollInterval) {
    this.client = client;
    this.pollInterval = pollInterval;
  }

  /**
   * @param service the service's id or name
   * @param timeout how long to wait at most
   * @return the service, as inspected after it converged and the swarm reported a running update or rollback as done
   * @throws ServiceConvergenceException when the update or the rollback was paused, the service mode isn't
   *                                     supported, or the service didn't converge before the timeout
   */
  Service await(String service, Duration timeout) {
    long deadline = System.nanoTime() + timeout.toNanos();
    Long convergedAt = null;
    boolean converged = false;

    while (true) {
      Service inspected = client.getServiceApi().serviceInspect(service, false);
      Duration monitor = monitor(inspected.getSpec());

      // The swarm reports an update or rollback as done only after its own monitor period,
      // which may be longer than ours (e.g. RollbackConfig.Monitor): wait for it, so that
      // the returned service shows the final state.
      boolean inProgress = false;
      ServiceUpdateStatus updateStatus = inspected.getUpdateStatus();
      if (updateStatus != null && updateStatus.getState() != null) {
        switch (updateStatus.getState()) {
          case Updating:
          case RollbackStarted:
            inProgress = true;
            break;
          case Completed:
            // like the Docker CLI: the swarm reports the update as done
            if (!converged) {
              return inspected;
            }
            break;
          case Paused:
            throw new ServiceConvergenceException("Service update paused: " + updateStatus.getMessage(), inspected);
          case RollbackPaused:
            throw new ServiceConvergenceException("Service rollback paused: " + updateStatus.getMessage(), inspected);
          default:
            break;
        }
      }

      if (converged && !inProgress && System.nanoTime() - convergedAt >= monitor.toNanos()) {
        log.info("Service {} converged", service);
        return inspected;
      }

      converged = isConverged(inspected, upToDateTasks(inspected.getID()), activeNodes());
      if (converged) {
        if (convergedAt == null) {
          convergedAt = System.nanoTime();
          log.debug("Service {}: tasks are running, verifying that they are stable for {}", service, monitor);
        }
      }
      else {
        if (convergedAt != null) {
          log.debug("Service {}: detected task failure", service);
        }
        convergedAt = null;
      }

      if (System.nanoTime() >= deadline) {
        throw new ServiceConvergenceException("Service " + service + " didn't converge within " + timeout, inspected);
      }
      sleep();
    }
  }

  static Duration monitor(ServiceSpec spec) {
    if (spec != null && spec.getUpdateConfig() != null) {
      Long monitor = spec.getUpdateConfig().getMonitor();
      if (monitor != null && monitor != 0) {
        return Duration.ofNanos(monitor);
      }
    }
    return DEFAULT_MONITOR;
  }

  static boolean isConverged(Service service, List<Task> tasks, Set<String> activeNodes) {
    ServiceSpecMode mode = service.getSpec() == null ? null : service.getSpec().getMode();
    if (mode == null) {
      throw new ServiceConvergenceException("Service " + service.getID() + " has no mode", service);
    }
    if (mode.getReplicated() != null && mode.getReplicated().getReplicas() != null) {
      long replicas = mode.getReplicated().getReplicas();
      long running = tasksBySlot(tasks, activeNodes).values().stream()
          .filter(ServiceConvergence::isRunning)
          .count();
      return running == replicas;
    }
    if (mode.getGlobal() != null) {
      // The orchestrator creates the tasks for all eligible nodes at the same time,
      // so the up-to-date tasks tell how many nodes there are.
      Map<String, Task> tasksByNode = tasksByNode(tasks);
      if (tasksByNode.isEmpty()) {
        return false;
      }
      long running = tasksByNode.values().stream()
          .filter(t -> activeNodes.contains(t.getNodeID()))
          .filter(ServiceConvergence::isRunning)
          .count();
      return running == tasksByNode.size();
    }
    throw new ServiceConvergenceException("Waiting for job services (" + service.getID() + ") isn't supported", service);
  }

  private static boolean isRunning(Task task) {
    return !isTerminal(task.getDesiredState()) && task.getStatus().getState() == TaskState.Running;
  }

  private static boolean isTerminal(TaskState state) {
    return number(state) > number(TaskState.Running);
  }

  private static int number(TaskState state) {
    return state == null ? 0 : numberedStates.getOrDefault(state, 0);
  }

  // If there are multiple tasks with the same slot, prefer the one with the lowest desired state,
  // then the one with the lowest observed state (e.g. while restarting, or with "start-first" updates).
  static Map<Integer, Task> tasksBySlot(List<Task> tasks, Set<String> activeNodes) {
    Map<Integer, Task> bySlot = new HashMap<>();
    for (Task task : tasks) {
      if (!hasKnownStates(task)) {
        continue;
      }
      if (task.getNodeID() != null && !task.getNodeID().isEmpty() && !activeNodes.contains(task.getNodeID())) {
        continue;
      }
      Task existing = bySlot.get(task.getSlot());
      if (existing == null || isPreferred(task, existing)) {
        bySlot.put(task.getSlot(), task);
      }
    }
    return bySlot;
  }

  static Map<String, Task> tasksByNode(List<Task> tasks) {
    Map<String, Task> byNode = new HashMap<>();
    for (Task task : tasks) {
      if (!hasKnownStates(task)) {
        continue;
      }
      Task existing = byNode.get(task.getNodeID());
      if (existing == null || isPreferred(task, existing)) {
        byNode.put(task.getNodeID(), task);
      }
    }
    return byNode;
  }

  private static boolean hasKnownStates(Task task) {
    return number(task.getDesiredState()) != 0
           && task.getStatus() != null
           && number(task.getStatus().getState()) != 0;
  }

  private static boolean isPreferred(Task candidate, Task existing) {
    int existingDesired = number(existing.getDesiredState());
    int candidateDesired = number(candidate.getDesiredState());
    if (existingDesired != candidateDesired) {
      return candidateDesired < existingDesired;
    }
    return number(candidate.getStatus().getState()) < number(existing.getStatus().getState());
  }

  private List<Task> upToDateTasks(String serviceId) {
    Map<String, Map<String, Boolean>> filters = new HashMap<>();
    filters.put("service", singletonMap(serviceId, true));
    // undocumented filter, used by the Docker CLI: only tasks of the current service spec
    filters.put("_up-to-date", singletonMap("true", true));
    return client.getTaskApi().taskList(new Moshi.Builder().build().adapter(Map.class).toJson(filters));
  }

  private Set<String> activeNodes() {
    Set<String> active = new HashSet<>();
    for (Node node : client.getNodeApi().nodeList(null)) {
      if (node.getStatus() == null || node.getStatus().getState() != NodeState.Down) {
        active.add(node.getID());
      }
    }
    return active;
  }

  private void sleep() {
    try {
      Thread.sleep(pollInterval.toMillis());
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ServiceConvergenceException("Interrupted while waiting for the service to converge", null);
    }
  }
}
