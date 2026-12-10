# 16. Jenkins, SonarQube and Nexus on this machine until AWS

- Status: Accepted
- Date: 2026-12-10

## Context

The plan puts Jenkins, SonarQube and Nexus on EC2 (Phase 2), set up with Terraform once the
AWS account exists. On 2026-12-10 the owner postponed AWS, but not the tools: everything
except the cloud must work now, on the development machine. Until then the Jenkinsfile had
only been checked by Jenkins' validator (`ci/jenkins/lint.sh`). Each stage's script ran by
hand, but the pipeline itself had never run in Jenkins, no quality gate had run, and no
image or package had been published.

The machine is a Windows laptop with Docker Desktop. The Docker VM has about 7.5 GB of
memory, and the app stack already uses about 4 GB of it.

## Decision

**The three tools run in Docker Compose (`ci/local/compose.yaml`), set up only from files
in this repository.**

- **Jenkins** is built from the pinned LTS image with plugins locked to exact versions
  (`plugins.lock.txt`). It configures itself at start from `casc.yaml` (Configuration as
  Code, with the job written in Job DSL), so it has no setup wizard and no hand-made
  settings.
- **SonarQube** Community Build runs with PostgreSQL.
- **Nexus** Community Edition runs both the Docker registry and the Maven repositories.
- `ci/local/up.sh` sets each tool up through its own API:
  - passwords and users;
  - a SonarQube token;
  - a signed webhook for quality gate results, allowed to reach the CI network's addresses
    only;
  - the registry, and a CI user that may push only there and to the Maven repositories.

  It can be run again. It always restarts Jenkins, so it refuses to run during a build, and
  it recreates the webhook; everything else it changes only where it is missing or different.

**One agent, started over SSH, uses this machine's Docker engine through its socket.** This
is what the agents on EC2 will do: the pipeline's tools run from pinned images on the
engine, and the tests start their databases with Testcontainers.
- The controller checks the agent's host key, so it signs in only to that agent.
- The agent's work folder and caches are Docker volumes mounted at their own path on the
  engine, so a folder path means the same thing to the agent and to the containers it starts.
- Testcontainers reaches the tests' containers at `host.docker.internal`. Docker Desktop
  opens their ports on the computer, not inside its VM, so the address Testcontainers picks
  by itself (the Docker network's gateway) is refused there.

**The Jenkinsfile does not know where it runs.** Settings in Jenkins name:
- the release branch (`v2` locally, `main` later);
- the image registry (Nexus locally, ECR later; ECR keeps its instance-role sign-in);
- the Maven repositories.

The SonarQube and Publish stages now run on the release branch, not only on `main`.

**Nothing starts a build by itself.** The job finds branches when asked, and
`ci/local/build.sh` (or the Build button) runs one. The machine cannot run the app and a
build together, so a commit must not start one while the app is in use.

**Coverage reaches SonarQube.** JaCoCo records coverage from both the unit and the
integration tests (`target/site/jacoco/jacoco.xml`), and Jest writes `lcov.info`. The web app
is analysed as its own project, and both quality gates block the build.

**Secrets stay out of git, out of commands and out of the logs.**
- `up.sh` writes random passwords to a git-ignored `ci/local/.env` and never prints them.
  It passes them to `curl` on standard input.
- Compose hands Jenkins its four secrets as files in `/run/secrets`, not as environment
  variables.
- The SSH keys are made in a Docker volume and never written to the repository or printed.
  Jenkins keeps the controller's key in its encrypted credentials; the agent copies its host
  key into its own container when it starts.

**Nexus' licence is not accepted on the owner's behalf.** `up.sh --accept-nexus-eula` does
it once the owner has read it. Until then the pipeline skips its Publish stage (Jenkins'
`MICROLIFT_PUBLISH` is `false`), so a build can pass without publishing anything.

## Consequences

- The pipeline runs end to end in Jenkins on any machine with Docker, with the same scripts,
  images and plugin versions that the EC2 Jenkins will use. Moving to AWS changes settings
  and hosts, not stages.
- The agent controls the machine's Docker engine, which equals root on Docker's VM. That
  is acceptable for the owner's own branches on their own machine. Pull requests from
  strangers will need throw-away agents (Phase 2 on AWS).
- The app stack and CI cannot run at the same time with Docker Desktop's default memory.
  `up.sh` refuses to start while the app runs unless Docker has 12 GB, or `--with-app` is
  given.
- Builds are started by hand, so a commit is not checked until someone runs `build.sh`.
  CONTRIBUTING asks for that before work is merged.
- SonarQube Community Build analyses one branch, so pull requests get no SonarQube
  decoration. That is the same limit as on AWS.
- Nexus Community Edition has usage limits (components and requests per day) far above
  what one machine produces. Published images take disk space, so old ones need a cleanup
  policy once there are many.
- The plugins are locked: updates come only through `ci/jenkins/lock-plugins.sh` and a
  commit, never by themselves.
