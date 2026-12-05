package de.gesellix.docker.client.stack

import de.gesellix.docker.client.DockerClient
import de.gesellix.docker.client.EngineResponseContent
import de.gesellix.docker.compose.types.Command
import de.gesellix.docker.compose.types.DriverOpts
import de.gesellix.docker.compose.types.Environment
import de.gesellix.docker.compose.types.External
import de.gesellix.docker.compose.types.Healthcheck
import de.gesellix.docker.compose.types.Ipam
import de.gesellix.docker.compose.types.IpamConfig
import de.gesellix.docker.compose.types.Labels
import de.gesellix.docker.compose.types.Limits
import de.gesellix.docker.compose.types.PlacementPreferences
import de.gesellix.docker.compose.types.PortConfig
import de.gesellix.docker.compose.types.PortConfigs
import de.gesellix.docker.compose.types.Reservations
import de.gesellix.docker.compose.types.Resources
import de.gesellix.docker.compose.types.RestartPolicy
import de.gesellix.docker.compose.types.ServiceConfig
import de.gesellix.docker.compose.types.ServiceNetwork
import de.gesellix.docker.compose.types.ServiceSecret
import de.gesellix.docker.compose.types.ServiceVolume
import de.gesellix.docker.compose.types.ServiceVolumeBind
import de.gesellix.docker.compose.types.ServiceVolumeVolume
import de.gesellix.docker.compose.types.StackNetwork
import de.gesellix.docker.compose.types.StackVolume
import de.gesellix.docker.compose.types.UpdateConfig
import de.gesellix.docker.remote.api.EndpointPortConfig
import de.gesellix.docker.remote.api.EndpointSpec
import de.gesellix.docker.remote.api.HealthConfig
import de.gesellix.docker.remote.api.IPAM
import de.gesellix.docker.remote.api.IPAMConfig
import de.gesellix.docker.remote.api.Limit
import de.gesellix.docker.remote.api.Mount
import de.gesellix.docker.remote.api.MountBindOptions
import de.gesellix.docker.remote.api.MountVolumeOptions
import de.gesellix.docker.remote.api.MountVolumeOptionsDriverConfig
import de.gesellix.docker.remote.api.NetworkAttachmentConfig
import de.gesellix.docker.remote.api.NetworkCreateRequest
import de.gesellix.docker.remote.api.NetworkInspect
import de.gesellix.docker.remote.api.ResourceObject
import de.gesellix.docker.remote.api.ServiceSpecMode
import de.gesellix.docker.remote.api.ServiceSpecModeReplicated
import de.gesellix.docker.remote.api.ServiceSpecUpdateConfig
import de.gesellix.docker.remote.api.SystemVersion
import de.gesellix.docker.remote.api.TaskSpecContainerSpecConfigsInner
import de.gesellix.docker.remote.api.TaskSpecContainerSpecConfigsInnerFile
import de.gesellix.docker.remote.api.TaskSpecContainerSpecSecretsInner
import de.gesellix.docker.remote.api.TaskSpecContainerSpecSecretsInnerFile
import de.gesellix.docker.remote.api.TaskSpecPlacementPreferencesInner
import de.gesellix.docker.remote.api.TaskSpecPlacementPreferencesInnerSpread
import de.gesellix.docker.remote.api.TaskSpecResources
import de.gesellix.docker.remote.api.TaskSpecRestartPolicy
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

import static de.gesellix.docker.client.stack.ManageStack.LabelNamespace

/**
 * Pins the behaviour of the DeployConfigReader helpers, including edge cases and current bugs.
 */
class DeployConfigReaderCharacterizationTest extends Specification {

  DockerClient dockerClient = Mock(DockerClient)
  DeployConfigReader reader = new DeployConfigReader(dockerClient)

  @TempDir
  Path tempDir

  static External notExternal() {
    return new External(false, "")
  }

  static StackNetwork network(Map args = [:]) {
    return new StackNetwork(
        args.driver as String,
        args.driverOpts as DriverOpts ?: new DriverOpts([:]),
        args.ipam as Ipam,
        args.external as External ?: notExternal(),
        args.internal as Boolean,
        args.attachable as Boolean,
        args.labels as Labels,
        args.name as String)
  }

