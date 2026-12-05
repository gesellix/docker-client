package de.gesellix.docker.client.authentication;

import com.google.re2j.Matcher;
import com.google.re2j.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Grammar (https://github.com/distribution/distribution/blob/main/reference/reference.go)
 * <p>
 * reference                       := name [ ":" tag ] [ "@" digest ]
 * name                            := [domain '/'] path-component ['/' path-component]*
 * domain                          := domain-component ['.' domain-component]* [':' port-number]
 * domain-component                := /([a-zA-Z0-9]|[a-zA-Z0-9][a-zA-Z0-9-]*[a-zA-Z0-9])/
 * port-number                     := /[0-9]+/
 * path-component                  := alpha-numeric [separator alpha-numeric]*
 * alpha-numeric                   := /[a-z0-9]+/
 * separator                       := /[_.]|__|[-]*{@literal /}//
 * tag                             := /[\w][\w.-]{0,127}/
 * <p>
 * digest                          := digest-algorithm ":" digest-hex
 * digest-algorithm                := digest-algorithm-component [ digest-algorithm-separator digest-algorithm-component ]*
 * digest-algorithm-separator      := /[+.-_]/
 * digest-algorithm-component      := /[A-Za-z][A-Za-z0-9]*{@literal /}
 * digest-hex                      := /[0-9a-fA-F]{32,}/ ; At least 128 bit digest value
 * <p>
 * identifier                      := /[a-f0-9]{64}/
 * short-identifier                := /[a-f0-9]{6,64}/
 */
public class ReferenceParser {

  private final Logger log = LoggerFactory.getLogger(ReferenceParser.class);

  private String domainComponentRegexp = "(?:[a-zA-Z0-9]|[a-zA-Z0-9][a-zA-Z0-9-]*[a-zA-Z0-9])";

  private String separatorRegexp = "(?:[._]|__|[-]*)";

  private String nameComponentRegexp = "[a-z0-9]+(?:(?:" + separatorRegexp + "[a-z0-9]+)+)?";

  private String DomainRegexp = domainComponentRegexp + "(?:(?:\\." + domainComponentRegexp + ")+)?(?::[0-9]+)?";

  private String NameRegexp = "(?:" + DomainRegexp + "/)?" + nameComponentRegexp + "(?:(?:/" + nameComponentRegexp + ")+)?";

  private String TagRegexp = "[\\w][\\w.-]{0,127}";

  private String DigestRegexp = "[A-Za-z][A-Za-z0-9]*(?:[-_+.][A-Za-z][A-Za-z0-9]*)*[:][[:xdigit:]]{32,}";

  private String ReferenceRegexp = "^(" + NameRegexp + ")(?::(" + TagRegexp + "))?(?:@(" + DigestRegexp + "))?$";

  private String anchoredNameRegexp = "^(?:(" + DomainRegexp + ")/)?(" + nameComponentRegexp + "(?:(?:/" + nameComponentRegexp + ")+)?)$";

  private int NameTotalLengthMax = 255;

  // why not DigestRegex from above?!
  private String DigestRegexp2 = "[a-zA-Z\\d-_+.]+:[a-fA-F\\d]+";
  private String DigestRegexpAnchored = "^" + DigestRegexp2 + "$";

  private List<String> knownAlgorithms = new ArrayList<>(Arrays.asList(
      "SHA256",
      "SHA384",
      "SHA512"
  ));

  private Map<String, Integer> algorithmDigestSizes = new LinkedHashMap<>();

  {
    algorithmDigestSizes.put("SHA256", 32);
    algorithmDigestSizes.put("SHA384", 48);
    algorithmDigestSizes.put("SHA512", 64);
  }

  private static boolean isEmpty(String s) {
    return s == null || s.isEmpty();
  }

  /**
   * Parse parses s and returns a syntactically valid Reference.
   * NOTE: Parse will not handle short digests.
   *
   * @return the digest (String) for digest-only references, otherwise a Map
   * with "repo" (Map with "domain" and "path"), and optionally "tag" and "digest".
   */
  public Object parse(String s) {
    if (isEmpty(s)) {
      throw new IllegalArgumentException("repository name must have at least one component");
    }

    Pattern referencePattern = Pattern.compile(ReferenceRegexp);
    Matcher referenceMatcher = referencePattern.matcher(s);
    if (!referenceMatcher.matches()) {
      if (referencePattern.matches(s.toLowerCase())) {
        throw new IllegalArgumentException("repository name must be lowercase");
      }
      throw new IllegalArgumentException("invalid reference format");
    }

    log.debug("referenceMatcher.groupCount(): {}", referenceMatcher.groupCount());
    if (referenceMatcher.group(1).length() > NameTotalLengthMax) {
      throw new IllegalArgumentException("repository name must not be more than " + NameTotalLengthMax + " characters");
    }

    Map<String, Object> repo = new LinkedHashMap<>();
    repo.put("domain", "");
    repo.put("path", "");
    log.debug("anchoredNameRegexp: {}", anchoredNameRegexp);
    Pattern anchoredNamePattern = Pattern.compile(anchoredNameRegexp);
    Matcher anchoredNameMatcher = anchoredNamePattern.matcher(referenceMatcher.group(1));

    boolean anchoredNameMatches = anchoredNameMatcher.matches();
    log.debug("anchoredNameMatcher.matches({}): {}", referenceMatcher.group(1), anchoredNameMatches);
    log.debug("anchoredNameMatcher.groupCount(): {}", anchoredNameMatcher.groupCount());

    if (anchoredNameMatcher.matches()
        && anchoredNameMatcher.groupCount() >= 2
        && anchoredNameMatcher.group(2) != null) {
      String domain = anchoredNameMatcher.group(1);
      repo.put("domain", isEmpty(domain) ? "" : domain);
      repo.put("path", anchoredNameMatcher.group(2));
    } else {
      repo.put("domain", "");
      repo.put("path", anchoredNameMatcher.group(1));
    }

    Map<String, Object> ref = new LinkedHashMap<>();
    ref.put("repo", repo);
    ref.put("tag", referenceMatcher.group(2));
    ref.put("digest", "");
    if (referenceMatcher.group(3) != null) {
      ValidateDigest(referenceMatcher.group(3));
      ref.put("digest", referenceMatcher.group(3));
    }

    Object r = getBestReferenceType(ref);
    if (r == null || (r instanceof String && ((String) r).isEmpty())) {
      throw new IllegalArgumentException("repository name must have at least one component");
    }
    return r;
  }

  @SuppressWarnings("rawtypes")
  public String RepoName(Map repo) {
    return "".equals(repo.get("domain")) ? (String) repo.get("path") : repo.get("domain") + "/" + repo.get("path");
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  public Object getBestReferenceType(Map ref) {
    String digest = (String) ref.get("digest");
    String tag = (String) ref.get("tag");
    if (isEmpty(RepoName((Map) ref.get("repo")))) {
      // Allow digest only references
      if (!isEmpty(digest)) {
        log.debug("--> digest");
        return digest;
      }
      log.debug("--> null (no name, no digest)");
      return null;
    }
    if (isEmpty(tag)) {
      if (!isEmpty(digest)) {
        log.debug("--> repo + digest");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("repo", ref.get("repo"));
        result.put("digest", digest);
        return result;
      }
      log.debug("--> repo");
      return ref.get("repo");
    }
    if (isEmpty(digest)) {
      log.debug("--> repo + tag");
      Map<String, Object> result = new LinkedHashMap<>();
      result.put("repo", ref.get("repo"));
      result.put("tag", tag);
      return result;
    }
    log.debug("--> ref");
    return ref;
  }

  public void ValidateDigest(String s) {
    int i = s.indexOf(':');

    // validate i then run through regexp
    if (i < 0 || i + 1 == s.length() || !s.matches(DigestRegexpAnchored)) {
      throw new IllegalArgumentException("invalid checksum digest format");
    }

    String algorithm = s.substring(0, i).toUpperCase();
    if (!knownAlgorithms.contains(algorithm)) {
      throw new IllegalArgumentException("unsupported digest algorithm");
    }

    // Digests much always be hex-encoded, ensuring that their hex portion will always be size*2
    if (algorithmDigestSizes.get(algorithm) * 2 != s.substring(i + 1).length()) {
      throw new IllegalArgumentException("invalid checksum digest length");
    }
  }

  public String getDomainComponentRegexp() {
    return domainComponentRegexp;
  }

  public void setDomainComponentRegexp(String domainComponentRegexp) {
    this.domainComponentRegexp = domainComponentRegexp;
  }

  public String getSeparatorRegexp() {
    return separatorRegexp;
  }

  public void setSeparatorRegexp(String separatorRegexp) {
    this.separatorRegexp = separatorRegexp;
  }

  public String getNameComponentRegexp() {
    return nameComponentRegexp;
  }

  public void setNameComponentRegexp(String nameComponentRegexp) {
    this.nameComponentRegexp = nameComponentRegexp;
  }

  public String getDomainRegexp() {
    return DomainRegexp;
  }

  public void setDomainRegexp(String domainRegexp) {
    this.DomainRegexp = domainRegexp;
  }

  public String getNameRegexp() {
    return NameRegexp;
  }

  public void setNameRegexp(String nameRegexp) {
    this.NameRegexp = nameRegexp;
  }

  public String getTagRegexp() {
    return TagRegexp;
  }

  public void setTagRegexp(String tagRegexp) {
    this.TagRegexp = tagRegexp;
  }

  public String getDigestRegexp() {
    return DigestRegexp;
  }

  public void setDigestRegexp(String digestRegexp) {
    this.DigestRegexp = digestRegexp;
  }

  public String getReferenceRegexp() {
    return ReferenceRegexp;
  }

  public void setReferenceRegexp(String referenceRegexp) {
    this.ReferenceRegexp = referenceRegexp;
  }

  public String getAnchoredNameRegexp() {
    return anchoredNameRegexp;
  }

  public void setAnchoredNameRegexp(String anchoredNameRegexp) {
    this.anchoredNameRegexp = anchoredNameRegexp;
  }

  public int getNameTotalLengthMax() {
    return NameTotalLengthMax;
  }

  public void setNameTotalLengthMax(int nameTotalLengthMax) {
    this.NameTotalLengthMax = nameTotalLengthMax;
  }

  public String getDigestRegexp2() {
    return DigestRegexp2;
  }

  public void setDigestRegexp2(String digestRegexp2) {
    this.DigestRegexp2 = digestRegexp2;
  }

  public String getDigestRegexpAnchored() {
    return DigestRegexpAnchored;
  }

  public void setDigestRegexpAnchored(String digestRegexpAnchored) {
    this.DigestRegexpAnchored = digestRegexpAnchored;
  }

  public List<String> getKnownAlgorithms() {
    return knownAlgorithms;
  }

  public void setKnownAlgorithms(List<String> knownAlgorithms) {
    this.knownAlgorithms = knownAlgorithms;
  }

  public Map<String, Integer> getAlgorithmDigestSizes() {
    return algorithmDigestSizes;
  }

  public void setAlgorithmDigestSizes(Map<String, Integer> algorithmDigestSizes) {
    this.algorithmDigestSizes = algorithmDigestSizes;
  }
}
