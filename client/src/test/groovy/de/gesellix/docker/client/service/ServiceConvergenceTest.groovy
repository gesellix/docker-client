package de.gesellix.docker.client.service

import de.gesellix.docker.remote.api.EngineApiClient
import de.gesellix.docker.remote.api.Node
import de.gesellix.docker.remote.api.NodeState
import de.gesellix.docker.remote.api.NodeStatus
import de.gesellix.docker.remote.api.Service
import de.gesellix.docker.remote.api.ServiceSpec
import de.gesellix.docker.remote.api.ServiceSpecMode
import de.gesellix.docker.remote.api.ServiceSpecModeReplicated
import de.gesellix.docker.remote.api.ServiceSpecModeReplicatedJob
import de.gesellix.docker.remote.api.ServiceSpecUpdateConfig
import de.gesellix.docker.remote.api.ServiceUpdateStatus
import de.gesellix.docker.remote.api.Task
import de.gesellix.docker.remote.api.TaskState
import de.gesellix.docker.remote.api.TaskStatus
import de.gesellix.docker.remote.api.client.NodeApi
import de.gesellix.docker.remote.api.client.ServiceApi
import de.gesellix.docker.remote.api.client.TaskApi
import spock.lang.Specification

import java.time.Duration

import static de.gesellix.docker.remote.api.TaskState.Running
import static de.gesellix.docker.remote.api.TaskState.Starting

class ServiceConvergenceTest extends Specification {

  EngineApiClient client = Mock(EngineApiClient)
  ServiceApi serviceApi = Mock(ServiceApi)
  TaskApi taskApi = Mock(TaskApi)
  NodeApi nodeApi = Mock(NodeApi)

  ServiceConvergence convergence

  def setup() {
    client.serviceApi >> serviceApi
    client.taskApi >> taskApi
    client.nodeApi >> nodeApi
    convergence = new ServiceConvergence(client, Duration.ofMillis(1))
  }

  def "replicated service converges when every replica runs"() {
    expect:
    ServiceConvergence.isConverged(replicated(2), tasks, ["node-1"] as Set) == converged

    where:
    tasks                                                            | converged
    [task(1, Running, Running), task(2, Running, Running)]           | true
    [task(1, Running, Running), task(2, Running, Starting)]          | false
    [task(1, Running, Running)]                                      | false
    [task(1, Running, Running), task(2, TaskState.Shutdown, Running)]          | false
  }

  def "prefers the task with the lowest desired state per slot"() {
    given: "a restart: the old task is still running, the new one starting"
    def old = task(1, TaskState.Shutdown, Running)
    def replacement = task(1, Running, Starting)

    expect:
    ServiceConvergence.tasksBySlot([old, replacement], ["node-1"] as Set) == [1: replacement]
    !ServiceConvergence.isConverged(replicated(1), [old, replacement], ["node-1"] as Set)
  }

  def "ignores tasks on nodes that are down"() {
    expect:
    !ServiceConvergence.isConverged(replicated(1), [task(1, Running, Running, "down-node")], ["node-1"] as Set)
  }

  def "global service converges when the task on every node runs"() {
    given:
    def service = global()

    expect:
    ServiceConvergence.isConverged(service, tasks, ["node-1", "node-2"] as Set) == converged

    where:
    tasks                                                                                   | converged
    [task(0, Running, Running, "node-1"), task(0, Running, Running, "node-2")]              | true
    [task(0, Running, Running, "node-1"), task(0, Running, Starting, "node-2")]             | false
    []                                                                                      | false
  }

  def "job services are not supported"() {
    given:
    def service = new Service()
    service.ID = "job"
    service.spec = new ServiceSpec()
    service.spec.mode = new ServiceSpecMode(null, null, new ServiceSpecModeReplicatedJob(1, 1), null)

    when:
    ServiceConvergence.isConverged(service, [], [] as Set)

    then:
    thrown(ServiceConvergenceException)
  }

  def "monitor period defaults to 5 seconds"() {
    expect:
    ServiceConvergence.monitor(spec) == expected

    where:
    spec                                                          | expected
    null                                                          | Duration.ofSeconds(5)
    new ServiceSpec()                                             | Duration.ofSeconds(5)
    specWithMonitor(0)                                            | Duration.ofSeconds(5)
    specWithMonitor(Duration.ofSeconds(3).toNanos())              | Duration.ofSeconds(3)
  }

  def "await returns after the tasks stayed running for the monitor period"() {
    given:
    def service = replicated(1, Duration.ofMillis(20))
    nodeApi.nodeList(null) >> [node("node-1")]
    serviceApi.serviceInspect("svc", false) >> service

    when:
    def result = convergence.await("svc", Duration.ofSeconds(5))

    then:
    result == service
    (2.._) * taskApi.taskList({ it.contains('"_up-to-date"') && it.contains('"svc-id"') }) >> [task(1, Running, Running)]
  }

