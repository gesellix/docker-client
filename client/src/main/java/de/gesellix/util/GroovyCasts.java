package de.gesellix.util;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Internal helper, not part of the supported API.
 * <p>
 * Reproduces Groovy's {@code value as T} casts for the Map-based parameters,
 * as they applied while the clients were implemented in Groovy.
 * See {@link GroovyTruth} for {@code as Boolean}.
 */
public final class GroovyCasts {

  private GroovyCasts() {
  }

  /**
   * {@code value as String}: Maps, Collections and arrays are rendered like Groovy does
   * (e.g. {@code [a:1]} and {@code [x, y]}), other values via {@code toString()}.
   */
  public static String asString(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof CharSequence) {
      return value.toString();
    }
    return format(value);
  }

  private static String format(Object value) {
    if (value == null) {
      return "null";
    }
    if (value instanceof Map) {
      Map<?, ?> map = (Map<?, ?>) value;
      if (map.isEmpty()) {
        return "[:]";
      }
      StringBuilder sb = new StringBuilder("[");
      boolean first = true;
      for (Map.Entry<?, ?> entry : map.entrySet()) {
        if (!first) {
          sb.append(", ");
        }
        first = false;
        sb.append(entry.getKey() == map ? "(this Map)" : format(entry.getKey()));
        sb.append(':');
        sb.append(entry.getValue() == map ? "(this Map)" : format(entry.getValue()));
      }
      return sb.append(']').toString();
    }
    if (value instanceof Collection) {
      StringBuilder sb = new StringBuilder("[");
      boolean first = true;
      for (Object item : (Collection<?>) value) {
        if (!first) {
          sb.append(", ");
        }
        first = false;
        sb.append(item == value ? "(this Collection)" : format(item));
      }
      return sb.append(']').toString();
    }
    if (value.getClass().isArray() && !(value instanceof char[])) {
      StringBuilder sb = new StringBuilder("[");
      for (int i = 0; i < Array.getLength(value); i++) {
        if (i > 0) {
          sb.append(", ");
        }
        sb.append(format(Array.get(value, i)));
      }
      return sb.append(']').toString();
    }
    if (value instanceof char[]) {
      return new String((char[]) value);
    }
    return value.toString();
  }

  /**
   * {@code value as Integer}: numbers are truncated, Strings are parsed (after trimming).
   */
  public static Integer asInteger(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof Integer) {
      return (Integer) value;
    }
    if (value instanceof Number) {
      return ((Number) value).intValue();
    }
    if (value instanceof Character) {
      return (int) (Character) value;
    }
    if (value instanceof CharSequence) {
      return Integer.valueOf(value.toString().trim());
    }
    throw new ClassCastException("Cannot cast object '" + value + "' with class '" + value.getClass().getName() + "' to class 'java.lang.Integer'");
  }

  /**
   * {@code value as List}: Lists are returned as they are, other Collections and arrays are copied,
   * a String becomes the List of its characters (as Strings).
   */
  @SuppressWarnings("rawtypes")
  public static List asList(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof List) {
      return (List) value;
    }
    List<Object> result = new ArrayList<>();
    if (value instanceof Collection) {
      result.addAll((Collection<?>) value);
      return result;
    }
    if (value.getClass().isArray()) {
      for (int i = 0; i < Array.getLength(value); i++) {
        result.add(Array.get(value, i));
      }
      return result;
    }
    if (value instanceof CharSequence) {
      String s = value.toString();
      for (int i = 0; i < s.length(); i++) {
        result.add(String.valueOf(s.charAt(i)));
      }
      return result;
    }
    throw new ClassCastException("Cannot cast object '" + value + "' with class '" + value.getClass().getName() + "' to class 'java.util.List'");
  }

  /**
   * {@code value as Map}: only Maps (and {@code null}) are accepted.
   */
  @SuppressWarnings("rawtypes")
  public static Map asMap(Object value) {
    if (value == null || value instanceof Map) {
      return (Map) value;
    }
    throw new ClassCastException("Cannot cast object '" + value + "' with class '" + value.getClass().getName() + "' to class 'java.util.Map'");
  }
}
