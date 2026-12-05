[![Build Status](https://img.shields.io/github/actions/workflow/status/gesellix/docker-client/cd.yml?branch=main&style=for-the-badge)](https://github.com/gesellix/docker-client/actions)
[![Maven Central](https://img.shields.io/maven-central/v/de.gesellix/docker-client.svg?style=for-the-badge&maxAge=86400)](https://search.maven.org/search?q=g:de.gesellix%20AND%20a:docker-client)
[![API Coverage](https://img.shields.io/static/v1?label=API%20Coverage%20(v1.31)&message=104%2F122%20endpoints&color=blue&style=for-the-badge)](https://github.com/gesellix/docker-client/blob/master/supported-api.md)

# Docker Client

A Docker HTTP client for the Java VM.

The library is written in Java and doesn't depend on Groovy, so it works with any Groovy version, or without Groovy.
 Earlier releases were written in Groovy and had a second variant per release for Groovy 4, with the version suffix
 `-groovy-4`. Those versions are deprecated: please use the version without suffix.

This client library aims at supporting all existing [Docker api endpoints](https://docs.docker.com/engine/api/),
 which effectively allows to use it in place of the official Docker client binary.

See the [supported-api.md](https://github.com/gesellix/docker-client/blob/master/supported-api.md)
 for details about the current api coverage.

All platforms are natively supported, which includes:
- [Linux](https://docs.docker.com/engine/installation/linux/),
- [Docker for Mac](https://docs.docker.com/docker-for-mac/),
- [Docker for Windows](https://docs.docker.com/docker-for-windows/),
- [Docker Machine](https://docs.docker.com/machine/overview/),
- and the legacy [Docker Toolbox](https://docs.docker.com/toolbox/overview/).

Consider the client as a thin wrapper to perform HTTP requests, minimizing the need to manually configure
 TLS or auth encoding in your code. Most commonly known environment variables will work as expected,
 e.g. `DOCKER_HOST`, `DOCKER_TLS_VERIFY`, or `DOCKER_CERT_PATH`.
 Due to its thin layer this client might feel a bit less convenient, though,
 while it gives you a bit more freedom to access the engine api and some less popular endpoints.

The client also includes [Docker Compose version 3](https://docs.docker.com/compose/compose-file/) support
 as part of the `docker stack --compose ...` command.
 See the [docker stack deploy docs](https://docs.docker.com/engine/reference/commandline/stack_deploy/) for details.
 Please note that you'll need at least Java 8 when using that feature.

## Plain Usage

For use in Gradle, ensure that you declared Maven Central as repository:

    repositories {
      mavenCentral()
    }

Then, you need to add the dependency, but please ensure to use the [latest version](https://search.maven.org/artifact/de.gesellix/docker-client):

    dependencies {
      implementation("de.gesellix:docker-client:2021-02-20T21-57-11")
    }

The tests in `DockerClientImplSpec` and `DockerClientImplIntegrationSpec` should give you an idea how to use the docker-client.

The default Docker host is expected to be available at `unix:///var/run/docker.sock`.
 When using Docker Machine the existing environment variables as configured by `eval "$(docker-machine env default)"` should be enough.

Even for the native packages [Docker for Mac](https://docs.docker.com/docker-for-mac/)
 and [Docker for Windows](https://docs.docker.com/docker-for-windows/) you'll be able to rely on the default configuration.
 For Mac the default is the same as for Linux at `unix:///var/run/docker.sock`, while
 Windows uses the named pipe at `//./pipe/docker_engine`.

You can override existing `DOCKER_*` environment variables with Java system properties like this:

    System.setProperty("docker.host", "192.168.99.100")
    System.setProperty("docker.cert.path", "/Users/${System.getProperty('user.name')}/.docker/machine/machines/default")

Please note that the raw responses (including headers) from the Docker daemon are returned, with the actual response body
 being available in the `content` attribute. Some endpoints return a stream, which is then available in `stream`.
 For some cases, like following the logs or events stream, you need to provide a callback which is called for every
 response line, see example 3 below.

### Example 1: `docker info`

A basic example connecting to a Docker daemon running in a VM (boot2docker/machine) looks like this:

    System.setProperty("docker.cert.path", "/Users/${System.getProperty('user.name')}/.docker/machine/machines/default")
    def dockerClient = new DockerClientImpl(System.getenv("DOCKER_HOST"))
    def info = dockerClient.info().content

### Example 2: `docker run`

Running a container being available on the host via HTTP port 4712 can be achieved like this:

    System.setProperty("docker.cert.path", "/Users/${System.getProperty('user.name')}/.docker/machine/machines/default")
    def dockerClient = new DockerClientImpl(System.getenv("DOCKER_HOST"))
    def image = "busybox"
    def tag = "latest"
    def cmds = ["sh", "-c", "ping 127.0.0.1"]
    def containerConfig = ["Cmd"         : cmds,
                           "ExposedPorts": ["4711/tcp": [:]],
                           "HostConfig"  : ["PortBindings": [
                                   "4711/tcp": [
                                           ["HostIp"  : "0.0.0.0",
                                            "HostPort": "4712"]]
                           ]]]
    def result = dockerClient.run(image, containerConfig, tag).content

### Example 3: `docker logs --follow`

    def callback = new DockerAsyncCallback() {
        def lines = []

        @Override
        def onEvent(Object line) {
            println line
            lines << line
        }
    }

    dockerClient.logs("foo", [tail: 1], callback)

    // callback.lines will now collect all log lines
    // you might implement it as a fifo instead of the List shown above

### Example 4: `docker stack deploy --compose-file docker-stack.yml example`

    def dockerClient = new DockerClientImpl()
    dockerClient.initSwarm()

    def namespace = "example"
    def composeStack = getClass().getResourceAsStream('docker-stack.yml')
    String workingDir = Paths.get(getClass().getResource('docker-stack.yml').toURI()).parent

    def deployConfig = new DeployConfigReader(dockerClient).loadCompose(namespace, composeStack, workingDir)

    def options = new DeployStackOptions()
    dockerClient.stackDeploy(namespace, deployConfig, options)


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

Copyright 2015-2021 [Tobias Gesellchen](https://www.gesellix.net/) ([@gesellix](https://twitter.com/gesellix))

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
