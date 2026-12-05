package de.gesellix.util

import spock.lang.Specification
import spock.lang.Unroll

/**
 * The helpers must behave like Groovy's own coercion, which the Groovy implementation relied on.
 */
class GroovyCoercionTest extends Specification {

  @Unroll
  def "asBoolean(#value) behaves like Groovy truth"() {
    expect:
    GroovyTruth.asBoolean(value) == (value as Boolean)

    where:
    value << [null, true, false, "", "false", "0", 0, 1, 0L, 0.0d, 0.1d, BigDecimal.ZERO, ([] as List), ["x"], [:], [a: 1],
              ([] as String[]), (["x"] as String[]), ('\u0000' as char), ('a' as char), new Object()]
  }

  @Unroll
  def "asString(#value) behaves like Groovy's as String"() {
    expect:
    GroovyCasts.asString(value) == (value as String)

    where:
    value << [null, "s", 42, 4.2d, true, ["a", "b"], [a: 1], [:], [], [a: [b: [1, "x"]], c: null], [[a: 1]], (["a", "b"] as String[]), ([1, 2] as int[]), ("ab" as char[]), (["a"] as Set)]
  }

  @Unroll
  def "asInteger(#value) behaves like Groovy's as Integer"() {
    expect:
    GroovyCasts.asInteger(value) == (value as Integer)

    where:
    value << [null, 5, 20L, 3.9d, new BigDecimal("7.5"), "10", " 11 ", ('A' as char)]
  }

  @Unroll
  def "asInteger(#value) fails like Groovy's as Integer"() {
    when:
    value as Integer

    then:
    thrown(Exception)

    when:
    GroovyCasts.asInteger(value)

    then:
    thrown(Exception)

    where:
    value << ["x", "", true, [1]]
  }

  @Unroll
  def "asList(#value) behaves like Groovy's as List"() {
    expect:
    GroovyCasts.asList(value) == (value as List)

    where:
    value << [null, [], ["a", "b"], (["a"] as Set), (["a", "b"] as String[]), "ab", ""]
  }

  def "asList returns the same List instance"() {
    given:
    def list = ["a"]

    expect:
    GroovyCasts.asList(list).is(list)
    (list as List).is(list)
  }

  @Unroll
  def "asMap(#value) behaves like Groovy's as Map"() {
    expect:
    GroovyCasts.asMap(value).is(value as Map)

    where:
    value << [null, [:], [a: 1]]
  }
}
