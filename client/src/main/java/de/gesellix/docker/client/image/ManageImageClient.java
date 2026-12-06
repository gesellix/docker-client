package de.gesellix.docker.client.image;

import de.gesellix.docker.client.EngineResponseContent;
import de.gesellix.docker.client.authentication.ManageAuthentication;
import de.gesellix.docker.client.repository.RepositoryAndTag;
import de.gesellix.docker.client.repository.RepositoryTagParser;
import de.gesellix.docker.remote.api.BuildInfo;
import de.gesellix.docker.remote.api.CreateImageInfo;
import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.HistoryResponseItem;
import de.gesellix.docker.remote.api.ImageDeleteResponseItem;
import de.gesellix.docker.remote.api.ImageInspect;
import de.gesellix.docker.remote.api.ImagePruneResponse;
import de.gesellix.docker.remote.api.ImageSearchResponseItem;
import de.gesellix.docker.remote.api.ImageSummary;
import de.gesellix.docker.remote.api.PushImageInfo;
import de.gesellix.docker.remote.api.client.ImageApi;
import de.gesellix.docker.remote.api.core.StreamCallback;
import de.gesellix.util.GroovyTruth;
import de.gesellix.util.QueryParameterEncoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ManageImageClient implements ManageImage {

  private final Logger log = LoggerFactory.getLogger(ManageImageClient.class);

  private final EngineApiClient client;
  private final RepositoryTagParser repositoryTagParser;
  private final QueryParameterEncoder queryParameterEncoder;
  private final ManageAuthentication manageAuthentication;

  public ManageImageClient(EngineApiClient client, ManageAuthentication manageAuthentication) {
    this.client = client;
    this.manageAuthentication = manageAuthentication;
    this.repositoryTagParser = new RepositoryTagParser();
    this.queryParameterEncoder = new QueryParameterEncoder();
  }

  private static boolean isEmpty(String s) {
    return s == null || s.isEmpty();
  }

  private static Long toMillis(Duration timeout) {
    return timeout != null ? timeout.toMillis() : null;
  }

  @Override
  public EngineResponseContent<List<ImageSearchResponseItem>> search(String term) {
    return search(term, 25);
  }

  @Override
  public EngineResponseContent<List<ImageSearchResponseItem>> search(String term, Integer limit) {
    log.info("docker search");
    List<ImageSearchResponseItem> imageSearch = client.getImageApi().imageSearch(term, limit, null);
    return new EngineResponseContent<>(imageSearch);
  }

  @Override
  public void build(InputStream buildContext) {
    build(null, null, buildContext);
  }

  @Override
  public void build(StreamCallback<BuildInfo> callback, Duration timeout, InputStream buildContext) {
    build(callback, timeout,
        null, null, null, null, null, null, null, null, null, null,
        buildContext);
  }

  /**
   * Note: the tag is currently ignored (kept as is from the former implementation).
   */
  @Override
  public void build(String tag, InputStream buildContext) {
    build(null, null, buildContext);
  }

  @Override
  public void build(StreamCallback<BuildInfo> callback, Duration timeout,
                    String tag,
                    InputStream buildContext) {
    build(callback, timeout,
        null, tag, null, null, null, null, null, null, null, null,
        buildContext);
  }

  @Override
  public void build(String dockerfile, String tag, Boolean quiet, Boolean nocache, String pull, Boolean rm,
                    String buildargs, String labels, String encodedRegistryConfig, String contentType, InputStream buildContext) {
    build(null, null,
        dockerfile, tag, quiet, nocache, pull, rm,
        buildargs, labels, encodedRegistryConfig, contentType,
        buildContext);
  }

  @Override
  public void build(StreamCallback<BuildInfo> callback, Duration timeout,
                    String dockerfile, String tag, Boolean quiet, Boolean nocache, String pull, Boolean rm,
                    String buildargs, String labels, String encodedRegistryConfig, String contentType, InputStream buildContext) {
    log.info("docker build");

    if (isEmpty(encodedRegistryConfig)) {
      encodedRegistryConfig = manageAuthentication.encodeAuthConfigs(manageAuthentication.getAllAuthConfigs());
    }

    ImageApi.ContentTypeImageBuild contentTypeImageBuild = !isEmpty(contentType)
        ? ImageApi.ContentTypeImageBuild.valueOf(contentType)
        : ImageApi.ContentTypeImageBuild.ApplicationSlashXMinusTar;
    ErrorDetectingCallback<BuildInfo> actualCallback = new ErrorDetectingCallback<>("Build", callback, BuildInfo::getErrorDetail);
    client.getImageApi().imageBuild(dockerfile,
        tag, null, null, quiet, nocache, null, pull,
        rm == null ? true : rm, null,
        null, null, null, null, null, null,
        buildargs,
        null,
        null,
        labels,
        null,
        contentTypeImageBuild,
        encodedRegistryConfig,
        null, null,
        null,
        buildContext,
        actualCallback, toMillis(timeout));
    actualCallback.throwOnErrors();
  }

  @Override
  public EngineResponseContent<List<HistoryResponseItem>> history(String imageId) {
    log.info("docker history");
    List<HistoryResponseItem> imageHistory = client.getImageApi().imageHistory(imageId);
    return new EngineResponseContent<>(imageHistory);
  }

  @Override
  public EngineResponseContent<ImageInspect> inspectImage(String imageId) {
    log.info("docker inspect image");
    ImageInspect imageInspect = client.getImageApi().imageInspect(imageId);
    return new EngineResponseContent<>(imageInspect);
  }

  @Override
  public void load(InputStream imagesTarball) {
    log.info("docker load");
    ErrorDetectingCallback<CreateImageInfo> actualCallback = new ErrorDetectingCallback<>("Load", null, CreateImageInfo::getErrorDetail);
    client.getImageApi().imageLoad(null, imagesTarball, actualCallback, null);
    actualCallback.throwOnErrors();
  }

  /**
   * @see #images(Boolean, String, Boolean)
   * @deprecated use {@link #images(Boolean, String, Boolean)}
   */
  @Deprecated
  @Override
  public EngineResponseContent<List<ImageSummary>> images(Map<String, Object> query) {
    Map<String, Object> actualQuery = new HashMap<>();
    if (query != null) {
      actualQuery.putAll(query);
    }
    queryParameterEncoder.jsonEncodeQueryParameter(actualQuery, "filters");
    return images(
        GroovyTruth.asBoolean(actualQuery.getOrDefault("all", false)),
        (String) actualQuery.get("filters"),
        GroovyTruth.asBoolean(actualQuery.get("digests")));
  }

  @Override
  public EngineResponseContent<List<ImageSummary>> images() {
    return images(false, null, null);
  }

  public EngineResponseContent<List<ImageSummary>> images(Boolean all) {
    return images(all, null, null);
  }

  public EngineResponseContent<List<ImageSummary>> images(Boolean all, String filters) {
    return images(all, filters, null);
  }

  @Override
  public EngineResponseContent<List<ImageSummary>> images(Boolean all, String filters, Boolean digests) {
    log.info("docker images");
    List<ImageSummary> imageList = client.getImageApi().imageList(all, filters, digests);
    return new EngineResponseContent<>(imageList);
  }

  /**
   * @see #pruneImages(String)
   * @deprecated use {@link #pruneImages(String)}
   */
  @Deprecated
  @Override
  public EngineResponseContent<ImagePruneResponse> pruneImages(Map<String, Object> query) {
    Map<String, Object> actualQuery = new HashMap<>();
    if (query != null) {
      actualQuery.putAll(query);
    }
    queryParameterEncoder.jsonEncodeQueryParameter(actualQuery, "filters");
    return pruneImages((String) actualQuery.get("filters"));
  }

  @Override
  public EngineResponseContent<ImagePruneResponse> pruneImages() {
    return pruneImages((String) null);
  }

  @Override
  public EngineResponseContent<ImagePruneResponse> pruneImages(String filters) {
    log.info("docker image prune");
    ImagePruneResponse imagePrune = client.getImageApi().imagePrune(filters);
    return new EngineResponseContent<>(imagePrune);
  }

  @Override
  public void pull(StreamCallback<CreateImageInfo> callback, Duration timeout, String imageName) {
    pull(callback, timeout, imageName, "", ".");
  }

  @Override
  public void pull(StreamCallback<CreateImageInfo> callback, Duration timeout, String imageName, String tag) {
    pull(callback, timeout, imageName, tag, ".");
  }

  @Override
  public void pull(StreamCallback<CreateImageInfo> callback, Duration timeout,
                   String imageName, String tag, String authBase64Encoded) {
    log.info("docker pull '{}:{}'", imageName, tag);

    ErrorDetectingCallback<CreateImageInfo> actualCallback = new ErrorDetectingCallback<>("Pull", callback, CreateImageInfo::getErrorDetail);
    client.getImageApi().imageCreate(
        imageName,
        null,
        null,
        isEmpty(tag) ? "" : tag,
        null,
        authBase64Encoded,
        null,
        null,
        null,
        actualCallback,
        toMillis(timeout)
    );
    actualCallback.throwOnErrors();
  }

  @Override
  public void importUrl(StreamCallback<CreateImageInfo> callback, Duration timeout, String url) {
    importUrl(callback, timeout, url, "", "");
  }

  @Override
  public void importUrl(StreamCallback<CreateImageInfo> callback, Duration timeout, String url, String repository) {
    importUrl(callback, timeout, url, repository, "");
  }

  @Override
  public void importUrl(StreamCallback<CreateImageInfo> callback, Duration timeout,
                        String url, String repository, String tag) {
    log.info("docker import '{}' into {}:{}", url, repository, tag);

    ErrorDetectingCallback<CreateImageInfo> actualCallback = new ErrorDetectingCallback<>("Import", callback, CreateImageInfo::getErrorDetail);
    client.getImageApi().imageCreate(
        null,
        url,
        isEmpty(repository) ? "" : repository,
        isEmpty(tag) ? "" : tag,
        null,
        null,
        null,
        null,
        null,
        actualCallback,
        toMillis(timeout)
    );
    actualCallback.throwOnErrors();
  }

  @Override
  public void importStream(StreamCallback<CreateImageInfo> callback, Duration timeout, InputStream stream) {
    importStream(callback, timeout, stream, "", "");
  }

  @Override
  public void importStream(StreamCallback<CreateImageInfo> callback, Duration timeout, InputStream stream, String repository) {
    importStream(callback, timeout, stream, repository, "");
  }

  @Override
  public void importStream(StreamCallback<CreateImageInfo> callback, Duration timeout,
                           InputStream stream, String repository, String tag) {
    log.info("docker import stream into {}:{}", repository, tag);

    ErrorDetectingCallback<CreateImageInfo> actualCallback = new ErrorDetectingCallback<>("Import", callback, CreateImageInfo::getErrorDetail);
    client.getImageApi().imageCreate(
        null,
        "-",
        isEmpty(repository) ? "" : repository,
        isEmpty(tag) ? "" : tag,
        null,
        null,
        null,
        null,
        stream,
        actualCallback,
        toMillis(timeout)
    );
    actualCallback.throwOnErrors();
  }

  @Override
  public void push(String imageName) {
    push(null, null, imageName, ".", "");
  }

  @Override
  public void push(String imageName, String authBase64Encoded) {
    push(null, null, imageName, authBase64Encoded, "");
  }

  @Override
  public void push(String imageName, String authBase64Encoded, String registry) {
    push(null, null, imageName, authBase64Encoded, registry);
  }

  @Override
  public void push(StreamCallback<PushImageInfo> callback, Duration timeout, String imageName) {
    push(callback, timeout, imageName, ".", "");
  }

  @Override
  public void push(StreamCallback<PushImageInfo> callback, Duration timeout, String imageName, String authBase64Encoded) {
    push(callback, timeout, imageName, authBase64Encoded, "");
  }

  @Override
  public void push(StreamCallback<PushImageInfo> callback, Duration timeout, String imageName, String authBase64Encoded, String registry) {
    log.info("docker push '{}'", imageName);

    String actualImageName = imageName;
    if (!isEmpty(registry)) {
      actualImageName = registry + "/" + imageName;
      tag(imageName, actualImageName);
    }
    RepositoryAndTag repoAndTag = repositoryTagParser.parseRepositoryTag(actualImageName);

    ErrorDetectingCallback<PushImageInfo> actualCallback = new ErrorDetectingCallback<>("Push", callback, PushImageInfo::getErrorDetail);
    client.getImageApi().imagePush(repoAndTag.repo,
        isEmpty(authBase64Encoded) ? "." : authBase64Encoded,
        repoAndTag.tag,
        actualCallback,
        toMillis(timeout));
    actualCallback.throwOnErrors();
  }

  @Override
  public EngineResponseContent<List<ImageDeleteResponseItem>> rmi(String imageId) {
    log.info("docker rmi");
    List<ImageDeleteResponseItem> imageDelete = client.getImageApi().imageDelete(imageId, null, null);
    return new EngineResponseContent<>(imageDelete);
  }

  @Override
  public EngineResponseContent<InputStream> save(List<String> images) {
    log.info("docker save");
    InputStream savedImages = client.getImageApi().imageGetAll(images);
    return new EngineResponseContent<>(savedImages);
  }

  @Override
  public void tag(String imageId, String repository) {
    log.info("docker tag");
    RepositoryAndTag repoAndTag = repositoryTagParser.parseRepositoryTag(repository);
    client.getImageApi().imageTag(imageId, repoAndTag.repo, repoAndTag.tag);
  }

  @Override
  public String findImageId(String imageName) {
    return findImageId(imageName, "");
  }

  @Override
  public String findImageId(String imageName, String tag) {
    boolean isDigest = imageName.contains("@");
    List<ImageSummary> images = images(false, null, isDigest ? Boolean.TRUE : null).getContent();
    Map<String, String> imageIdsByRepoDigest = new LinkedHashMap<>();
    Map<String, String> imageIdsByName = new LinkedHashMap<>();
    if (images != null) {
      for (ImageSummary image : images) {
        if (image.getRepoDigests() != null) {
          for (String repoDigest : image.getRepoDigests()) {
            imageIdsByRepoDigest.put(repoDigest, image.getId());
          }
        }
        if (image.getRepoTags() != null) {
          for (String repoTag : image.getRepoTags()) {
            imageIdsByName.put(repoTag, image.getId());
          }
        }
      }
    }

    if (isDigest) {
      String imageId = imageIdsByRepoDigest.get(imageName);
      if (!isEmpty(imageId)) {
        return imageId;
      }
      log.warn("couldn't find imageId for `{}` via `docker images`", imageName);
      return imageName;
    } else {
      String canonicalImageName = imageName + ":" + (isEmpty(tag) ? "latest" : tag);
      String imageId = imageIdsByName.get(canonicalImageName);
      if (!isEmpty(imageId)) {
        return imageId;
      }
      log.warn("couldn't find imageId for `{}` via `docker images`", canonicalImageName);
      return canonicalImageName;
    }
  }
}
