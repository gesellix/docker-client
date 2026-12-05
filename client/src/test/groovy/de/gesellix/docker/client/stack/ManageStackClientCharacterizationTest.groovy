package de.gesellix.docker.client.stack

import de.gesellix.docker.client.EngineResponseContent
import de.gesellix.docker.client.authentication.ManageAuthentication
import de.gesellix.docker.client.config.ManageConfig
import de.gesellix.docker.client.network.ManageNetwork
import de.gesellix.docker.client.node.ManageNode
import de.gesellix.docker.client.secret.ManageSecret
import de.gesellix.docker.client.service.ManageService
import de.gesellix.docker.client.system.ManageSystem
import de.gesellix.docker.client.tasks.ManageTask
import de.gesellix.docker.remote.api.Node
import de.gesellix.docker.remote.api.NodeState
import de.gesellix.docker.remote.api.NodeStatus
import de.gesellix.docker.remote.api.ObjectVersion
import de.gesellix.docker.remote.api.Service
import de.gesellix.docker.remote.api.ServiceCreateResponse
import de.gesellix.docker.remote.api.ServiceSpec
import de.gesellix.docker.remote.api.ServiceSpecMode
import de.gesellix.docker.remote.api.ServiceSpecModeReplicated
import de.gesellix.docker.remote.api.ServiceUpdateResponse
import de.gesellix.docker.remote.api.SwarmInfo
import de.gesellix.docker.remote.api.SystemInfo
import de.gesellix.docker.remote.api.Task
import de.gesellix.docker.remote.api.TaskSpec
import de.gesellix.docker.remote.api.TaskSpecContainerSpec
import de.gesellix.docker.remote.api.TaskState
import de.gesellix.docker.remote.api.TaskStatus
import spock.lang.Specification

import static de.gesellix.docker.client.stack.ManageStack.LabelNamespace

class ManageStackClientCharacterizationTest extends Specification {

  ManageService manageService = Mock(ManageService)
  ManageTask manageTask = Mock(ManageTask)
  ManageNode manageNode = Mock(ManageNode)
  ManageNetwork manageNetwork = Mock(ManageNetwork)
  ManageSecret manageSecret = Mock(ManageSecret)
  ManageConfig manageConfig = Mock(ManageConfig)
  ManageSystem manageSystem = Mock(ManageSystem)
  ManageAuthentication manageAuthentication = Mock(ManageAuthentication)

  ManageStackClient service = new ManageStackClient(
      manageService, manageTask, manageNode, manageNetwork,
      manageSecret, manageConfig, manageSystem, manageAuthentication)

  static Service service(String id, String name) {
    return new Service().tap {
      it.ID = id
      it.version = new ObjectVersion(1)
      it.spec = new ServiceSpec().tap { it.name = name; it.labels = [(LabelNamespace): "ns"] }
    }
  }

  def "stackDeploy prunes services which are not part of the config"() {
    given:
    manageSystem.info() >> new EngineResponseContent<SystemInfo>(new SystemInfo().tap { swarm = new SwarmInfo().tap { controlAvailable = true } })
    manageNetwork.networks(_) >> new EngineResponseContent([])
    manageService.services(_) >> new EngineResponseContent<List<Service>>([service("id-keep", "ns_keep"), service("id-old", "ns_old")])
    manageService.updateService(*_) >> new EngineResponseContent(new ServiceUpdateResponse([]))
    def config = new DeployStackConfig()
    config.services = [keep: new ServiceSpec().tap { taskTemplate = new TaskSpec().tap { containerSpec = new TaskSpecContainerSpec().tap { image = "img" } } }]

    when:
    service.stackDeploy("ns", config, new DeployStackOptions(pruneServices: true))

    then:
    1 * manageService.rmService("id-old")
    0 * manageService.rmService("id-keep")
  }

  def "stackDeploy fails on a non-manager node"() {
    given:
    manageSystem.info() >> new EngineResponseContent<SystemInfo>(new SystemInfo().tap { swarm = new SwarmInfo().tap { controlAvailable = false } })

    when:
    service.stackDeploy("ns", new DeployStackConfig(), new DeployStackOptions())

    then:
    def e = thrown(IllegalStateException)
    e.message.startsWith("This node is not a swarm manager.")
  }

  def "stackDeploy sends registry auth when requested"() {
    given:
    manageSystem.info() >> new EngineResponseContent<SystemInfo>(new SystemInfo().tap { swarm = new SwarmInfo().tap { controlAvailable = true } })
    manageNetwork.networks(_) >> new EngineResponseContent([])
    manageService.services(_) >> new EngineResponseContent<List<Service>>([])
    def config = new DeployStackConfig()
    config.services = [web: new ServiceSpec().tap { taskTemplate = new TaskSpec().tap { containerSpec = new TaskSpecContainerSpec().tap { image = "quay.io/img" } } }]

    when:
    service.stackDeploy("ns", config, new DeployStackOptions(sendRegistryAuth: true))

    then:
    1 * manageAuthentication.retrieveEncodedAuthTokenForImage("quay.io/img") >> "token"
    1 * manageService.createService({ it.name == "ns_web" && it.labels == [(LabelNamespace): "ns"] }, "token") >> new EngineResponseContent(new ServiceCreateResponse())
  }

  def "getInfoByServiceId summarizes running tasks (pins current behaviour: global services are skipped)"() {
    given:
    def replicated = new Service().tap {
      ID = "s1"
      spec = new ServiceSpec().tap { mode = new ServiceSpecMode(new ServiceSpecModeReplicated(3), null, null, null) }
    }
    def global = new Service().tap {
      ID = "s2"
      spec = new ServiceSpec().tap { mode = new ServiceSpecMode(null, [:], null, null) }
    }
    def task = { String serviceId, String nodeId, TaskState state ->
      new Task().tap {
        serviceID = serviceId
        it.nodeID = nodeId
        desiredState = TaskState.Running
        status = new TaskStatus().tap { it.state = state }
      }
    }
    manageNode.nodes() >> new EngineResponseContent<List<Node>>([
        new Node().tap { ID = "n1"; status = new NodeStatus(NodeState.Ready, null, null) },
        new Node().tap { ID = "n2"; status = new NodeStatus(NodeState.Down, null, null) },
    ])
    manageTask.tasks([filters: [service: [s1: true, s2: true]]]) >> new EngineResponseContent<List<Task>>([
        task("s1", "n1", TaskState.Running),
        task("s1", "n1", TaskState.Running),
        task("s1", "n2", TaskState.Running),
        task("s2", "n1", TaskState.Running),
        task("s2", "n1", TaskState.Pending),
    ])

    when:
    def info = service.getInfoByServiceId(new EngineResponseContent<List<Service>>([replicated, global]))

    then:
    info.s1.toString() == "replicated, 2/3"
    // Groovy truthiness: the empty map of a global mode is false, so global services get no entry.
    // The branch for global services (which would also render a stray '}') is unreachable.
    !info.containsKey("s2")
  }
}
