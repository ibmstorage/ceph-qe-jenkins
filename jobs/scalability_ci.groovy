// Scalability focus group.
// One job per release (e.g. scalability/tentacle-scale-testing). The
// SCALE_COMPONENT parameter selects the component key in
// metadata/<release>/scalability.yaml. Umbrella is 10.0. Tentacle is 9.x.

def jobsConfiguration = []

def releaseMap = [
    ["name": "tentacle", "releases": ["9.2"], "platform": ["rhel-9", "rhel-10"], "components": ["cephadm_agent", "nfs"]],
    ["name": "umbrella", "releases": ["10.0"], "platform": ["rhel-10"], "components": ["cephadm_agent", "nfs", "rgw"]]
]

def generate_jobs(data) {
    def logLevel = ["DEBUG", "INFO", "ERROR"]
    def productType = ["IBM"]
    def buildType = ["stable", "rc"]

    data.jobsConfiguration.add([
        "name": "scalability/${data.cephVersion}-scale-testing",
        "displayName": "${data.cephVersion} - Scale testing pipeline",
        "scaleComponents": data.components,
        "logLevel": logLevel,
        "buildVersion": data.buildVersion,
        "rhelVersion": data.rhelVersion,
        "release": buildType,
        "buildType": productType
    ])
}

releaseMap.each { pc ->
    generate_jobs(
        jobsConfiguration: jobsConfiguration,
        cephVersion: pc.name,
        buildVersion: pc.releases,
        rhelVersion: pc.platform,
        components: pc.components
    )
}

folder("scalability") {
    displayName("Scalability")
    description("Scale testing pipeline of IBM Storage Ceph.")
}

for (jobConfig in jobsConfiguration) {
    def job = pipelineJob(jobConfig.name) {
        displayName(jobConfig.displayName)

        definition {
            cpsScm {
                scm {
                    git {
                        remote {
                            url("https://github.com/ibmstorage/ceph-qe-jenkins.git")
                            credentials("ceph-qe-sa-pat")
                        }
                        branch("*/main")
                    }
                }
                scriptPath("jobs/pipelines/scalability_ci/Jenkinsfile")
                lightweight(false)
            }

            parameters {
                choiceParam("CLOUD_TYPE", ["ibmc"], "The scale testing suites support only IBM Cloud.")
                stringParam("PREFIX", "scale", "Prefix for instance name")
                choiceParam("SCALE_COMPONENT", jobConfig.scaleComponents, "The scale testing component to be executed.")
                stringParam("CEPHCI_REPO", "https://github.com/red-hat-storage/cephci.git", "Ceph CI git repo")
                stringParam("BRANCH", "main", "Ceph CI git branch")
                choiceParam("LOG_LEVEL", jobConfig.logLevel , "Ceph CI log level")
                choiceParam("BUILD_VERSION", jobConfig.buildVersion, "Ceph Version")
                choiceParam("RHEL_VERSION", jobConfig.rhelVersion, "RHEL OS Version")
                choiceParam("BUILD_TYPE", jobConfig.buildType , "IBM build")
                choiceParam("RELEASE", jobConfig.release, "Release type")
                stringParam("REPO", "", "Repository for RPM builds")
                stringParam("HOTFIX_REPO", "", "Hotfix repo")
                stringParam("CONTAINER_IMAGE", "", "Container image URL")
                booleanParam("ENABLE_FIREWALL", false, "Enable firewall")
                booleanParam("SKIP_SUBSCRIPTION", true, "Disable registering VMs with RHEL CDN")
                booleanParam("SKIP_SOS_REPORT", true, "Uncheck to enable SOS Report collection")
                stringParam("CUSTOM_CONFIG", "", "Custom configs with comma separated 'key=value' values")
                stringParam("CUSTOM_IMAGES", "", "Custom images with comma separated values")
                stringParam("ADDITIONAL_ARGS", "", "Additional cephci arguments with comma separated 'key=value' values")
                stringParam("VPC_NAME", "vpc-scale-tokyo", "IBM Cloud VPC to create/destroy resources")
                stringParam("EMAIL_ADDRESS", "ibm-ceph-qe-devops-alerts@wwpdl.vnet.ibm.com", "Email Address")
            }
        }
    }
}
