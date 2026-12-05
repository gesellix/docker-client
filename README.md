[![Build Status](https://img.shields.io/github/actions/workflow/status/gesellix/docker-client/cd.yml?branch=main&style=for-the-badge)](https://github.com/gesellix/docker-client/actions)
[![Latest release](https://img.shields.io/github/v/release/gesellix/docker-client?label=release&style=for-the-badge)](https://central.sonatype.com/artifact/de.gesellix/docker-client)
[![API Coverage](https://img.shields.io/static/v1?label=API%20Coverage%20(v1.52)&message=89%2F107%20endpoints&color=blue&style=for-the-badge)](https://github.com/gesellix/docker-client/blob/main/supported-api.md)

# Docker Client

A Docker HTTP client for the Java VM.

The library is written in Java and doesn't depend on Groovy, so it works with any Groovy version, or without Groovy.
 Earlier releases were written in Groovy and had a second variant per release for Groovy 4, with the version suffix
 `-groovy-4`. Those versions are deprecated: please use the version without suffix.

This client library aims at supporting all existing [Docker api endpoints](https://docs.docker.com/engine/api/),
 which effectively allows to use it in place of the official Docker client binary.

See the [supported-api.md](https://github.com/gesellix/docker-client/blob/main/supported-api.md)
 for details about the current api coverage.

All platforms are natively supported, which includes:
- [Docker Engine](https://docs.docker.com/engine/install/) on Linux,
- [Docker Desktop](https://docs.docker.com/desktop/) on macOS, Windows and Linux,
- and remote engines via TCP (with TLS), or via Docker contexts.

Docker Machine and Docker Toolbox are discontinued and no longer tested.

Consider the client as a thin wrapper to perform HTTP requests, minimizing the need to manually configure
 TLS or auth encoding in your code. Most commonly known environment variables will work as expected,
 e.g. `DOCKER_HOST`, `DOCKER_TLS_VERIFY`, or `DOCKER_CERT_PATH`.
 Due to its thin layer this client might feel a bit less convenient, though,
 while it gives you a bit more freedom to access the engine api and some less popular endpoints.

The client also includes [Docker Compose version 3](https://docs.docker.com/compose/compose-file/) support
 as part of the `docker stack --compose ...` command.
 See the [docker stack deploy docs](https://docs.docker.com/engine/reference/commandline/stack_deploy/) for details.

## Plain Usage

The library requires Java 17 or newer.

For use in Gradle, ensure that you declared Maven Central as repository:

    repositories {
      mavenCentral()
    }

Then, you need to add the dependency, but please ensure to use the [latest version](https://central.sonatype.com/artifact/de.gesellix/docker-client)
 (versions look like `2.0.202612051242`; the versions with a `-groovy-4` suffix are deprecated):

    dependencies {
      implementation("de.gesellix:docker-client:2.0.202612051242")
    }

Please use a fixed version: dynamic versions like `latest.release` or `+` resolve to an old version, because Maven and
 Gradle sort the date based versions used until March 2026 (e.g. `2026-03-11T08-30-00`) higher than the current ones.

For Maven:

    <dependency>
      <groupId>de.gesellix</groupId>
      <artifactId>docker-client</artifactId>
      <version>2.0.202612051242</version>
    </dependency>

The [docker-client-examples](https://github.com/gesellix/docker-client-examples) show minimal Gradle and Maven projects.
 The tests in `DockerClientImplSpec` and `DockerClientImplIntegrationSpec` should give you an idea how to use the docker-client.

The client finds the Docker engine like the Docker CLI does: via `DOCKER_HOST`, the current Docker context
 (`DOCKER_CONTEXT` or the one selected in `~/.docker/config.json`), or the platform default:
 `unix:///var/run/docker.sock` on Linux and macOS, and the named pipe `//./pipe/docker_engine` on Windows.
 So with Docker Desktop you can usually rely on the default configuration.

You can override existing `DOCKER_*` environment variables with Java system properties like this:

    System.setProperty("docker.host", "tcp://docker.example.com:2376");
    System.setProperty("docker.tls.verify", "1");
    System.setProperty("docker.cert.path", "/path/to/certs");

Responses are wrapped in an `EngineResponseContent`, with the typed response body available via `getContent()`.
 Streaming endpoints, like following the logs or events, call a `StreamCallback` for every element, see example 3 below.

The examples use the following imports:

    import de.gesellix.docker.client.DockerClient;
    import de.gesellix.docker.client.DockerClientImpl;
    import de.gesellix.docker.client.stack.DeployConfigReader;
    import de.gesellix.docker.client.stack.DeployStackConfig;
    import de.gesellix.docker.client.stack.DeployStackOptions;
    import de.gesellix.docker.remote.api.ContainerCreateRequest;
    import de.gesellix.docker.remote.api.HostConfig;
    import de.gesellix.docker.remote.api.PortBinding;
    import de.gesellix.docker.remote.api.SystemInfo;
    import de.gesellix.docker.remote.api.core.Frame;
    import de.gesellix.docker.remote.api.core.StreamCallback;

    import java.io.InputStream;
    import java.nio.file.Paths;
    import java.time.Duration;
    import java.util.Arrays;
    import java.util.Collections;
    import java.util.HashMap;
    import java.util.Map;

### Example 1: `docker info`

    DockerClient dockerClient = new DockerClientImpl();
    SystemInfo info = dockerClient.info().getContent();

### Example 2: `docker run`

Running a container being available on the host via HTTP port 4712 can be achieved like this.
 A missing image will be pulled.

    ContainerCreateRequest containerConfig = new ContainerCreateRequest();
    containerConfig.setImage("busybox:latest");
    containerConfig.setCmd(Arrays.asList("sh", "-c", "ping 127.0.0.1"));
    containerConfig.setExposedPorts(Collections.singletonMap("4711/tcp", Collections.emptyMap()));
    HostConfig hostConfig = new HostConfig();
    hostConfig.setPortBindings(Collections.singletonMap("4711/tcp",
        Collections.singletonList(new PortBinding("0.0.0.0", "4712"))));
    containerConfig.setHostConfig(hostConfig);
    String containerId = dockerClient.run(containerConfig, "example").getContent().getId();

### Example 3: `docker logs --follow`

`logs` blocks until the stream ends or the timeout expires:

    Map<String, Object> query = new HashMap<>();
    query.put("follow", true);
    query.put("tail", 1);
    dockerClient.logs(containerId, query, new StreamCallback<Frame>() {
      @Override
      public void onNext(Frame frame) {
        System.out.println(frame.getPayloadAsString());
      }
    }, Duration.ofSeconds(10));

### Example 4: `docker stack deploy --compose-file docker-stack.yml example`

    DockerClient dockerClient = new DockerClientImpl();
    dockerClient.initSwarm();

    String namespace = "example";
    InputStream composeStack = getClass().getResourceAsStream("docker-stack.yml");
    String workingDir = Paths.get(getClass().getResource("docker-stack.yml").toURI()).getParent().toString();

    DeployStackConfig deployConfig = new DeployConfigReader(dockerClient)
        .loadCompose(namespace, composeStack, workingDir, System.getenv());

    dockerClient.stackDeploy(namespace, deployConfig, new DeployStackOptions());

## Usage with Gradle Docker Plugin

My personal focus implementing this Docker client was to leverage the Docker engine API in our Gradle scripts.
A convenient integration in Gradle is possible by using the [Gradle Docker Plugin](https://github.com/gesellix/gradle-docker-plugin),
which will be developed along with the Docker client library.

## Contributing and Future Plans

If something doesn't work as expected or if you have suggestions, please [create an issue](https://github.com/gesellix/docker-client/issues).
Pull requests are welcome as well!

The developer api is quite rough, but that's where you can certainly help: I'll add a more convenient layer
 on top of the raw interface so that for 80% of common use cases the Docker client
 should help _**you**_ to get it working without digging too deep into the source code.
 So, all I need is an indication about how you'd like that convenience layer to look like.
 Feel free to create an issue where we can discuss how your use case could be implemented!

<a href='https://ko-fi.com/A0443PQL' target='_blank'><img height='36' style='border:0px;height:36px;' src='https://az743702.vo.msecnd.net/cdn/kofi4.png?v=0' border='0' alt='Buy Me a Coffee at ko-fi.com' /></a>

## Running the Windows integration tests

Some integration tests behave differently depending on whether Docker Desktop is running Linux containers (LCOW)
 or Windows containers (WCOW), e.g. anything exercising named pipes (`npipe://`) or attach/exec interactively.
 On Windows, you can switch Docker Desktop's container mode from the command line instead of using the tray icon:

    & "C:\Program Files\Docker\Docker\DockerCli.exe" -SwitchDaemon

Run it again to switch back. `docker version` (check the `Server.Os`/`OSType` fields) or `docker info` tells you
 which mode is currently active.

    docker version --format '{{.Server.Os}}/{{.Server.Arch}}' 2>&1; echo ---; docker info --format '{{.OSType}}' 2>&1

## Publishing/Release Workflow

See RELEASE.md

## License

MIT License

Copyright (c) 2014-2026 [Tobias Gesellchen](https://www.gesellix.net/) ([@gesellix](https://twitter.com/gesellix))

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
