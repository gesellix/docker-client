package de.gesellix.docker.client.image;

import de.gesellix.docker.client.DockerStreamException;
import de.gesellix.docker.remote.api.ErrorDetail;
import de.gesellix.docker.remote.api.core.Cancellable;
import de.gesellix.docker.remote.api.core.StreamCallback;
import okio.Sink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Passes every stream event on to the caller's callback (or logs it, without a callback),
 * and collects the errors the engine reports in the stream.
 */
final class ErrorDetectingCallback<T> implements StreamCallback<T> {

  private static final Logger log = LoggerFactory.getLogger(ErrorDetectingCallback.class);

  private final String operation;
  private final StreamCallback<T> delegate;
  private final Function<T, ErrorDetail> errorDetail;
  private final List<ErrorDetail> errors = new ArrayList<>();

  ErrorDetectingCallback(String operation, StreamCallback<T> delegate, Function<T, ErrorDetail> errorDetail) {
    this.operation = operation;
    this.delegate = delegate;
    this.errorDetail = errorDetail;
  }

  @Override
  public void onStarting(Cancellable cancellable) {
    if (delegate != null) {
      delegate.onStarting(cancellable);
    }
  }

  @Override
  public void attachInput(Sink sink) {
    if (delegate != null) {
      delegate.attachInput(sink);
    }
    else {
      StreamCallback.super.attachInput(sink);
    }
  }

  @Override
  public void onNext(T element) {
    if (element != null) {
      ErrorDetail error = errorDetail.apply(element);
      if (error != null) {
        errors.add(error);
      }
    }
    if (delegate != null) {
      delegate.onNext(element);
    }
    else {
      log.info("{}", element);
    }
  }

  @Override
  public void onFailed(Exception e) {
    if (delegate != null) {
      delegate.onFailed(e);
    }
    else {
      StreamCallback.super.onFailed(e);
    }
  }

  @Override
  public void onFinished() {
    if (delegate != null) {
      delegate.onFinished();
    }
  }

  /**
   * @throws DockerStreamException if the engine reported an error in the stream
   */
  void throwOnErrors() {
    if (!errors.isEmpty()) {
      errors.forEach(e -> log.error("{} error: code={}, message={}", operation, e.getCode(), e.getMessage()));
      throw new DockerStreamException(operation, new ArrayList<>(errors));
    }
  }
}
