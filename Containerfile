FROM docker.io/jenkins/jenkins:lts-rhel-ubi9-jdk25

ARG CASC_FILE=external/github.ibm.com/jenkins/casc.yaml

# Copy the required files
COPY --chown=jenkins:jenkins plugins.txt /usr/share/jenkins/ref/plugins.txt
COPY --chown=jenkins:jenkins ${CASC_FILE} /usr/share/jenkins/casc.yaml
COPY --chown=jenkins:jenkins jobs/seed.groovy /usr/share/jenkins/seed.groovy

USER jenkins

# Environment variables
ENV JAVA_OPTS="-Djenkins.install.runSetupWizard=false"
ENV CASC_JENKINS_CONFIG="/usr/share/jenkins/casc.yaml"
ENV JENKINS_JAVA_OPTIONS="-Xms512m -Xmx4g"

# Install plugins
RUN jenkins-plugin-cli -f /usr/share/jenkins/ref/plugins.txt --verbose --latest true

# Attach secrets as a volume to avoid leaking details to image
VOLUME ["/secrets"]
