// The MicroLift pipeline. It checks every branch and pull request, and analyses and publishes
// the release branch. Each stage runs the project's own build commands or a script in
// ci/scripts, so every check can be repeated on a developer's machine: see docs/ci/pipeline.md.
//
// What Jenkins provides (ci/local sets all of it up on one machine: docs/ci/local.md):
//   - agents labelled "linux-docker" with Docker (with buildx), git, bash, JDK 21 and Node.js 24
//     (and the AWS CLI when the registry is ECR);
//   - the plugins in ci/jenkins/plugins.txt, and a SonarQube server named "sonarqube";
//   - these settings (environment variables):
//       MICROLIFT_RELEASE_BRANCH      the branch that is analysed and published (default main)
//       MICROLIFT_IMAGE_REGISTRY      where images go: ECR (<account>.dkr.ecr.<region>.amazonaws.com)
//                                     or another registry, such as Nexus (localhost:8182)
//       MICROLIFT_MAVEN_REPOSITORIES  Nexus' repository address; the shared library goes to its
//                                     maven-snapshots or maven-releases (unset: not published)
//       MICROLIFT_PUBLISH             "false" skips the Publish stage (local CI, until Nexus'
//                                     licence is accepted); anything else or unset publishes
//       SONAR_DOCKER_NETWORK          the Docker network to reach SonarQube from a tool's
//                                     container, when SonarQube runs in Docker
//   - credentials: "image-registry" (user name and password) for a registry that is not ECR,
//     and "maven-repository" for the Maven repositories. ECR is reached with the agents' EC2
//     instance role: Jenkins stores no AWS key.

def services = ['api-gateway', 'auth-service', 'campaign-service', 'donation-service', 'media-service', 'web']

