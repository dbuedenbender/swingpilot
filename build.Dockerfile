# Reproducible build environment for SwingPilot.
#
# The image pins the JDK and Maven versions the build expects, so "which JDK" no longer depends on the
# developer's machine. Maven 3.10.2 is the version in .mvn/wrapper/maven-wrapper.properties; keep both in sync.
#
# Xvfb and the fonts let the window tests (*UiTest) run without a desktop. Build and run from the repository
# root (see README / CONTRIBUTING):
#
#   docker build -f build.Dockerfile -t swingpilot-build .
#   docker run --rm -v "${PWD}:/workspace" swingpilot-build
FROM maven:3.10.2-eclipse-temurin-11

RUN apt-get update \
    && apt-get install -y --no-install-recommends xvfb fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /workspace

CMD ["xvfb-run", "-a", "mvn", "-B", "clean", "verify"]