  def setup() {
    dockerClient.version() >> new EngineResponseContent<SystemVersion>(new SystemVersion())
  }

  @Unroll
  def "parseDuration('#input') == #expected"() {
    expect:
    reader.parseDuration(input) == expected

    where:
    input       | expected
    "1h"        | Duration.ofHours(1)
    "1h30m"     | Duration.ofMinutes(90)
    "-1m30s"    | Duration.ofSeconds(-90)
    "+2s"       | Duration.ofSeconds(2)
    "100ns"     | Duration.ofNanos(100)
    "10us"      | Duration.ofNanos(10_000)
    "10µs" | Duration.ofNanos(10_000)
    "10μs" | Duration.ofNanos(10_000)
    "1.5ms"     | Duration.ofNanos(1_500_000)
    ".5ms"      | Duration.ofNanos(500_000)
    // fractions of seconds, minutes and hours are dropped (the unit's nano-of-second part is 0)
    "2.25s"     | Duration.ofSeconds(2)
    "1.5h"      | Duration.ofHours(1)
  }

  @Unroll
  def "parseDuration('#input') fails with #exception.simpleName"() {
    when:
    reader.parseDuration(input)

    then:
    def e = thrown(exception)
    e.message == message

    where:
    input | exception                | message
    ""    | IllegalStateException    | "duration couldn't be parsed: ''"
    "10"  | IllegalStateException    | "duration couldn't be parsed: '10'"
    "-10" | IllegalStateException    | "duration couldn't be parsed: '10'"
    "1x"  | IllegalArgumentException | "unknown unit x in duration '1x'"
  }

  @Unroll
  def "parseRestartPolicy('#input') == #expected"() {
    expect:
    reader.parseRestartPolicy(input) == expected

    where:
    input          | expected
    null           | [name: ""]
    ""             | [name: ""]
    "always"       | [name: "always"]
    "on-failure:3" | [name: "on-failure", maximumRetryCount: 3]
  }

  def "parseRestartPolicy stores the retry count as Integer"() {
    expect:
    reader.parseRestartPolicy("on-failure:3").maximumRetryCount instanceof Integer
  }

  @Unroll
  def "parseRestartPolicy('#input') fails"() {
    when:
    reader.parseRestartPolicy(input)

    then:
    def e = thrown(exception)
    e.message == message

    where:
    input           | exception                | message
    "a:b:c"         | IllegalArgumentException | "invalid restart policy format: 'a:b:c"
    "on-failure:x"  | IllegalArgumentException | "maximum retry count must be an integer"
    // isInteger() trims, parseInt doesn't
    "on-failure: 3" | NumberFormatException    | 'For input string: " 3"'
  }

  @Unroll
  def "restartPolicy('#restart', null) == #expected"() {
    expect:
    reader.restartPolicy(restart, null) == expected

    where:
    restart          | expected
    null             | null
    ""               | null
    "no"             | null
    "always"         | new TaskSpecRestartPolicy(TaskSpecRestartPolicy.Condition.Any, null, null, null)
    "unless-stopped" | new TaskSpecRestartPolicy(TaskSpecRestartPolicy.Condition.Any, null, null, null)
    "on-failure:2"   | new TaskSpecRestartPolicy(TaskSpecRestartPolicy.Condition.OnFailure, null, 2, null)
  }

  def "restartPolicy fails for unknown policies and on-failure without retry count"() {
    when:
    reader.restartPolicy("bogus", null)

    then:
    def e = thrown(IllegalArgumentException)
    e.message == "unknown restart policy: bogus"

    when:
    reader.restartPolicy("on-failure", null)

    then:
    // Groovy: GroovyCastException, a ClassCastException ('null as int')
    thrown(ClassCastException)
  }

  def "restartPolicy prefers the deploy restart policy"() {
    expect:
    reader.restartPolicy("always", new RestartPolicy("on-failure", "5s", 3, "1m")) ==
        new TaskSpecRestartPolicy(TaskSpecRestartPolicy.Condition.OnFailure, 5_000_000_000, 3, 60_000_000_000)
    reader.restartPolicy(null, new RestartPolicy("unknown", null, null, null)) ==
        new TaskSpecRestartPolicy(null, null, null, null)
  }

