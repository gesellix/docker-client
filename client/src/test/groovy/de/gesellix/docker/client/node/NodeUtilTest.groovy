package de.gesellix.docker.client.node

import de.gesellix.docker.client.EngineResponseContent
import de.gesellix.docker.client.system.ManageSystem
import de.gesellix.docker.remote.api.SwarmInfo
import de.gesellix.docker.remote.api.SystemInfo
import spock.lang.Specification
import spock.lang.Unroll

class NodeUtilTest extends Specification {

  ManageSystem manageSystem = Mock(ManageSystem)
  NodeUtil nodeUtil = new NodeUtil(manageSystem)

  def setup() {
    manageSystem.info() >> new EngineResponseContent<SystemInfo>(Mock(SystemInfo, { it.swarm >> Mock(SwarmInfo, { it.nodeID >> "own-node-id" }) }))
  }

  @Unroll
  def "resolveNodeId(#filter) -> #expected"() {
    expect:
    nodeUtil.resolveNodeId(filter) == expected

    where:
    filter                             | expected
    "self"                             | "own-node-id"
    "other"                            | "other"
    ["self", "other"]                  | ["own-node-id", "other"]
    ["self", "other"] as Set           | ["own-node-id", "other"]
    ["self", "other"] as String[]      | ["own-node-id", "other"]
    []                                 | []
    null                               | null
    42                                 | 42
    [k: "self"]                        | [k: "self"]
  }

  def "a String[] is converted to a List"() {
    expect:
    nodeUtil.resolveNodeId(["a"] as String[]) instanceof List
  }

  def "the own node id is only looked up for 'self'"() {
    given:
    ManageSystem system = Mock(ManageSystem)
    NodeUtil util = new NodeUtil(system)

    when:
    util.resolveNodeId(["a", "b"])

    then:
    0 * system.info()
  }
}
