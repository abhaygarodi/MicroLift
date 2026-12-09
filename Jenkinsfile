// The MicroLift pipeline. It checks every branch and pull request, and publishes the images
// from main. Each stage runs the project's own build commands or a script in ci/scripts, so
// every check can be repeated on a developer's machine: see docs/ci/pipeline.md.
//
// Set up with Jenkins itself (Phase 2):
//   - agents labelled "linux-docker" with Docker, git, bash, JDK 21, Node.js 24 and the AWS CLI;
//   - the plugins in ci/jenkins/plugins.txt, and a SonarQube server named "sonarqube";
//   - the controller setting MICROLIFT_ECR_REGISTRY (<account>.dkr.ecr.ap-south-1.amazonaws.com).
// The agents reach ECR with their EC2 instance role: Jenkins stores no AWS key.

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
                // Redis and object storage in containers (Testcontainers).
                dir('backend') {
                    sh './mvnw -B -ntp verify'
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
                // Type check, ESLint, Prettier and Jest, then the production build.
                dir('web') {
                    sh 'npm ci --no-audit --no-fund'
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

        // Pull requests stop here. SonarQube Community Build analyses one branch, main.
        stage('SonarQube') {
            when { branch 'main' }
            steps {
                withSonarQubeEnv('sonarqube') {
                    dir('backend') {
                        sh './mvnw -B -ntp org.sonarsource.scanner.maven:sonar-maven-plugin:sonar -Dsonar.projectKey=microlift-backend'
                    }
                }
                timeout(time: 10, unit: 'MINUTES') {
                    waitForQualityGate abortPipeline: true
                }
            }
        }

        stage('Publish images') {
            when { branch 'main' }
            steps {
                sh 'aws ecr get-login-password --region "$AWS_REGION" | docker login --username AWS --password-stdin "$MICROLIFT_ECR_REGISTRY"'
                script {
                    for (service in services) {
                        sh "ci/scripts/push-image.sh ${service} ${env.IMAGE_TAG} \"\$MICROLIFT_ECR_REGISTRY\""
                    }
                }
            }
            post {
                always {
                    sh 'docker logout "$MICROLIFT_ECR_REGISTRY" || true'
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
