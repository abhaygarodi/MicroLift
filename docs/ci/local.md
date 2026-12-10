# Local CI: Jenkins, SonarQube and Nexus on this machine

The pipeline ([Jenkinsfile](../../Jenkinsfile), stages in [pipeline.md](pipeline.md)) runs in a
real Jenkins on your machine, with SonarQube for the quality gate and Nexus for images and
packages. Everything is set up from files in this repository: nothing is clicked together by
hand, and a fresh machine gets the same setup. Why it is built this way:
[ADR 0016](../adr/0016-local-ci.md).

| Part | What it does here | Page (this machine only) |
|---|---|---|
| Jenkins controller | Finds the branches, runs the pipeline on the agent, keeps the results | <http://localhost:8180> |
| Jenkins agent (`agent-1`, label `linux-docker`) | Runs the stages: JDK 21, Node.js 24, git, the Docker CLI | (none) |
| SonarQube Community Build, with PostgreSQL | Code analysis and the quality gate, for `microlift-backend` and `microlift-web` | <http://localhost:9100> |
| Nexus Repository (Community Edition) | Docker registry `microlift-images`, and the Maven repositories for the shared library | <http://localhost:8181>, registry `localhost:8182` |

## What you need

- Docker Desktop (or Docker on Linux), and bash: Git Bash on Windows.
- **Memory.** The CI parts use about 4-5 GB while a build runs, and the build starts test
  databases and tools on top. The app stack (about 4 GB) does not fit next to it in Docker
  Desktop's default memory, so stop the app first: `docker compose stop` (its data is kept;
  `docker compose start` brings it back). `up.sh` refuses to start while the app runs unless
  Docker has 12 GB or more, or you pass `--with-app`.
- **Disk.** About 6 GB of images, plus the build caches and Nexus' content (a few hundred
  MB per published build).
- **Ports** 8180, 8181, 8182 and 9100, on 127.0.0.1 only.

## Start

```bash
docker compose stop          # the app stack, if it is running
ci/local/up.sh               # add --accept-nexus-eula once you have read Nexus' licence (below)
```

The first start downloads the images and plugins (several minutes); later starts take about
two to three minutes. `up.sh` can be run again: it changes only what is missing or
different, except that it always restarts Jenkins and recreates SonarQube's webhook. A
restart ends a build in progress, so `up.sh` refuses to run while Jenkins is building. It
does this:

1. Writes `ci/local/.env` with random passwords and secrets, once (git-ignored; nothing is
   printed). The sign-in name is `admin` for all three; the passwords are in that file.
2. Builds the Jenkins images ([Dockerfile](../../ci/jenkins/Dockerfile) and
   [agent.Dockerfile](../../ci/jenkins/agent.Dockerfile)) and makes the SSH keys between the
   controller and the agent, in the Docker volume `microlift-ci-keys`.
3. SonarQube: replaces the default admin password, creates the user `jenkins` with the
   permissions to analyse and create projects and a token for it, and a webhook that sends
   each quality gate result to Jenkins, signed with a shared secret. SonarQube sends
   webhooks to private addresses only where allowed, so the address range of the Docker
   network `microlift-ci` is allowed (`sonar.validateWebhooks.allowedAddresses`), and
   nothing else.
4. Nexus: replaces the first-start admin password, turns off anonymous access, creates the
   Docker registry `microlift-images` (port 8182; a tag cannot be overwritten, as in ECR),
   and the user `ci`, who may push only there and to the Maven repositories.
5. Starts Jenkins, which sets itself up from [casc.yaml](../../ci/jenkins/casc.yaml): the
   `admin` user, the agent, the credentials, the SonarQube server and the job `microlift`.
   Then it checks that the agent is online and the job exists.

On a slow connection, run `ci/local/seed-caches.sh` once before the first build. It copies
what this machine has already downloaded into the agent's cache: Maven's packages and, from
npm's cache, only the packages named in the lock files (npm's cache is shared by every
project and can be many GB). Without it the first build downloads several hundred MB.
Packages built for Linux only, such as Next.js' compiler, are never in a Windows machine's
cache, so the first build still downloads those.

### Nexus' licence

Nexus Community Edition refuses every upload until its end-user licence is accepted. That is
your decision, so `up.sh` does not make it for you: read the licence at
<https://links.sonatype.com/products/nxrm/ce-eula>, then run `ci/local/up.sh
--accept-nexus-eula` (if you accept it in Nexus' own pages instead, run `up.sh` again
afterwards). Until then the pipeline skips its Publish stage: `up.sh` gives Jenkins
`MICROLIFT_PUBLISH=false`, and `true` once the licence is accepted. Every other stage runs,
and a build can pass.

## Run the pipeline

Jenkins builds commits, not your working folder: commit first, then

```bash
ci/local/build.sh            # the branch checked out; or: ci/local/build.sh <branch>
```

It asks Jenkins to look for branches, starts a build of the branch, prints the log as it
runs, and exits with 0 only if the build passed. The **Build** button on the branch's page in
Jenkins does the same. Nothing starts a build by itself (not a new branch, not a new
commit), because this machine cannot always spare the memory.

Each branch that has a `Jenkinsfile` gets its own job under **MicroLift**. Every branch runs
the checks (stages 1-9 in [pipeline.md](pipeline.md)); the release branch, `v2` here, also
runs:

- **SonarQube**: the backend (with JaCoCo coverage from the unit and integration tests)
  and the web app (with Jest's coverage) are analysed, and each project's quality gate must
  pass. SonarQube's results: <http://localhost:9100/dashboard?id=microlift-backend> and
  `?id=microlift-web`.
- **Publish** (once Nexus' licence is accepted): each image is pushed to `localhost:8182/microlift/<service>:<commit>` with its
  SBOM attached, and the parent POM and `microlift-common` go to Nexus' `maven-snapshots`
  (or `maven-releases` for a release version). An image already published for the commit is
  kept, not replaced.

To use a published image:

```bash
docker login localhost:8182 --username ci   # the password is NEXUS_CI_PASSWORD in ci/local/.env
docker pull localhost:8182/microlift/auth-service:<commit>
```

## How the parts fit together

- **The code.** The repository folder is mounted read-only at `/repo` in the controller and
  the agent. The job reads branches from `file:///repo`, and the agent clones from there.
