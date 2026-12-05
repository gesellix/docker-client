package de.gesellix.docker.client

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Pins encoding details of EnvFileParser, which the Groovy implementation
 * inherited from File.eachLine (BOM handling, UTF-8 detection, line endings).
 */
class EnvFileParserCharacterizationTest extends Specification {

  @TempDir
  Path tempDir

  List<String> parse(byte[] content) {
    Path file = tempDir.resolve("test.env")
    Files.write(file, content)
    return new EnvFileParser().parse(file.toFile())
  }

  def "skips a UTF-8 byte order mark"() {
    expect:
    parse((([0xEF, 0xBB, 0xBF] as List<Integer>) + ("KEY=value\n".getBytes(StandardCharsets.UTF_8) as List<Integer>)) as byte[]) == ["KEY=value"]
  }

  def "reads UTF-8 content"() {
    expect:
    parse("KEY=grüß €\n".getBytes(StandardCharsets.UTF_8)) == ["KEY=grüß €"]
  }

  def "handles CRLF and a missing trailing newline"() {
    expect:
    parse("A=1\r\nB=2".getBytes(StandardCharsets.UTF_8)) == ["A=1", "B=2"]
  }

  def "keeps trailing whitespace and inner '=' of values"() {
    expect:
    parse("A=x=y  \n".getBytes(StandardCharsets.UTF_8)) == ["A=x=y  "]
  }

  def "pass-through of an unset variable yields 'null'"() {
    expect:
    parse("  SURELY_UNSET_VARIABLE_4711  \n".getBytes(StandardCharsets.UTF_8)) == ["SURELY_UNSET_VARIABLE_4711=null"]
  }

  def "comments may be indented"() {
    expect:
    parse("   # comment\nA=1\n".getBytes(StandardCharsets.UTF_8)) == ["A=1"]
  }

  def "a missing file fails"() {
    when:
    new EnvFileParser().parse(tempDir.resolve("missing.env").toFile())

    then:
    def e = thrown(Exception)
    e instanceof FileNotFoundException || e.cause instanceof FileNotFoundException || e.cause instanceof java.nio.file.NoSuchFileException
  }
}
