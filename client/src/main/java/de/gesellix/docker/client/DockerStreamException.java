package de.gesellix.docker.client;

import de.gesellix.docker.remote.api.ErrorDetail;

import java.util.Collections;
import java.util.List;

/**
 * Thrown when the Docker engine reports an error in the response stream of an operation like build, pull or push.
 * <p>
 * The engine answers such requests with status 200 and reports failures, e.g. a failing {@code RUN} instruction,
 * only as an {@code errorDetail} in the stream. All reported errors are available via {@link #getErrors()}.
 */
public class DockerStreamException extends RuntimeException {

  private final List<ErrorDetail> errors;

  public DockerStreamException(String operation, List<ErrorDetail> errors) {
    super(operation + " failed: " + describe(errors));
    this.errors = Collections.unmodifiableList(errors);
  }

  /**
   * @return the errors reported by the engine, in the order of the stream, at least one
   */
  public List<ErrorDetail> getErrors() {
    return errors;
  }

  private static String describe(List<ErrorDetail> errors) {
    if (errors.isEmpty()) {
      return "unknown error";
    }
    ErrorDetail first = errors.get(0);
    return first.getMessage() != null ? first.getMessage() : String.valueOf(first);
  }
}