  def "await fails when the update was paused"() {
    given:
    def service = replicated(1)
    service.updateStatus = new ServiceUpdateStatus(ServiceUpdateStatus.State.Paused, null, null, "update paused due to failure")
    serviceApi.serviceInspect("svc", false) >> service

    when:
    convergence.await("svc", Duration.ofSeconds(5))

    then:
    def e = thrown(ServiceConvergenceException)
    e.message == "Service update paused: update paused due to failure"
    e.service == service
  }

  def "await fails when the rollback was paused"() {
    given:
    def service = replicated(1)
    service.updateStatus = new ServiceUpdateStatus(ServiceUpdateStatus.State.RollbackPaused, null, null, "rollback paused")
    serviceApi.serviceInspect("svc", false) >> service

    when:
    convergence.await("svc", Duration.ofSeconds(5))

    then:
    def e = thrown(ServiceConvergenceException)
    e.message == "Service rollback paused: rollback paused"
  }

  def "await fails when the service doesn't converge in time"() {
    given:
    serviceApi.serviceInspect("svc", false) >> replicated(1)
    nodeApi.nodeList(null) >> [node("node-1")]
    taskApi.taskList(_) >> [task(1, Running, Starting)]

    when:
    convergence.await("svc", Duration.ofMillis(50))

    then:
    def e = thrown(ServiceConvergenceException)
    e.message == "Service svc didn't converge within PT0.05S"
  }

  def "await converges after a rollback, which the returned service reports"() {
    given:
    def service = replicated(1, Duration.ofMillis(20))
    service.updateStatus = new ServiceUpdateStatus(ServiceUpdateStatus.State.RollbackCompleted, null, null, "rollback completed")
    serviceApi.serviceInspect("svc", false) >> service
    nodeApi.nodeList(null) >> [node("node-1")]
    taskApi.taskList(_) >> [task(1, Running, Running)]

    when:
    def result = convergence.await("svc", Duration.ofSeconds(5))

    then:
    result.updateStatus.state == ServiceUpdateStatus.State.RollbackCompleted
  }

  def "await waits until the swarm reports the rollback as completed"() {
    given: "the rolled back tasks run, but the swarm's rollback monitor hasn't finished yet"
    def rollingBack = replicated(1, Duration.ofMillis(1))
    rollingBack.updateStatus = new ServiceUpdateStatus(ServiceUpdateStatus.State.RollbackStarted, null, null, "rolling back")
    def rolledBack = replicated(1, Duration.ofMillis(1))
    rolledBack.updateStatus = new ServiceUpdateStatus(ServiceUpdateStatus.State.RollbackCompleted, null, null, "rollback completed")
    serviceApi.serviceInspect("svc", false) >>> [rollingBack, rollingBack, rollingBack, rollingBack, rolledBack]
    nodeApi.nodeList(null) >> [node("node-1")]
    taskApi.taskList(_) >> [task(1, Running, Running)]

    when:
    def result = convergence.await("svc", Duration.ofSeconds(5))

    then:
    result.updateStatus.state == ServiceUpdateStatus.State.RollbackCompleted
  }

  def "await times out while an update is still in progress"() {
    given:
    def updating = replicated(1, Duration.ofMillis(1))
    updating.updateStatus = new ServiceUpdateStatus(ServiceUpdateStatus.State.Updating, null, null, "updating")
    serviceApi.serviceInspect("svc", false) >> updating
    nodeApi.nodeList(null) >> [node("node-1")]
    taskApi.taskList(_) >> [task(1, Running, Running)]

    when:
    convergence.await("svc", Duration.ofMillis(50))

    then:
    thrown(ServiceConvergenceException)
  }

  def "await counts only nodes that aren't down"() {
    given:
    def service = replicated(1, Duration.ofMillis(20))
    serviceApi.serviceInspect("svc", false) >> service
    nodeApi.nodeList(null) >> [node("node-1", NodeState.Down)]
    taskApi.taskList(_) >> [task(1, Running, Running, "node-1")]

    when:
    convergence.await("svc", Duration.ofMillis(100))

    then:
    thrown(ServiceConvergenceException)
  }

  static Service replicated(long replicas, Duration monitor = null) {
    def service = new Service()
    service.ID = "svc-id"
    service.spec = monitor == null ? new ServiceSpec() : specWithMonitor(monitor.toNanos())
    service.spec.mode = new ServiceSpecMode(new ServiceSpecModeReplicated(replicas), null, null, null)
    return service
  }

  static Service global() {
    def service = new Service()
    service.ID = "svc-id"
    service.spec = new ServiceSpec()
    service.spec.mode = new ServiceSpecMode(null, [:], null, null)
    return service
  }

  static ServiceSpec specWithMonitor(long monitorNanos) {
    def spec = new ServiceSpec()
    spec.updateConfig = new ServiceSpecUpdateConfig(null, null, null, monitorNanos, null, null)
    return spec
  }

  static Task task(int slot, TaskState desired, TaskState observed, String nodeId = "node-1") {
    def task = new Task()
    task.slot = slot
    task.nodeID = nodeId
    task.desiredState = desired
    task.status = new TaskStatus()
    task.status.state = observed
    return task
  }

  static Node node(String id, NodeState state = NodeState.Ready) {
    def node = new Node()
    node.ID = id
    node.status = new NodeStatus(state, null, null)
    return node
  }
}