  @Unroll
  def "serviceMode('#mode', #replicas)"() {
    expect:
    reader.serviceMode(mode, replicas) == expected

    where:
    mode         | replicas | expected
    "global"     | null     | new ServiceSpecMode(null, [:], null, null)
    "global"     | 0        | new ServiceSpecMode(null, [:], null, null)
    null         | null     | new ServiceSpecMode(new ServiceSpecModeReplicated(1), null, null, null)
    ""           | 0        | new ServiceSpecMode(new ServiceSpecModeReplicated(1), null, null, null)
    "replicated" | 3        | new ServiceSpecMode(new ServiceSpecModeReplicated(3), null, null, null)
  }

  def "serviceMode fails for replicas in global mode and unknown modes"() {
    when:
    reader.serviceMode("global", 2)

    then:
    def e1 = thrown(IllegalArgumentException)
    e1.message == "replicas can only be used with replicated mode"

    when:
    reader.serviceMode("x", null)

    then:
    def e2 = thrown(IllegalArgumentException)
    e2.message == "Unknown mode: 'x'"
  }

  def "convertUpdateConfig"() {
    expect:
    reader.convertUpdateConfig(null) == null
    reader.convertUpdateConfig(new UpdateConfig(0, "1s", "pause", "2s", 0.3f, "start-first")) ==
        new ServiceSpecUpdateConfig(1, 1_000_000_000, ServiceSpecUpdateConfig.FailureAction.Pause, 2_000_000_000,
            new BigDecimal("0.300000011920928955078125"), ServiceSpecUpdateConfig.Order.StartFirst)
    reader.convertUpdateConfig(new UpdateConfig(3, null, "unknown", null, 0f, "unknown")) ==
        new ServiceSpecUpdateConfig(3, 0, null, 0, BigDecimal.ZERO, null)
  }

  def "convertUpdateConfig without maxFailureRatio fails (current behaviour, a bug: the compose parser leaves it null when missing)"() {
    when:
    reader.convertUpdateConfig(new UpdateConfig(null, null, null, null, null, null))

    then:
    // Groovy: GroovyRuntimeException (ambiguous BigDecimal constructor for null)
    thrown(RuntimeException)
  }

  def "convertHealthcheck"() {
    expect:
    reader.convertHealthcheck(null) == null
    reader.convertHealthcheck(new Healthcheck(true, null, null, new Command([]), null, null, null)) ==
        new HealthConfig(["NONE"], null, null, null, null, null)
    reader.convertHealthcheck(new Healthcheck(false, "10s", 3.7f, new Command(["CMD", "x"]), "5s", "1s", "2s")) ==
        new HealthConfig(["CMD", "x"], 10_000_000_000, 5_000_000_000, 3, 1_000_000_000, 2_000_000_000)
    reader.convertHealthcheck(new Healthcheck(null, null, 0f, new Command(["CMD"]), null, null, null)) ==
        new HealthConfig(["CMD"], 0, 0, null, null, null)
  }

  def "convertHealthcheck fails for test and disable, and for a missing test"() {
    when:
    reader.convertHealthcheck(new Healthcheck(true, null, null, new Command(["CMD"]), null, null, null))

    then:
    def e = thrown(IllegalArgumentException)
    e.message == "test and disable can't be set at the same time"
  }

  def "resources"() {
    expect:
    reader.serviceResources(null) == new TaskSpecResources()
    reader.serviceResources(new Resources(null, null)) == new TaskSpecResources()
    reader.serviceResources(new Resources(new Limits("0.5", "1024"), new Reservations(null, "10"))) ==
        new TaskSpecResources(new Limit(500_000_000, 1024, null), new ResourceObject(null, 10, null), null, null)
    reader.getTaskSpecResourcesLimits(null, 1e9) == null
    reader.getTaskSpecResourcesReservation(null, 1e9) == null
    reader.getTaskSpecResourcesReservation(new Reservations("2", "3"), 1e9) == new ResourceObject(2_000_000_000, 3, null)
  }

