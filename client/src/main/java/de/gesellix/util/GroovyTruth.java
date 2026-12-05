package de.gesellix.util;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.Map;

/**
 * Internal helper, not part of the supported API.
 * <p>
 * Reproduces Groovy's coercion of arbitrary values to {@link Boolean} ("Groovy truth"),
 * as it applied to the Map-based query parameters while the clients were implemented in Groovy.
 * For example, a non-empty String is {@code true} (even {@code "false"}), {@code 0} and {@code ""} are {@code false}.
 */
public final class GroovyTruth {

  private GroovyTruth() {
  }

  /**
   * @return {@code null} for {@code null}, otherwise the Groovy truth of the value.
   */
  public static Boolean asBoolean(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof Boolean) {
      return (Boolean) value;
    }
    if (value instanceof CharSequence) {
      return ((CharSequence) value).length() > 0;
    }
    if (value instanceof Number) {
      return ((Number) value).doubleValue() != 0;
    }
    if (value instanceof Character) {
      return (Character) value != 0;
    }
    if (value instanceof Collection) {
      return !((Collection<?>) value).isEmpty();
    }
    if (value instanceof Map) {
      return !((Map<?, ?>) value).isEmpty();
    }
    if (value.getClass().isArray()) {
      return Array.getLength(value) > 0;
    }
    return true;
  }
}