pipeline {
    agent { label 'linux-docker' }

    options {
        timeout(time: 90, unit: 'MINUTES')
        // A newer push to the same branch or pull request stops the build still running.
        disableConcurrentBuilds(abortPrevious: true)
        buildDiscarder(logRotator(numToKeepStr: '50', artifactNumToKeepStr: '10'))
        timestamps()
    }

    environment {
        // Every image is tagged with the full commit id; no image is ever tagged "latest".
        IMAGE_TAG = "${env.GIT_COMMIT}"
        AWS_REGION = 'ap-south-1'
    }

    stages {
        stage('Secrets') {
            steps {
                script {
                    if (env.CHANGE_TARGET) {
                        sh "git fetch --no-tags origin +refs/heads/${env.CHANGE_TARGET}:refs/remotes/origin/${env.CHANGE_TARGET}"
                    }
                }
                sh "ci/scripts/scan-secrets.sh '${secretScanRange()}'"
            }
        }

        stage('Backend') {
            steps {
                // Checkstyle, unit tests, and integration tests against real MySQL, RabbitMQ,
                // Redis and object storage in containers (Testcontainers), and the coverage
                // minimum. "clean" because the work folder is kept between builds: coverage must
                // count only this build's tests.
                dir('backend') {
                    sh './mvnw -B -ntp clean verify'
                }
            }
            post {
                always {
                    junit allowEmptyResults: true,
                          testResults: 'backend/**/target/surefire-reports/*.xml, backend/**/target/failsafe-reports/*.xml'
                }
            }
        }

        stage('Web') {
            steps {
                // Type check, ESLint, Prettier and Jest (with coverage, for SonarQube), then the
                // production build.
                dir('web') {
                    // Packages already in the agent's cache are not fetched again; each is still
                    // checked against the lock file's hash.
                    sh 'npm ci --prefer-offline --no-audit --no-fund'
                    // npm skips a package built for this system (Next.js' compiler) without an
                    // error if its download fails; this stops the build there instead.
                    sh 'npm run check:install'
                    sh 'npm run verify'
                    sh 'npm run build'
                }
            }
        }

        stage('API compatibility') {
            steps {
                sh "ci/scripts/check-api.sh '${apiBase()}'"
            }
        }

        stage('Dependencies') {
            steps {
                // After the Maven build, so Trivy reads the POMs from the local Maven repository.
                sh 'ci/scripts/scan-dependencies.sh'
            }
        }

        stage('Chart and Dockerfiles') {
            steps {
                sh 'ci/scripts/check-chart.sh'
            }
            post {
                always {
                    archiveArtifacts allowEmptyArchive: true, artifacts: 'build/ci/chart/*.yaml'
                }
            }
        }

        stage('Terraform') {
            steps {
                sh 'ci/scripts/check-terraform.sh'
            }
        }

        stage('Monitoring') {
            steps {
                // Prometheus, alert rules and their tests, Alertmanager, Loki, Alloy, Jaeger, dashboards.
                sh 'ci/scripts/check-observability.sh'
            }
        }

        stage('Images') {
            steps {
                script {
                    for (service in services) {
                        sh "ci/scripts/build-image.sh ${service} ${env.IMAGE_TAG}"
                        sh "ci/scripts/scan-image.sh ${service} ${env.IMAGE_TAG}"
                    }
                }
            }
            post {
                always {
                    // Each image's full scan report and its SBOM.
                    archiveArtifacts allowEmptyArchive: true, artifacts: 'build/ci/images/*.json'
                }
            }
        }

        // Pull requests and other branches stop here. SonarQube Community Build analyses one
        // branch: the release branch. Each analysis has its own quality gate, and each blocks.
        stage('SonarQube') {
            when { expression { isReleaseBranch() } }
            steps {
                // Each analysis runs in its own folder: when withSonarQubeEnv ends, the plugin
                // links the build to the first report-task.txt below the folder it was called
                // in, and waitForQualityGate waits on that one. From the workspace root it could
                // pick the other project's report (or an earlier build's) and skip a gate.
                dir('backend') {
                    withSonarQubeEnv('sonarqube') {
                        // The classes and coverage reports of the Backend stage are analysed.
                        sh './mvnw -B -ntp org.sonarsource.scanner.maven:sonar-maven-plugin:sonar'
                    }
                }
                timeout(time: 10, unit: 'MINUTES') {
                    waitForQualityGate abortPipeline: true
                }
                dir('web') {
                    withSonarQubeEnv('sonarqube') {
                        sh '../ci/scripts/sonar-web.sh'
                    }
                }
                timeout(time: 10, unit: 'MINUTES') {
                    waitForQualityGate abortPipeline: true
                }
            }
        }

        stage('Publish') {
            when {
                allOf {
                    expression { isReleaseBranch() }
                    // Local CI turns publishing off until Nexus' licence is accepted.
                    expression { env.MICROLIFT_PUBLISH != 'false' }
                }
            }
            environment {
                // Registry sign-in is kept in the build's own temporary folder, not the agent's.
                DOCKER_CONFIG = "${env.WORKSPACE}@tmp/docker"
            }
            steps {
                script {
                    if (env.MICROLIFT_IMAGE_REGISTRY.contains('.dkr.ecr.')) {
                        sh 'aws ecr get-login-password --region "$AWS_REGION" | docker login --username AWS --password-stdin "$MICROLIFT_IMAGE_REGISTRY"'
                    } else {
                        withCredentials([usernamePassword(credentialsId: 'image-registry',
                                usernameVariable: 'REGISTRY_USER', passwordVariable: 'REGISTRY_PASSWORD')]) {
                            sh 'printf %s "$REGISTRY_PASSWORD" | docker login --username "$REGISTRY_USER" --password-stdin "$MICROLIFT_IMAGE_REGISTRY"'
                        }
                    }
                    for (service in services) {
                        sh "ci/scripts/push-image.sh ${service} ${env.IMAGE_TAG} \"\$MICROLIFT_IMAGE_REGISTRY\""
                    }
                    if (env.MICROLIFT_MAVEN_REPOSITORIES) {
                        // The parent POM and the shared library (microlift-common), which other
                        // builds can depend on. The services themselves ship as images.
                        withCredentials([usernamePassword(credentialsId: 'maven-repository',
                                usernameVariable: 'MAVEN_DEPLOY_USER', passwordVariable: 'MAVEN_DEPLOY_PASSWORD')]) {
                            dir('backend') {
                                sh '''./mvnw -B -ntp -s ../ci/maven-settings.xml deploy \
                                    --projects microlift-common --also-make \
                                    -DskipTests -Dcheckstyle.skip -Djacoco.skip \
                                    -DaltSnapshotDeploymentRepository="microlift::$MICROLIFT_MAVEN_REPOSITORIES/maven-snapshots/" \
                                    -DaltReleaseDeploymentRepository="microlift::$MICROLIFT_MAVEN_REPOSITORIES/maven-releases/"'''
                            }
                        }
                    }
                }
            }
            post {
                always {
                    sh 'docker logout "$MICROLIFT_IMAGE_REGISTRY" || true'
                    sh 'rm -rf "$DOCKER_CONFIG"'
                    // The digest of each pushed image, for the deployment (Phase 8).
                    archiveArtifacts allowEmptyArchive: true, artifacts: 'build/ci/images/*.digest'
                }
            }
        }
    }

    post {
        always {
            // Images this pipeline built more than a day ago are removed from the agent.
            sh 'docker image prune --all --force --filter "label=org.opencontainers.image.source=https://github.com/abhaygarodi/MicroLift" --filter "until=24h" || true'
        }
    }
}

// The branch that is analysed by SonarQube and published (MICROLIFT_RELEASE_BRANCH, default main).
boolean isReleaseBranch() {
    return env.BRANCH_NAME == (env.MICROLIFT_RELEASE_BRANCH ?: 'main')
}

// The commits the secret scan reads: a pull request's own commits; on a branch, those since the
// last build that passed; on a branch's first build, the whole history.
String secretScanRange() {
    if (env.CHANGE_TARGET) {
        return "origin/${env.CHANGE_TARGET}..HEAD"
    }
    if (env.GIT_PREVIOUS_SUCCESSFUL_COMMIT) {
        return "${env.GIT_PREVIOUS_SUCCESSFUL_COMMIT}..HEAD"
    }
    return '--all'
}

// What the API specifications are compared with: a pull request's target branch; on a branch,
// the last commit that passed (nothing to compare on its first build).
String apiBase() {
    if (env.CHANGE_TARGET) {
        return "origin/${env.CHANGE_TARGET}"
    }
    return env.GIT_PREVIOUS_SUCCESSFUL_COMMIT ?: 'HEAD'
}