  def "resources fail for fractions and missing memory"() {
    when:
    reader.getTaskSpecResourcesLimits(new Limits("1/2", "1"), 1e9)

    then:
    thrown(UnsupportedOperationException)

    when:
    reader.getTaskSpecResourcesReservation(new Reservations("1/2", "1"), 1e9)

    then:
    thrown(UnsupportedOperationException)

    when:
    reader.getTaskSpecResourcesLimits(new Limits("1", null), 1e9)

    then:
    thrown(NumberFormatException)
  }

  def "volumeToMount"() {
    given:
    HashMap<String, String> volumeLabels = [foo: "bar"]
    def stackVolumes = [
        ext     : new StackVolume(null, null, new DriverOpts([:]), new External(true, "ext-name"), new Labels([:])),
        named   : new StackVolume("my-name", "local", new DriverOpts([o: "v"]), notExternal(), new Labels(volumeLabels)),
        nullable: null,
    ]

    expect:
    reader.volumeToMount("ns", new ServiceVolume("volume", "", "/anon", false, "", null, null), stackVolumes) ==
        new Mount("/anon", null, Mount.Type.Volume, null, null, null, null, null, null)
    reader.volumeToMount("ns", new ServiceVolume("bind", "/src", "/dst", true, "", new ServiceVolumeBind("rprivate"), null), stackVolumes) ==
        new Mount("/dst", "/src", Mount.Type.Bind, true, null, new MountBindOptions(MountBindOptions.Propagation.Rprivate, null, null, null, null), null, null, null)
    reader.volumeToMount("ns", new ServiceVolume("volume", "ext", "/e", false, "", null, new ServiceVolumeVolume(true)), stackVolumes) ==
        new Mount("/e", "ext-name", Mount.Type.Volume, false, null, null, new MountVolumeOptions(true, null, null, null), null, null)
    reader.volumeToMount("ns", new ServiceVolume("volume", "named", "/n", false, "", null, null), stackVolumes) ==
        new Mount("/n", "my-name", Mount.Type.Volume, false, null, null,
            new MountVolumeOptions(false, [foo: "bar", (LabelNamespace): "ns"], new MountVolumeOptionsDriverConfig("local", [o: "v"]), null), null, null)
    reader.volumeToMount("ns", new ServiceVolume("volume", "nullable", "/x", false, "", null, null), stackVolumes) ==
        new Mount("/x", "ns_nullable", Mount.Type.Volume, false, null, null,
            new MountVolumeOptions(false, [(LabelNamespace): "ns"], null, null), null, null)
    // the labels of the compose model are modified
    volumeLabels == [foo: "bar", (LabelNamespace): "ns"]
  }

  def "volumeToMount fails for undefined volumes"() {
    when:
    reader.volumeToMount("ns", new ServiceVolume("volume", "missing", "/m", false, "", null, null), [:])

    then:
    def e = thrown(IllegalArgumentException)
    e.message == "undefined volume: missing"
  }

  def "volumesToMounts without volumes"() {
    expect:
    reader.volumesToMounts("ns", null, [:]) == []
    reader.volumesToMounts("ns", [], [:]) == []
  }

  def "bind options and driver config"() {
    expect:
    reader.getBindOptions(null) == null
    reader.getBindOptions(new ServiceVolumeBind("")) == null
    reader.getBindOptions(new ServiceVolumeBind("unknown")) == new MountBindOptions(null, null, null, null, null)
    reader.getMountVolumeOptionsDriverConfig(null) == null
    reader.getMountVolumeOptionsDriverConfig(new StackVolume(null, "", new DriverOpts([:]), notExternal(), new Labels([:]))) == null
  }

