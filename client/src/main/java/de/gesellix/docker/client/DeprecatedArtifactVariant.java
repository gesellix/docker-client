package de.gesellix.docker.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Logs a deprecation warning once, when this library has been loaded from a deprecated artifact variant
 * (e.g. the {@code -groovy-4} versions). Those variants contain the same classes plus a marker resource.
 */
final class DeprecatedArtifactVariant {

  static final String MARKER = "META-INF/de.gesellix/docker-client/deprecated-variant.properties";

  private static final Logger log = LoggerFactory.getLogger(DeprecatedArtifactVariant.class);

  private static final AtomicBoolean checked = new AtomicBoolean(false);

  private DeprecatedArtifactVariant() {
  }

  static void warnOnce() {
    if (checked.compareAndSet(false, true)) {
      String message = message(DeprecatedArtifactVariant.class.getClassLoader());
      if (message != null) {
        log.warn(message);
      }
    }
  }

  /**
   * @return the deprecation message, or {@code null} when the marker resource can't be found.
   */
  static String message(ClassLoader classLoader) {
    URL marker = classLoader == null ? null : classLoader.getResource(MARKER);
    if (marker == null) {
      return null;
    }
    String fallback = "This variant of de.gesellix:docker-client is deprecated, please use the version without suffix.";
    Properties properties = new Properties();
    try (InputStream in = marker.openStream()) {
      properties.load(in);
    } catch (IOException e) {
      return fallback;
    }
    return properties.getProperty("message", fallback);
  }
}
