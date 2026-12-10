# The Jenkins controller: the pinned LTS release with the plugins in plugins.lock.txt, set up at
# start from casc.yaml (Configuration as Code), so there is no setup wizard and nothing to click.
# It runs no builds itself: they go to the agent (agent.Dockerfile). Used by ci/local.
# No "# syntax=" line: the Docker engine's own Dockerfile support is enough here, and a
# syntax image is looked up on Docker Hub at every build, which fails on a poor connection.
FROM jenkins/jenkins:2.580.3-lts-jdk21@sha256:161ec15b027ea80911256552191034bf2aaede1aa39dd06ca1fef60d9b585be5

COPY --chown=jenkins:jenkins plugins.lock.txt /usr/share/jenkins/ref/plugins.txt
# --latest false: exactly the versions in the lock file, nothing newer.
RUN jenkins-plugin-cli --latest false --plugin-file /usr/share/jenkins/ref/plugins.txt

USER root
# The repository is mounted from the host, owned by another user; git refuses such a folder
# unless it is marked safe.
RUN git config --system safe.directory '*'
USER jenkins

ENV CASC_JENKINS_CONFIG=/usr/share/jenkins/casc.yaml