- **The agent.** The controller signs in to it over SSH with its own key, and checks the
  agent's host key against the one `up.sh` made, so it cannot be talked into using another
  machine. The agent runs as the user `jenkins`.
- **Docker.** The agent uses the Docker engine of this machine through its socket: each
  tool runs from its pinned image ([tools.sh](../../ci/scripts/tools.sh)), the tests start
  their databases with Testcontainers, and images are built there. Testcontainers reaches
  those databases at `host.docker.internal`: Docker Desktop opens the ports they publish on
  this computer, not inside its Linux VM, so the Docker network's own gateway refuses them.
  Whoever controls the agent controls that engine, so this setup is for your own code only;
  pull requests from strangers need separate, throw-away agents.
- **Same paths.** A tool started on the engine mounts folders of the build by their path.
  So the agent's work folder and caches are Docker volumes mounted at their own path on the
  engine (`/var/lib/docker/volumes/microlift-ci-<name>/_data`), and a path means the same
  thing to the agent and to the engine.
- **Caches.** Maven's packages, the Maven wrapper and npm's cache live in the volume
  `microlift-ci-cache`, so the second build downloads almost nothing (`seed-caches.sh`
  fills it before the first one).
- **Secrets.** The passwords and tokens are in `ci/local/.env` (git-ignored). Compose gives
  Jenkins its four secrets as files in `/run/secrets`, which casc.yaml reads; they are not
  in Jenkins' environment. The SSH keys are made in the volume `microlift-ci-keys` and
  never written to the repository or printed; Jenkins keeps the controller's key in its
  encrypted credentials, and the agent copies its host key into its own container. Builds get credentials only where a stage asks for them
  (`withCredentials`), and Jenkins masks them in the log.

## Change the setup

- **Jenkins settings, credentials or the job**: edit [casc.yaml](../../ci/jenkins/casc.yaml),
  then `docker compose -f ci/local/compose.yaml restart jenkins`. Changes made in Jenkins'
  pages are lost at the next start.
- **Plugins**: edit [plugins.txt](../../ci/jenkins/plugins.txt), run
  `ci/jenkins/lock-plugins.sh` (it writes the exact versions to `plugins.lock.txt`), then
  `ci/local/up.sh`. Commit both files.
- **Versions** of Jenkins, the agent's tools, SonarQube, PostgreSQL and Nexus are pinned by
  digest in the Dockerfiles and [compose.yaml](../../ci/local/compose.yaml). Update them there.
- **The release branch** is `MICROLIFT_RELEASE_BRANCH` in casc.yaml (`v2`; `main` once v2 is
  merged).

## Stop, start again, delete

```bash
ci/local/down.sh             # stops everything and frees the memory; all data is kept
ci/local/up.sh               # starts it again
docker compose start         # the app stack, when CI is stopped
```

To delete everything (builds, analyses, images in Nexus, caches):
`docker compose -f ci/local/compose.yaml down --volumes`, then delete `ci/local/.env`. The next
`up.sh` starts from scratch with new passwords.

## When something goes wrong

| What you see | What to do |
|---|---|
| `up.sh`: "The app stack is running..." | `docker compose stop`, or give Docker more memory and pass `--with-app` |
| A build waits for an executor | The agent is offline: Jenkins, **Manage Jenkins > Nodes > agent-1 > Log**. `docker compose -f ci/local/compose.yaml restart jenkins-agent` |
| SonarQube stage waits for the quality gate, then fails after 10 minutes | The webhook did not reach Jenkins: SonarQube, **Administration > Configuration > Webhooks** shows the last delivery. Run `up.sh` again to recreate it |
| The Publish stage is skipped | Nexus' licence is not accepted (see above). Accepted in Nexus' own pages? Run `up.sh` again so Jenkins knows |
| Publish: `403 Forbidden` at `docker login` | Nexus' licence was withdrawn after `up.sh` ran: run `up.sh` again |
| Tests fail only in Jenkins with "Could not find a valid Docker environment" | The agent cannot reach the Docker socket: restart the agent; check `docker compose -f ci/local/compose.yaml logs jenkins-agent` |
| Tests fail only in Jenkins with "Could not connect to Ryuk" or a refused connection to a test container | Testcontainers is not using `host.docker.internal`: check that agent-1 has `TESTCONTAINERS_HOST_OVERRIDE` (casc.yaml) and that the agent resolves the name (`docker exec microlift-ci-jenkins-agent-1 getent hosts host.docker.internal`) |
| Out of memory, containers stopping | Stop the app stack, or raise Docker Desktop's memory (Settings > Resources) |

## Later, on AWS

The same Jenkinsfile runs on the planned Jenkins on EC2: there `MICROLIFT_IMAGE_REGISTRY`
is the ECR address (signed in with the agents' instance role, no stored key),
`MICROLIFT_RELEASE_BRANCH` is `main`, and SonarQube and Nexus run on their own servers. The
stage list does not change. See [ADR 0016](../adr/0016-local-ci.md).
