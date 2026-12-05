package de.gesellix.docker.client.service

import de.gesellix.docker.client.node.NodeUtil
import de.gesellix.docker.client.tasks.ManageTask
import de.gesellix.docker.remote.api.EngineApiClient
import de.gesellix.docker.remote.api.client.ServiceApi
import spock.lang.Specification

class ManageServiceClientCharacterizationTest extends Specification {

  EngineApiClient client = Mock(EngineApiClient)
  ServiceApi serviceApi = Mock(ServiceApi)
  ManageTask manageTask = Mock(ManageTask)
  NodeUtil nodeUtil = Mock(NodeUtil)
  ManageServiceClient service = new ManageServiceClient(client, manageTask, nodeUtil)

  def setup() {
    client.serviceApi >> serviceApi
  }

  def "services(Map) json-encodes filters and passes status"() {
    when:
    service.services([filters: [name: ["n"]], status: true])
    service.services((Map) null)
    service.services()

    then:
    1 * serviceApi.serviceList('{"name":["n"]}', true)
    2 * serviceApi.serviceList(null, null)
  }

  def "createService defaults to no registry auth"() {
    given:
    def request = new de.gesellix.docker.remote.api.ServiceCreateRequest()

    when:
    service.createService(request)

    then:
    1 * serviceApi.serviceCreate(request, null)
  }

  def "updateService with rollback and registryAuthFrom"() {
    when:
    service.updateService("s", 1, "previous", "PreviousMinusSpec", "auth")
    service.updateService("s", 2, "previous", "", null)
    service.updateService("s", 3, "previous")

    then:
    1 * serviceApi.serviceUpdate("s", 1, null, ServiceApi.RegistryAuthFromServiceUpdate.PreviousMinusSpec, "previous", "auth")
    1 * serviceApi.serviceUpdate("s", 2, null, ServiceApi.RegistryAuthFromServiceUpdate.Spec, "previous", null)
    1 * serviceApi.serviceUpdate("s", 3, null, ServiceApi.RegistryAuthFromServiceUpdate.Spec, "previous", null)
  }

  def "updateService expects the enum constant name, not the API value (current behaviour)"() {
    when:
    service.updateService("s", 1, "previous", "previous-spec", null)

    then:
    thrown(IllegalArgumentException)
  }

  def "tasksOfService without query filters by service only"() {
    when:
    service.tasksOfService("svc")
    service.tasksOfService("svc", null)

    then:
    0 * nodeUtil._
    2 * manageTask.tasks('{"service":["svc"]}')
  }

  def "tasksOfService resolves node filters and mutates the caller's query"() {
    given:
    Map<String, Object> query = [filters: [node: "self"]]

    when:
    service.tasksOfService("svc", query)

    then:
    1 * nodeUtil.resolveNodeId("self") >> "own-id"
    1 * manageTask.tasks('{"node":"own-id","service":["svc"]}')
    // current behaviour: the caller's map is modified in place
    query.filters == '{"node":"own-id","service":["svc"]}'
  }
}
