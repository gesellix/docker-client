package de.gesellix.docker.client.service;

import de.gesellix.docker.remote.api.Service;

/**
 * Thrown when waiting for a service to converge fails: the update or its rollback was paused,
 * the service didn't converge in time, or its mode isn't supported.
 */
public class ServiceConvergenceException extends RuntimeException {

  private final Service service;

  public ServiceConvergenceException(String message, Service service) {
    super(message);
    this.service = service;
  }

  /**
   * @return the service as last inspected, or {@code null} if it wasn't inspected
   */
  public Service getService() {
    return service;
  }
}
