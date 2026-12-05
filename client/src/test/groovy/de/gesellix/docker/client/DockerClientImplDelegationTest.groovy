package de.gesellix.docker.client

import org.mockito.Mockito
import spock.lang.Specification

import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * DockerClientImpl implements the DockerClient interface by delegating to one
 * Manage* implementation per sub-interface (currently via Groovy's @Delegate).
 * This test verifies, for every method of every sub-interface, that a call on
 * DockerClientImpl reaches the matching delegate with the very same arguments.
 * It protects a re-implementation with explicit delegation from typos and gaps.
 */
class DockerClientImplDelegationTest extends Specification {

  def "every interface method delegates to the matching Manage* field"() {
    given:
    DockerClientImpl dockerClient = new DockerClientImpl()
    List<String> checked = []
    List<String> failures = []

    when:
    DockerClient.interfaces.each { Class<?> manageInterface ->
      Field field = DockerClientImpl.declaredFields.find { it.type == manageInterface }
      if (manageInterface.methods.length == 0) {
        return
      }
      if (field == null) {
        failures << "no delegate field for ${manageInterface.simpleName}"
        return
      }
      field.accessible = true
      manageInterface.methods.each { Method method ->
        def delegate = Mockito.mock(manageInterface)
        field.set(dockerClient, delegate)
        Object[] args = method.parameterTypes.collect { sampleArgument(it) } as Object[]
        try {
          DockerClientImpl.getMethod(method.name, method.parameterTypes).invoke(dockerClient, args)
          method.invoke(Mockito.verify(delegate), args)
          Mockito.verifyNoMoreInteractions(delegate)
          checked << "${manageInterface.simpleName}.${method.name}"
        }
        catch (Throwable t) {
          failures << "${manageInterface.simpleName}.${method.name}(${method.parameterTypes*.simpleName.join(", ")}): ${t.cause ?: t}"
        }
      }
    }

    then:
    failures == []
    // sanity check: the test actually exercised the interfaces
    checked.size() > 150
  }

  static Object sampleArgument(Class<?> type) {
    if (type.enum) {
      return type.enumConstants[0]
    }
    if (type.array) {
      return java.lang.reflect.Array.newInstance(type.componentType, 1)
    }
    switch (type) {
      case boolean: return true
      case int: return 42
      case long: return 42L
      case String: return "a-string"
      case Integer: return 7
      case Boolean: return Boolean.TRUE
      default: return Mockito.mock(type, Mockito.withSettings().stubOnly())
    }
  }
}