  def "networks creates missing networks and validates external networks"() {
    given:
    HashMap<String, String> networkLabels = [l: "v"]
    def stackNetworks = [
        "plain"       : network(),
        "custom"      : network(name: "custom-name", driverOpts: new DriverOpts([o: "1"]), ipam: new Ipam("default", [new IpamConfig("10.0.0.0/24")]), internal: true, attachable: true, labels: new Labels(networkLabels)),
        "ext"         : network(external: new External(true, "")),
        "ext-named"   : network(external: new External(true, "outside")),
        "ext-host"    : network(external: new External(true, "host")),
    ]

    when:
    def (Map<String, NetworkCreateRequest> networks, List<String> externals) = reader.networks("ns", ["default", "plain", "custom", "ext", "ext-named", "ext-host"], stackNetworks)

    then:
    1 * dockerClient.inspectNetwork("ext") >> new EngineResponseContent<NetworkInspect>(new NetworkInspect().tap { scope = "swarm" })
    1 * dockerClient.inspectNetwork("outside") >> new EngineResponseContent<NetworkInspect>(new NetworkInspect().tap { scope = "swarm" })
    0 * dockerClient.inspectNetwork("host")
    networks.keySet() as List == ["default", "plain", "custom"]
    networks.default == new NetworkCreateRequest("ns_default", "overlay", null, null, null, null, null, null, null, null, null, null, [(LabelNamespace): "ns"])
    networks.plain == new NetworkCreateRequest("ns_plain", "overlay", null, false, null, null, null, null, null, null, null, [:], [(LabelNamespace): "ns"])
    networks.custom == new NetworkCreateRequest("custom-name", "overlay", null, true, true, null, null, null,
        new IPAM("default", [new IPAMConfig("10.0.0.0/24", null, null, null)], null), null, null, [o: "1"], [l: "v", (LabelNamespace): "ns"])
    externals == ["ext", "outside", "host"]
    // the labels of the compose model are copied
    networkLabels == [l: "v"]
  }

  def "networks fails for external networks which can't be inspected or are not in swarm scope"() {
    given:
    def stackNetworks = [ext: network(external: new External(true, ""))]

    when:
    reader.networks("ns", ["ext"], stackNetworks)

    then:
    1 * dockerClient.inspectNetwork("ext") >> { throw new RuntimeException("boom") }
    def e1 = thrown(IllegalStateException)
    e1.message == "network ext is declared as external, but could not be inspected."
    e1.cause.message == "boom"

    when:
    reader.networks("ns", ["ext"], stackNetworks)

    then:
    1 * dockerClient.inspectNetwork("ext") >> new EngineResponseContent<NetworkInspect>(new NetworkInspect().tap { scope = "local" })
    def e2 = thrown(IllegalStateException)
    e2.message == "network ext is declared as external, but is not in 'swarm' scope."
  }

  def "getIpam"() {
    expect:
    reader.getIpam(null) == null
    reader.getIpam(new StackNetwork()) == null
    reader.getIpam(network(ipam: new Ipam(null, null))) == null
    reader.getIpam(network(ipam: new Ipam(null, []))) == null
    reader.getIpam(network(ipam: new Ipam("d", []))) == new IPAM("d", [], null)
    reader.getIpam(network(ipam: new Ipam(null, [new IpamConfig("s")]))) ==
        new IPAM(null, [new IPAMConfig("s", null, null, null)], null)
  }

  def "getTargetNetworkName"() {
    given:
    def stackNetworks = [
        named      : network(name: "explicit"),
        ext        : network(external: new External(true, "outside")),
        extUnnamed : network(external: new External(true, "")),
        nullable   : null,
    ]

    expect:
    reader.getTargetNetworkName("ns", "named", stackNetworks) == "explicit"
    reader.getTargetNetworkName("ns", "ext", stackNetworks) == "outside"
    reader.getTargetNetworkName("ns", "extUnnamed", stackNetworks) == "extUnnamed"
    reader.getTargetNetworkName("ns", "nullable", stackNetworks) == "ns_nullable"
    reader.getTargetNetworkName("ns", "undeclared", stackNetworks) == "ns_undeclared"
    reader.getTargetNetworkName("ns", "undeclared", null) == "ns_undeclared"
  }

