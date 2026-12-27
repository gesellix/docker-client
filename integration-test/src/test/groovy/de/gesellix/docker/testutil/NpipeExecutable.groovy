package de.gesellix.docker.testutil

import de.gesellix.docker.client.DockerClient
import de.gesellix.docker.client.container.ArchiveUtil
import de.gesellix.docker.remote.api.ContainerCreateRequest
import groovy.util.logging.Slf4j

import java.nio.file.Files

/**
 * Extracts the npipe.exe test server (see https://github.com/docker-client/test-images) from its image.
 */
@Slf4j
class NpipeExecutable {

  static final String IMAGE = "ghcr.io/docker-client/test-image:1.0.0"

  File createNpipeExe(DockerClient docker) {
    // A unique container name and target directory per call: leftovers of an aborted run
    // (a container named "npipe", a still running npipe.exe locking its file) must not affect the next run.
    String containerName = "npipe-${UUID.randomUUID()}"
    File targetDir = Files.createTempDirectory("npipe").toFile()
    targetDir.deleteOnExit()
    File npipeExe = new File(targetDir, "npipe.exe")
    npipeExe.deleteOnExit()

    docker.createContainer(new ContainerCreateRequest().tap { image = IMAGE }, containerName)
    try {
      InputStream archive = docker.getArchive(containerName, "/npipe.exe").content
      try {
        new ArchiveUtil().copySingleTarEntry(archive, "/npipe.exe", new FileOutputStream(npipeExe))
      }
      finally {
        // An unconsumed archive response keeps the container locked on the daemon side,
        // which makes the following `docker rm` block until the connection gets closed.
        archive.close()
      }
    }
    finally {
      try {
        docker.rm(containerName)
      }
      catch (Exception e) {
        log.warn("failed to remove container ${containerName}", e)
      }
    }
    return npipeExe
  }
}
