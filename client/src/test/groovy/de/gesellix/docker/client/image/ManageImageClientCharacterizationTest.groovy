package de.gesellix.docker.client.image

import de.gesellix.docker.client.authentication.ManageAuthentication
import de.gesellix.docker.remote.api.EngineApiClient
import de.gesellix.docker.remote.api.ImagePruneResponse
import de.gesellix.docker.remote.api.ImageSummary
import de.gesellix.docker.remote.api.client.ImageApi
import de.gesellix.docker.remote.api.core.StreamCallback
import spock.lang.Specification

import java.time.Duration

/**
 * Characterization tests for paths without unit test coverage,
 * including Groovy truthiness semantics ("" treated like null).
 */
class ManageImageClientCharacterizationTest extends Specification {

  EngineApiClient client = Mock(EngineApiClient)
  ImageApi imageApi = Mock(ImageApi)
  ManageAuthentication manageAuthentication = Mock(ManageAuthentication)
  ManageImageClient service = new ManageImageClient(client, manageAuthentication)

  def setup() {
    client.imageApi >> imageApi
  }

  def "build(tag, buildContext) ignores the tag (current behaviour, looks like a bug)"() {
    given:
    def buildContext = new ByteArrayInputStream([42] as byte[])
    manageAuthentication.encodeAuthConfigs(_) >> "auth"

    when:
    service.build("my-tag", buildContext)

    then:
    1 * imageApi.imageBuild(null, null, null, null, null, null, null, null, true, null,
                            null, null, null, null, null, null, null, null, null, null, null,
                            ImageApi.ContentTypeImageBuild.ApplicationSlashXMinusTar, "auth", null, null, null, buildContext,
                            _ as ErrorDetectingCallback, null)
  }

  def "build(callback, timeout, tag, buildContext) passes tag and timeout"() {
    given:
    def buildContext = new ByteArrayInputStream([42] as byte[])
    def callback = Mock(StreamCallback)
    manageAuthentication.encodeAuthConfigs(_) >> "auth"

    when:
    service.build(callback, Duration.ofSeconds(3), "my-tag", buildContext)

    then:
    1 * imageApi.imageBuild(null, "my-tag", null, null, null, null, null, null, true, null,
                            null, null, null, null, null, null, null, null, null, null, null,
                            ImageApi.ContentTypeImageBuild.ApplicationSlashXMinusTar, "auth", null, null, null, buildContext,
                            _ as ErrorDetectingCallback, 3000L)
  }

  def "build with all options passes them through"() {
    given:
    def buildContext = new ByteArrayInputStream([42] as byte[])

    when:
    service.build("Dockerfile.alt", "my-tag", true, true, "always", false,
        '{"A":"1"}', '{"L":"2"}', "registry-config", "ApplicationSlashXMinusTar", buildContext)

    then:
    0 * manageAuthentication._
    1 * imageApi.imageBuild("Dockerfile.alt", "my-tag", null, null, true, true, null, "always", false, null,
                            null, null, null, null, null, null, '{"A":"1"}', null, null, '{"L":"2"}', null,
                            ImageApi.ContentTypeImageBuild.ApplicationSlashXMinusTar, "registry-config", null, null, null, buildContext,
                            _ as ErrorDetectingCallback, null)
  }

  def "build treats an empty registry config like a missing one"() {
    given:
    def buildContext = new ByteArrayInputStream([42] as byte[])
    def authConfigs = [:]

    when:
    service.build(null, null, null, null, null, null, null, null, "", null, buildContext)

    then:
    1 * manageAuthentication.getAllAuthConfigs() >> authConfigs
    1 * manageAuthentication.encodeAuthConfigs(authConfigs) >> "auth"
    1 * imageApi.imageBuild(null, null, null, null, null, null, null, null, true, null,
                            null, null, null, null, null, null, null, null, null, null, null,
                            ImageApi.ContentTypeImageBuild.ApplicationSlashXMinusTar, "auth", null, null, null, buildContext,
                            _ as ErrorDetectingCallback, null)
  }

  def "build rejects unknown content types"() {
    when:
    service.build(null, null, null, null, null, null, null, null, "auth", "application/x-tar", new ByteArrayInputStream(new byte[0]))

    then:
    thrown(IllegalArgumentException)
  }