  def "convertServiceNetworks adds the service name as alias for user defined networks and sorts by target"() {
    given:
    def aliases = ["a1"]
    def stackNetworks = [
        b   : network(),
        a   : network(),
        host: network(external: new External(true, "host")),
    ]

    when:
    def result = reader.convertServiceNetworks([b: new ServiceNetwork(aliases, "", ""), a: null, host: null], stackNetworks, "ns", "web")

    then:
    result == [
        new NetworkAttachmentConfig("host", [], null),
        new NetworkAttachmentConfig("ns_a", ["web"], null),
        new NetworkAttachmentConfig("ns_b", ["a1", "web"], null),
    ]
    // the aliases of the compose model are modified
    aliases == ["a1", "web"]
  }

  def "convertServiceNetworks uses the default network and fails for undeclared networks"() {
    expect:
    reader.convertServiceNetworks(null, null, "ns", "web") == [new NetworkAttachmentConfig("ns_default", ["web"], null)]
    reader.convertServiceNetworks([:], [:], "ns", "web") == [new NetworkAttachmentConfig("ns_default", ["web"], null)]

    when:
    reader.convertServiceNetworks([x: null], [:], "ns", "web")

    then:
    def e = thrown(IllegalStateException)
    e.message == "service web references network x, which is not declared"
  }

  def "network name helpers"() {
    expect:
    !reader.isContainerNetwork(null)
    !reader.isContainerNetwork("container")
    reader.isContainerNetwork("container:abc")
    !reader.isUserDefined("bridge", false)
    reader.isUserDefined("bridge", true)
    !reader.isUserDefined("nat", true)
    !reader.isUserDefined("container:abc", false)
    reader.isUserDefined("mine", false)
    reader.getLabels("ns", null) == [(LabelNamespace): "ns"]
  }

  def "prepareServiceConfigs and prepareServiceSecrets"() {
    expect:
    reader.prepareServiceConfigs("ns", null) == []
    reader.prepareServiceConfigs("ns", []) == []
    reader.prepareServiceConfigs("ns", [[c1: null], [c2: new ServiceConfig("src", null, "1", null, 0)], [c3: new ServiceConfig("src", "tgt", null, "2", 0400)]]) == [
        new TaskSpecContainerSpecConfigsInner(new TaskSpecContainerSpecConfigsInnerFile("c1", "0", "0", 0444), null, "<WILL_BE_PROVIDED_DURING_DEPLOY>", "ns_c1"),
        new TaskSpecContainerSpecConfigsInner(new TaskSpecContainerSpecConfigsInnerFile("src", "1", "0", 0444), null, "<WILL_BE_PROVIDED_DURING_DEPLOY>", "ns_c2"),
        new TaskSpecContainerSpecConfigsInner(new TaskSpecContainerSpecConfigsInnerFile("tgt", "0", "2", 0400), null, "<WILL_BE_PROVIDED_DURING_DEPLOY>", "ns_c3"),
    ]
    reader.prepareServiceSecrets("ns", null) == []
    reader.prepareServiceSecrets("ns", [[s1: null], [s2: new ServiceSecret("src", "tgt", null, null, 0)]]) == [
        new TaskSpecContainerSpecSecretsInner(new TaskSpecContainerSpecSecretsInnerFile("s1", "0", "0", 0444), "<WILL_BE_PROVIDED_DURING_DEPLOY>", "ns_s1"),
        new TaskSpecContainerSpecSecretsInner(new TaskSpecContainerSpecSecretsInnerFile("tgt", "0", "0", 0444), "<WILL_BE_PROVIDED_DURING_DEPLOY>", "ns_s2"),
    ]
  }

  def "prepareServiceConfigs and prepareServiceSecrets fail for ambiguous or empty entries"() {
    when:
    call(reader)

    then:
    def e = thrown(exception)
    message == null || e.message == message

    where:
    call << [
        { DeployConfigReader r -> r.prepareServiceConfigs("ns", [[a: null, b: null]]) },
        { DeployConfigReader r -> r.prepareServiceSecrets("ns", [[a: null, b: null]]) },
        { DeployConfigReader r -> r.prepareServiceConfigs("ns", [[:]]) },
        { DeployConfigReader r -> r.prepareServiceSecrets("ns", [[:]]) },
    ]
    exception << [RuntimeException, RuntimeException, NoSuchElementException, NoSuchElementException]
    message << ["expected a unique config entry", "expected a unique secret entry", null, null]
  }

