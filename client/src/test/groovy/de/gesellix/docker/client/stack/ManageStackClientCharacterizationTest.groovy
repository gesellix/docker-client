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
import de.gesellix.docker.client.stack.types.StackConfig
import de.gesellix.docker.client.stack.types.StackSecret
import de.gesellix.docker.remote.api.Config
import de.gesellix.docker.remote.api.ConfigSpec
import de.gesellix.docker.remote.api.IDResponse
import de.gesellix.docker.remote.api.NetworkCreateRequest
import de.gesellix.docker.remote.api.NetworkSummary
import de.gesellix.docker.remote.api.Secret
import de.gesellix.docker.remote.api.SecretSpec
import de.gesellix.docker.remote.api.ServiceCreateRequest
import de.gesellix.docker.remote.api.ServiceUpdateRequest
import de.gesellix.docker.remote.api.TaskSpecContainerSpecConfigsInner
import de.gesellix.docker.remote.api.TaskSpecContainerSpecConfigsInnerFile
import de.gesellix.docker.remote.api.TaskSpecContainerSpecSecretsInner
import de.gesellix.docker.remote.api.TaskSpecContainerSpecSecretsInnerFile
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

  static EngineResponseContent<SystemInfo> managerInfo() {
    return new EngineResponseContent<SystemInfo>(new SystemInfo().tap { swarm = new SwarmInfo().tap { controlAvailable = true } })
  }

  def "null API results: iterations are skipped"() {
    given:
    manageService.services(_) >> new EngineResponseContent<List<Service>>(null)
    manageNetwork.networks(_) >> new EngineResponseContent<List<NetworkSummary>>(null)
    manageSecret.secrets(_) >> new EngineResponseContent<List<Secret>>(null)
    manageConfig.configs(_) >> new EngineResponseContent<List<Config>>(null)

    when:
    def stacks = service.lsStacks()
    service.createNetworks("ns", [:])
    service.createNetworks("ns", null)
    service.createOrUpdateServices("ns", [:], false)
    service.createOrUpdateServices("ns", null, false)
    service.stackRm("ns")

    then:
    stacks.isEmpty()
    0 * manageService.rmService(_)
    0 * manageNetwork.rmNetwork(_)
  }

  def "null API results or null maps: some paths fail with a NullPointerException (current behaviour)"() {
    given:
    manageService.services(_) >> new EngineResponseContent<List<Service>>(null)
    manageSecret.secrets(_) >> new EngineResponseContent<List<Secret>>(null)
    manageNode.nodes() >> new EngineResponseContent<List<Node>>(null)

    when:
    call(service)

    then:
    thrown(NullPointerException)

    where:
    call << [
        { ManageStackClient c -> c.createSecrets("ns", null) },
        { ManageStackClient c -> c.createConfigs("ns", null) },
        { ManageStackClient c -> c.createSecrets("ns", [s: new StackSecret(name: "s", data: "x".bytes)]) },
        { ManageStackClient c -> c.pruneServices("ns", ["a"]) },
        { ManageStackClient c -> c.getInfoByServiceId(new EngineResponseContent<List<Service>>([])) },
    ]
  }

  def "checkDaemonIsSwarmManager fails without info"() {
    given:
    manageSystem.info() >> response

    when:
    service.checkDaemonIsSwarmManager()

    then:
    thrown(IllegalStateException)

    where:
    response << [
        null,
        new EngineResponseContent<SystemInfo>(null),
        new EngineResponseContent<SystemInfo>(new SystemInfo()),
        new EngineResponseContent<SystemInfo>(new SystemInfo().tap { swarm = new SwarmInfo() }),
    ]
  }

  def "stackPs and stackServices modify a non-empty filter map of the caller (current behaviour)"() {
    given:
    String namespaceFilter = "${LabelNamespace}=ns"
    Map withLabel = [label: [foo: true]]
    Map withoutLabel = [name: ["x"]]
    Map empty = [:]

    when:
    service.stackPs("ns", withLabel)
    service.stackServices("ns", withoutLabel)
    service.stackPs("ns", empty)

    then:
    1 * manageTask.tasks([filters: [label: [foo: true, (namespaceFilter): true]]])
    1 * manageService.services([filters: [name: ["x"], label: [(namespaceFilter): true]]])
    1 * manageTask.tasks([filters: [label: [(namespaceFilter): true]]])
    withLabel == [label: [foo: true, (namespaceFilter): true]]
    withoutLabel == [name: ["x"], label: [(namespaceFilter): true]]
    empty == [:]
  }

  def "stackPs fails for a label filter which is not a Map"() {
    when:
    service.stackPs("ns", [label: label])

    then:
    thrown(Exception)

    where:
    label << [["x"], "x"]
  }

  def "createNetworks creates missing networks by their own name and adds the namespace label"() {
    given:
    def existing = new NetworkCreateRequest("ns_existing", null, null, null, null, null, null, null, null, null, null, null, null)
    def withoutLabels = new NetworkCreateRequest("ns_a", null, null, null, null, null, null, null, null, null, null, null, null)
    Map<String, String> emptyLabels = [:]
    def withEmptyLabels = new NetworkCreateRequest("ns_b", null, null, null, null, null, null, null, null, null, null, null, emptyLabels)
    Map<String, String> labels = [foo: "bar"]
    def withLabels = new NetworkCreateRequest("ns_c", null, null, null, null, null, null, null, null, null, null, null, labels)
    manageNetwork.networks([filters: [label: [("${LabelNamespace}=ns" as String): true]]]) >> new EngineResponseContent<List<NetworkSummary>>([
        new NetworkSummary().tap { name = "ns_existing" }])

    when:
    service.createNetworks("ns", [existing: existing, "key-is-ignored": withoutLabels, b: withEmptyLabels, c: withLabels])

    then:
    0 * manageNetwork.createNetwork(existing)
    1 * manageNetwork.createNetwork(withoutLabels)
    1 * manageNetwork.createNetwork(withEmptyLabels)
    1 * manageNetwork.createNetwork(withLabels)
    existing.labels == null
    withoutLabels.labels == [(LabelNamespace): "ns"]
    withEmptyLabels.labels == [(LabelNamespace): "ns"]
    // an empty labels map is replaced, a non-empty one is modified
    emptyLabels == [:]
    labels == [foo: "bar", (LabelNamespace): "ns"]
  }

  def "createSecrets updates a known secret and fails for ambiguous names"() {
    given:
    def secret = new StackSecret(name: "s", data: "data".bytes)
    manageSecret.secrets([filters: [name: ["s"]]]) >> new EngineResponseContent<List<Secret>>([
        new Secret().tap { ID = "secret-id"; version = new ObjectVersion(7) }])
    manageSecret.secrets([filters: [name: ["dup"]]]) >> new EngineResponseContent<List<Secret>>([new Secret(), new Secret()])

    when:
    def ids = service.createSecrets("ns", [key: secret])

    then:
    1 * manageSecret.updateSecret("secret-id", 7L, new SecretSpec("s", [(LabelNamespace): "ns"], "data", null, null))
    0 * manageSecret.createSecret(*_)
    ids == [s: "secret-id"]

    when:
    service.createSecrets("ns", [key: new StackSecret(name: "dup", data: "x".bytes)])

    then:
    def e = thrown(IllegalStateException)
    e.message == "ambiguous secret name 'dup'"
  }

  def "createConfigs updates a known config and fails for ambiguous names"() {
    given:
    def config = new StackConfig(name: "c", data: "data".bytes, labels: [foo: "bar"])
    manageConfig.configs([filters: [name: ["c"]]]) >> new EngineResponseContent<List<Config>>([
        new Config().tap { ID = "config-id"; version = new ObjectVersion(3) }])
    manageConfig.configs([filters: [name: ["dup"]]]) >> new EngineResponseContent<List<Config>>([new Config(), new Config()])

    when:
    def ids = service.createConfigs("ns", [key: config])

    then:
    1 * manageConfig.updateConfig("config-id", 3L, new ConfigSpec("c", [foo: "bar", (LabelNamespace): "ns"], "data", null))
    0 * manageConfig.createConfig(*_)
    ids == [c: "config-id"]

    when:
    service.createConfigs("ns", [key: new StackConfig(name: "dup", data: "x".bytes)])

    then:
    def e = thrown(IllegalStateException)
    e.message == "ambiguous config name 'dup'"
  }

  def "stackDeploy replaces secret and config ids in the service specs by name"() {
    given:
    manageSystem.info() >> managerInfo()
    manageNetwork.networks(_) >> new EngineResponseContent<List<NetworkSummary>>([])
    manageService.services(_) >> new EngineResponseContent<List<Service>>([])
    manageSecret.secrets(_) >> new EngineResponseContent<List<Secret>>([])
    manageSecret.createSecret("s1", _, _) >> new EngineResponseContent<IDResponse>(new IDResponse("new-secret-id"))
    manageConfig.configs(_) >> new EngineResponseContent<List<Config>>([])
    manageConfig.createConfig("c1", _, _) >> new EngineResponseContent<IDResponse>(new IDResponse("new-config-id"))
    def secretFile = new TaskSpecContainerSpecSecretsInnerFile("target", "0", "0", 292)
    def configFile = new TaskSpecContainerSpecConfigsInnerFile("cfg", "0", "0", 292)
    def secrets = [
        new TaskSpecContainerSpecSecretsInner(null, "old", "other"),
        new TaskSpecContainerSpecSecretsInner(secretFile, "old", "s1"),
    ]
    def configs = [new TaskSpecContainerSpecConfigsInner(configFile, "rt", "old", "c1")]
    def config = new DeployStackConfig()
    config.secrets = [secret: new StackSecret(name: "s1", data: "x".bytes)]
    config.configs = [config: new StackConfig(name: "c1", data: "y".bytes)]
    config.services = [web: new ServiceSpec().tap {
      taskTemplate = new TaskSpec().tap { containerSpec = new TaskSpecContainerSpec().tap { it.secrets = secrets; it.configs = configs } }
    }]

    when:
    service.stackDeploy("ns", config, new DeployStackOptions())

    then:
    1 * manageService.createService({ ServiceCreateRequest r ->
      r.taskTemplate.containerSpec.secrets == [
          new TaskSpecContainerSpecSecretsInner(null, "old", "other"),
          new TaskSpecContainerSpecSecretsInner(secretFile, "new-secret-id", "s1")] &&
          r.taskTemplate.containerSpec.configs == [new TaskSpecContainerSpecConfigsInner(configFile, "rt", "new-config-id", "c1")]
    }, null)
  }

  def "createOrUpdateServices updates existing services and keeps explicit service names"() {
    given:
    manageService.services(_) >> new EngineResponseContent<List<Service>>([
        new Service().tap { ID = "id-web"; version = new ObjectVersion(5); spec = new ServiceSpec().tap { name = "ns_web" } }])
    def web = new ServiceSpec().tap { labels = [foo: "bar"]; taskTemplate = new TaskSpec().tap { containerSpec = new TaskSpecContainerSpec().tap { image = "img" } } }
    def custom = new ServiceSpec().tap { name = "custom"; taskTemplate = new TaskSpec().tap { containerSpec = new TaskSpecContainerSpec().tap { image = "img2" } } }
    def emptyName = new ServiceSpec().tap { name = ""; taskTemplate = new TaskSpec().tap { containerSpec = new TaskSpecContainerSpec().tap { image = "img3" } } }

    when:
    service.createOrUpdateServices("ns", [web: web, other: custom, third: emptyName], withAuth)

    then:
    (withAuth ? 1 : 0) * manageAuthentication.retrieveEncodedAuthTokenForImage("img") >> "token-1"
    (withAuth ? 1 : 0) * manageAuthentication.retrieveEncodedAuthTokenForImage("img2") >> "token-2"
    (withAuth ? 1 : 0) * manageAuthentication.retrieveEncodedAuthTokenForImage("img3") >> "token-3"
    1 * manageService.updateService("id-web", 5, { ServiceUpdateRequest r ->
      r.name == "ns_web" && r.labels == [foo: "bar", (LabelNamespace): "ns"] && r.taskTemplate.is(web.taskTemplate)
    }, null, withAuth ? "token-1" : null) >> new EngineResponseContent<ServiceUpdateResponse>(new ServiceUpdateResponse(warnings))
    1 * manageService.createService({ ServiceCreateRequest r -> r.name == "custom" && r.labels == [(LabelNamespace): "ns"] }, withAuth ? "token-2" : null)
    1 * manageService.createService({ ServiceCreateRequest r -> r.name == "ns_third" }, withAuth ? "token-3" : null)
    web.name == "ns_web"

    where:
    withAuth | warnings
    false    | null
    true     | ["a warning"]
  }

  def "getInfoByServiceId counts zero running tasks and skips services without replicas"() {
    given:
    manageNode.nodes() >> new EngineResponseContent<List<Node>>([])
    manageTask.tasks(_) >> new EngineResponseContent<List<Task>>([])
    def none = new Service().tap { ID = "s1"; spec = new ServiceSpec().tap { mode = new ServiceSpecMode(new ServiceSpecModeReplicated(2), null, null, null) } }
    def zero = new Service().tap { ID = "s2"; spec = new ServiceSpec().tap { mode = new ServiceSpecMode(new ServiceSpecModeReplicated(0), null, null, null) } }

    when:
    def info = service.getInfoByServiceId(new EngineResponseContent<List<Service>>([none, zero]))

    then:
    info.keySet() as List == ["s1"]
    info.s1.mode == "replicated"
    info.s1.replicas == "0/2"
  }

  def "getInfoByServiceId renders a non-empty global mode with a stray brace (current behaviour)"() {
    given:
    manageNode.nodes() >> new EngineResponseContent<List<Node>>([new Node().tap { ID = "n1"; status = new NodeStatus(NodeState.Ready, null, null) }])
    manageTask.tasks([filters: [service: [g: true]]]) >> new EngineResponseContent<List<Task>>([
        new Task().tap { serviceID = "g"; nodeID = "n1"; desiredState = TaskState.Running; status = new TaskStatus().tap { state = TaskState.Running } },
        new Task().tap { serviceID = "g"; nodeID = "n1"; desiredState = TaskState.Running; status = new TaskStatus().tap { state = TaskState.Pending } },
        new Task().tap { serviceID = "g"; nodeID = "n1"; desiredState = TaskState.Shutdown; status = new TaskStatus().tap { state = TaskState.Shutdown } },
    ])
    def global = new Service().tap { ID = "g"; spec = new ServiceSpec().tap { mode = new ServiceSpecMode(null, [any: "thing"], null, null) } }

    when:
    def info = service.getInfoByServiceId(new EngineResponseContent<List<Service>>([global]))

    then:
    info.g.toString() == "global, 1}/2"
  }

  def "lsStacks counts services per stack in order of appearance"() {
    given:
    manageService.services([filters: [label: [(LabelNamespace): true]]]) >> new EngineResponseContent<List<Service>>([
        service("1", "b_x"), service("2", "a_x"),
        new Service().tap { ID = "3"; spec = new ServiceSpec().tap { labels = [(LabelNamespace): "b"] } }])

    when:
    def stacks = service.lsStacks()

    then:
    stacks as List == [new Stack(name: "ns", services: 2), new Stack(name: "b", services: 1)]
  }
}
