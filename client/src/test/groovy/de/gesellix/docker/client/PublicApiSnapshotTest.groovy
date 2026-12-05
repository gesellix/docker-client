package de.gesellix.docker.client

import spock.lang.Specification

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Pins the public JVM API of the library classes that are implemented in Groovy,
 * so that a re-implementation (e.g. Groovy to Java) keeps binary and source compatibility,
 * or changes it deliberately.
 *
 * Groovy runtime plumbing (GroovyObject, MetaClass, ...) is ignored.
 *
 * The compiled API depends on the Groovy major version (e.g. Groovy 4 resolves some
 * simple class names differently), so there is one snapshot per Groovy major version:
 * public-api.snapshot.txt (Groovy 3, module :client) and
 * public-api.snapshot-groovy4.txt (Groovy 4, module :client-groovy4).
 *
 * When the API changes intentionally, copy
 * &lt;module&gt;/build/api-snapshot/public-api.actual.txt
 * over the matching snapshot in client/src/test/resources/api/
 * and mention the change in the release notes.
 */
class PublicApiSnapshotTest extends Specification {

  static final List<String> CLASSES = [
      "de.gesellix.docker.client.DockerClientImpl",
      "de.gesellix.docker.client.EnvFileParser",
      "de.gesellix.docker.client.LocalDocker",
      "de.gesellix.docker.client.authentication.ManageAuthenticationClient",
      "de.gesellix.docker.client.authentication.ReferenceParser",
      "de.gesellix.docker.client.container.ManageContainerClient",
      "de.gesellix.docker.client.image.ManageImageClient",
      "de.gesellix.docker.client.node.NodeUtil",
      "de.gesellix.docker.client.service.ManageServiceClient",
      "de.gesellix.docker.client.stack.DeployConfigReader",
      "de.gesellix.docker.client.stack.DeployConfigReader\$NetworkConfigByTargetComparator",
      "de.gesellix.docker.client.stack.DeployConfigReader\$Networks",
      "de.gesellix.docker.client.stack.ManageStackClient",
      "de.gesellix.docker.client.stack.ManageStackClient\$ServiceInfo",
  ]

  static final List<String> IGNORED_INTERFACES = ["groovy.lang.GroovyObject"]

  static boolean isGroovyPlumbing(String name) {
    return name in ["getMetaClass", "setMetaClass", "invokeMethod", "getProperty", "setProperty", "methodMissing", "propertyMissing"] ||
        name.startsWith('$') || name.startsWith('this$') || name.startsWith('super$') || name.startsWith('__$')
  }

  def "public API of the Groovy-implemented classes is unchanged"() {
    when:
    String actual = CLASSES.collect { describe(Class.forName(it)) }.join("\n")

    then:
    String expected = DockerClientImpl.getResource(snapshotName())?.getText("UTF-8") ?: "<missing snapshot ${snapshotName()}>"
    if (actual != expected) {
      File out = new File("build/api-snapshot/public-api.actual.txt")
      out.parentFile.mkdirs()
      out.text = actual
    }
    actual == expected
  }

  static String snapshotName() {
    String groovyMajor = GroovySystem.version.tokenize('.').first()
    return groovyMajor == "3" ? "/api/public-api.snapshot.txt" : "/api/public-api.snapshot-groovy${groovyMajor}.txt"
  }

  static String describe(Class<?> c) {
    List<String> header = []
    header << Modifier.toString(c.modifiers & (Modifier.PUBLIC | Modifier.ABSTRACT | Modifier.FINAL | Modifier.STATIC))
    header << (c.interface ? "interface" : "class")
    header << c.name
    if (c.superclass && c.superclass != Object) {
      header << "extends ${c.genericSuperclass.typeName}"
    }
    List<String> interfaces = c.genericInterfaces*.typeName.findAll { !(it in IGNORED_INTERFACES) }
    if (interfaces) {
      header << "implements ${interfaces.join(", ")}"
    }

    List<String> members = []
    c.declaredConstructors.findAll { Modifier.isPublic(it.modifiers) && !it.synthetic }.each { Constructor<?> ctor ->
      members << "  ${modifiers(ctor.modifiers)}<init>(${ctor.genericParameterTypes*.typeName.join(", ")})${throwsClause(ctor.genericExceptionTypes*.typeName)}"
    }
    c.declaredMethods.findAll { Modifier.isPublic(it.modifiers) && !it.synthetic && !it.bridge && !isGroovyPlumbing(it.name) }.each { Method m ->
      members << "  ${modifiers(m.modifiers)}${m.genericReturnType.typeName} ${m.name}(${m.genericParameterTypes*.typeName.join(", ")})${throwsClause(m.genericExceptionTypes*.typeName)}"
    }
    c.declaredFields.findAll { Modifier.isPublic(it.modifiers) && !it.synthetic && !isGroovyPlumbing(it.name) }.each { Field f ->
      members << "  ${modifiers(f.modifiers)}${f.genericType.typeName} ${f.name}"
    }
    return (["${header.findAll().join(" ")} {"] + members.sort() + ["}"]).join("\n") + "\n"
  }

  static String modifiers(int mod) {
    String s = Modifier.toString(mod & (Modifier.STATIC | Modifier.FINAL | Modifier.ABSTRACT))
    return s ? "${s} " : ""
  }

  static String throwsClause(List<String> exceptions) {
    return exceptions ? " throws ${exceptions.join(", ")}" : ""
  }
}