  def "pruneImages(Map) json-encodes the filters"() {
    given:
    def response = Mock(ImagePruneResponse)

    when:
    def result = service.pruneImages([filters: [dangling: ["true"]]])

    then:
    1 * imageApi.imagePrune('{"dangling":["true"]}') >> response
    result.content == response
  }

  def "pruneImages(Map) with null or empty query"() {
    when:
    service.pruneImages((Map) null)
    service.pruneImages([:])

    then:
    2 * imageApi.imagePrune(null)
  }

  def "images(Map) defaults and json-encoded filters"() {
    when:
    service.images([:])
    service.images((Map) null)
    service.images([all: true, digests: true, filters: [reference: ["foo"]]])

    then:
    2 * imageApi.imageList(false, null, null)
    1 * imageApi.imageList(true, '{"reference":["foo"]}', true)
  }

  def "images(Map) does not modify the caller's query"() {
    given:
    Map<String, Object> query = [filters: [reference: ["foo"]]]

    when:
    service.images(query)

    then:
    query == [filters: [reference: ["foo"]]]
  }

  def "pull with null and empty tag/auth"() {
    when:
    service.pull(null, null, "image", null, null)
    service.pull(null, null, "image", "", "")

    then:
    // tag ?: "" , authBase64Encoded is passed through as is
    1 * imageApi.imageCreate("image", null, null, "", null, null, null, null, null, _ as ErrorDetectingCallback, null)
    1 * imageApi.imageCreate("image", null, null, "", null, "", null, null, null, _ as ErrorDetectingCallback, null)
  }

  def "push with empty auth falls back to '.' and empty registry does not tag"() {
    when:
    service.push("image:1", "", "")

    then:
    0 * imageApi.imageTag(*_)
    1 * imageApi.imagePush("image", ".", "1", _ as ErrorDetectingCallback, null)
  }

  def "push with registry tags the image first"() {
    when:
    service.push(null, Duration.ofMillis(5), "image:1", null, "registry:5000")

    then:
    1 * imageApi.imageTag("image:1", "registry:5000/image", "1")
    1 * imageApi.imagePush("registry:5000/image", ".", "1", _ as ErrorDetectingCallback, 5L)
  }

  def "importUrl and importStream default to empty repository and tag"() {
    given:
    def stream = new ByteArrayInputStream(new byte[0])

    when:
    service.importUrl(null, null, "http://example.com/img.tar", null, null)
    service.importStream(null, null, stream, null, null)

    then:
    1 * imageApi.imageCreate(null, "http://example.com/img.tar", "", "", null, null, null, null, null, _ as ErrorDetectingCallback, null)
    1 * imageApi.imageCreate(null, "-", "", "", null, null, null, null, stream, _ as ErrorDetectingCallback, null)
  }

  def "findImageId without tag uses 'latest' and falls back to the canonical name"() {
    given:
    imageApi.imageList(*_) >> [Mock(ImageSummary, { it.id >> "sha256:1"; it.repoTags >> ["image:latest"]; it.repoDigests >> null })]

    expect:
    service.findImageId("image") == "sha256:1"
    service.findImageId("image", null) == "sha256:1"
    service.findImageId("image", "") == "sha256:1"
    service.findImageId("image", "other") == "image:other"
  }

  def "search defaults to a limit of 25"() {
    when:
    service.search("term")

    then:
    1 * imageApi.imageSearch("term", 25, null)
  }

  def "findImageId asks for digests only when looking up a digest"() {
    given:
    imageApi.imageList(*_) >> []

    when:
    service.findImageId("image@sha256:abc")
    service.findImageId("image")

    then:
    1 * imageApi.imageList(false, null, true) >> []
    1 * imageApi.imageList(false, null, null) >> []
  }

  def "images(Map) coerces values with Groovy truthiness (current behaviour)"() {
    when:
    service.images([all: "yes", digests: "1"])
    service.images([all: "", digests: 0])
    service.images([all: "false"])

    then:
    1 * imageApi.imageList(true, null, true)
    1 * imageApi.imageList(false, null, false)
    // a non-empty String is true, even "false"
    1 * imageApi.imageList(true, null, null)
  }
}