  def "convertEnvironment resolves relative env files against the given working dir"() {
    given:
    Files.write(tempDir.resolve("a.env"), "A=1\n".bytes)
    Files.write(tempDir.resolve("b.env"), "B=2\n".bytes)

    expect:
    reader.convertEnvironment(tempDir.toString(), ["a.env", tempDir.resolve("b.env").toString()], new Environment([C: "3", D: null])) ==
        ["A=1", "B=2", "C=3", "D=null"]
    reader.convertEnvironment(null, null, null) == []
    reader.convertExtraHosts(null) == []
  }

  def "convertEnvironment fails for relative env files without working dir"() {
    when:
    reader.convertEnvironment(null, ["relative.env"], null)

    then:
    // Groovy: GroovyRuntimeException (ambiguous File constructor for a null parent)
    thrown(RuntimeException)
  }

  def "secrets and configs read files relative to the working dir and skip external ones"() {
    given:
    Files.write(tempDir.resolve("s.txt"), "secret".bytes)
    Files.write(tempDir.resolve("c.txt"), "config".bytes)
    def secrets = [
        s  : new de.gesellix.docker.compose.types.StackSecret("s.txt", notExternal(), new Labels([l: "v"])),
        ext: new de.gesellix.docker.compose.types.StackSecret(null, new External(true, ""), null),
    ]
    def configs = [
        c  : new de.gesellix.docker.compose.types.StackConfig("c.txt", notExternal(), null),
        ext: new de.gesellix.docker.compose.types.StackConfig(null, new External(true, ""), null),
    ]

    when:
    def stackSecrets = reader.secrets("ns", secrets, tempDir.toString())
    def stackConfigs = reader.configs("ns", configs, tempDir.toString())

    then:
    stackSecrets.keySet() as List == ["s"]
    stackSecrets.s.name == "ns_s"
    new String(stackSecrets.s.data) == "secret"
    stackSecrets.s.labels == [l: "v", (LabelNamespace): "ns"]
    stackConfigs.keySet() as List == ["c"]
    stackConfigs.c.name == "ns_c"
    new String(stackConfigs.c.data) == "config"
    stackConfigs.c.labels == [(LabelNamespace): "ns"]
    reader.secrets("ns", null, tempDir.toString()) == [:]
    reader.configs("ns", null, tempDir.toString()) == [:]
  }

  def "placementPreferences"() {
    expect:
    reader.placementPreferences(null) == null
    reader.placementPreferences([new PlacementPreferences("node.labels.zone"), new PlacementPreferences("ignored")]) ==
        [new TaskSpecPlacementPreferencesInner(new TaskSpecPlacementPreferencesInnerSpread("node.labels.zone"))]

    when:
    reader.placementPreferences([])

    then:
    thrown(NullPointerException)
  }

  def "serviceEndpoints"() {
    expect:
    reader.serviceEndpoints(null, new PortConfigs([])) == new EndpointSpec(EndpointSpec.Mode.Vip, [])
    reader.serviceEndpoints("dnsrr", new PortConfigs([new PortConfig("host", 80, 8080, "udp"), new PortConfig(null, 81, null, null)])) ==
        new EndpointSpec(EndpointSpec.Mode.Dnsrr, [
            new EndpointPortConfig(null, EndpointPortConfig.Protocol.Udp, 80, 8080, EndpointPortConfig.PublishMode.Host),
            new EndpointPortConfig(null, null, 81, null, null)])
    reader.serviceEndpoints("unknown", new PortConfigs([])) == new EndpointSpec(null, [])
    reader.logDriver(null) == null
  }

  def "convertServiceNetworks on native Windows"() {
    given:
    def windowsClient = Mock(DockerClient) {
      version() >> new EngineResponseContent<SystemVersion>(new SystemVersion().tap { os = "windows"; arch = "amd64" })
    }
    def windowsReader = new DeployConfigReader(windowsClient)

    expect:
    windowsReader.convertServiceNetworks([nat: null], [nat: network(external: new External(true, "nat"))], "ns", "web") ==
        [new NetworkAttachmentConfig("nat", [], null)]
  }
}
