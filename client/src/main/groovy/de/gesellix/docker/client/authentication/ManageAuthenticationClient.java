package de.gesellix.docker.client.authentication;

import com.squareup.moshi.Moshi;
import de.gesellix.docker.authentication.AuthConfig;
import de.gesellix.docker.authentication.AuthConfigReader;
import de.gesellix.docker.authentication.CredsStore;
import de.gesellix.docker.client.EngineResponseContent;
import de.gesellix.docker.engine.DockerConfigReader;
import de.gesellix.docker.remote.api.AuthResponse;
import de.gesellix.docker.remote.api.EngineApiClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ManageAuthenticationClient implements ManageAuthentication {

  private final Logger log = LoggerFactory.getLogger(ManageAuthenticationClient.class);

  private DockerConfigReader dockerConfigReader;
  private AuthConfigReader authConfigReader;
  private EngineApiClient client;

  private final RegistryElection registryElection;

  private final Moshi moshi = new Moshi.Builder().build();

  private final String legacyDefaultDomain = "index.docker.io";
  private final String defaultDomain = "docker.io";
  private final String officialRepoName = "library";

  public ManageAuthenticationClient(EngineApiClient client, AuthConfigReader authConfigReader, DockerConfigReader dockerConfigReader) {
    this.client = client;
    this.authConfigReader = authConfigReader;
    this.dockerConfigReader = dockerConfigReader;
    this.registryElection = new RegistryElection(authConfigReader);
  }

  @Override
  public Map<String, AuthConfig> getAllAuthConfigs() {
    return getAllAuthConfigs(null);
  }

  @Override
  public Map<String, AuthConfig> getAllAuthConfigs(File dockerCfg) {
    Map<String, Object> parsedDockerCfg = dockerConfigReader.readDockerConfigFile(dockerCfg);
    if (parsedDockerCfg == null || parsedDockerCfg.isEmpty()) {
      return new HashMap<>();
    }

    CredsStore credsStore = authConfigReader.getCredentialsStore(parsedDockerCfg);
    return credsStore.getAuthConfigs();
  }

  @Override
  public AuthConfig readDefaultAuthConfig() {
    return authConfigReader.readDefaultAuthConfig();
  }

  @Override
  public AuthConfig readAuthConfig(String hostname, File dockerCfg) {
    return authConfigReader.readAuthConfig(hostname, dockerCfg);
  }

  @Override
  public String encodeAuthConfig(AuthConfig authConfig) {
    log.debug("encode authConfig for {}@{}", authConfig.getUsername(), authConfig.getServeraddress());
    String json = moshi.adapter(AuthConfig.class).toJson(authConfig);
    // platform charset, as in the former implementation (Groovy's String.bytes)
    return Base64.getEncoder().encodeToString(json.getBytes());
  }

  @Override
  public String encodeAuthConfigs(Map<String, AuthConfig> authConfigs) {
    log.debug("encode authConfigs for {}", authConfigs.keySet());
    String json = moshi.adapter(Map.class).toJson(authConfigs);
    // platform charset, as in the former implementation (Groovy's String.bytes)
    return Base64.getEncoder().encodeToString(json.getBytes());
  }

  @Override
  public EngineResponseContent<AuthResponse> auth(de.gesellix.docker.remote.api.AuthConfig authDetails) {
    log.info("docker login");
    AuthResponse systemAuth = client.getSystemApi().systemAuth(authDetails);
    return new EngineResponseContent<>(systemAuth);
  }

  @Override
  public String retrieveEncodedAuthTokenForImage(String image) {
    AuthConfig authConfig = resolveAuthConfigForImage(image);
    return encodeAuthConfig(authConfig);
  }

  @Override
  @SuppressWarnings("unchecked")
  public AuthConfig resolveAuthConfigForImage(String image) {
    // Kept as in the former implementation, although it looks like a bug:
    // this matches the regex text against `image` as pattern, so it never rejects a 64-byte hex string.
    if ("^([a-f0-9]{64})$".matches(image)) {
      throw new IllegalArgumentException("invalid repository name (" + image + "), cannot specify 64-byte hexadecimal strings");
    }
    List<String> domainAndRemainder = (List<String>) splitDockerDomain(image);
    String domain = domainAndRemainder.get(0);
    String remainder = domainAndRemainder.get(1);

    String remoteName;
    if (remainder.contains(":")) {
      remoteName = remainder.substring(0, remainder.indexOf(':'));
    } else {
      remoteName = remainder;
    }
    if (!remoteName.toLowerCase().equals(remoteName)) {
      throw new IllegalArgumentException("invalid reference format: repository name must be lowercase");
    }

    Map<String, Object> ref = (Map<String, Object>) new ReferenceParser().parse(domain + "/" + remainder);

    // expect [domain: "...", path: "..."]
    Map<String, Object> namedRef = getNamed(ref);

    String indexName = validateIndexName((String) namedRef.get("domain"));
    boolean official = indexName.equals(defaultDomain);
    return registryElection.resolveAuthConfig(indexName, official);
  }

  public String validateIndexName(String val) {
    if (legacyDefaultDomain.equals(val)) {
      val = defaultDomain;
    }
    if (val.startsWith("-") || val.endsWith("-")) {
      throw new IllegalStateException("Invalid index name (" + val + "). Cannot begin or end with a hyphen.");
    }
    return val;
  }

  /**
   * A named repository has both domain and path components.
   */
  @SuppressWarnings("unchecked")
  public Map<String, Object> getNamed(Map<String, Object> ref) {
    if (isTruthy(ref.get("domain"))) {
      return ref;
    }
    Object repo = ref.get("repo");
    if (repo instanceof Map && !((Map<?, ?>) repo).isEmpty() && isTruthy(((Map<String, Object>) repo).get("domain"))) {
      return (Map<String, Object>) repo;
    }
    throw new IllegalStateException("reference " + ref + " has no name");
  }

  private static boolean isTruthy(Object value) {
    return value != null && !(value instanceof String && ((String) value).isEmpty());
  }

  /**
   * splitDockerDomain splits a repository name to domain and remotename string.
   * If no valid domain is found, the default domain is used. Repository name
   * needs to be already validated before.
   *
   * @return a List with two Strings: the domain and the remainder.
   */
  public Object splitDockerDomain(String name) {
    String domain;
    String remainder;

    int i = name.indexOf('/');
    if (i == -1 || (!containsAny(name.substring(0, i), ".:") && !name.substring(0, i).equals("localhost"))) {
      domain = defaultDomain;
      remainder = name;
    } else {
      domain = name.substring(0, i);
      remainder = name.substring(i + 1);
    }
    if (domain.equals(legacyDefaultDomain)) {
      domain = defaultDomain;
    }
    if (domain.equals(defaultDomain) && !remainder.contains("/")) {
      remainder = officialRepoName + "/" + remainder;
    }
    return new ArrayList<>(Arrays.asList(domain, remainder));
  }

  private static boolean containsAny(String haystack, String needles) {
    for (char needle : needles.toCharArray()) {
      if (haystack.indexOf(needle) >= 0) {
        return true;
      }
    }
    return false;
  }

  public String getLegacyDefaultDomain() {
    return legacyDefaultDomain;
  }

  public String getDefaultDomain() {
    return defaultDomain;
  }

  public String getOfficialRepoName() {
    return officialRepoName;
  }

  public DockerConfigReader getDockerConfigReader() {
    return dockerConfigReader;
  }

  public void setDockerConfigReader(DockerConfigReader dockerConfigReader) {
    this.dockerConfigReader = dockerConfigReader;
  }

  /**
   * Note: the RegistryElection keeps using the AuthConfigReader passed to the constructor.
   */
  public AuthConfigReader getAuthConfigReader() {
    return authConfigReader;
  }

  public void setAuthConfigReader(AuthConfigReader authConfigReader) {
    this.authConfigReader = authConfigReader;
  }

  public EngineApiClient getClient() {
    return client;
  }

  public void setClient(EngineApiClient client) {
    this.client = client;
  }
}
