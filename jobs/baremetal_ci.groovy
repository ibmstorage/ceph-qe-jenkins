// Job configuration placeholder
def jobsConfiguration = []

// Method to generate required baremetal job metadata
def generate_jobs(data) {
    def logLevel = ["DEBUG", "INFO", "ERROR"]
    def buildType = ["IBM", "RH"]
    def cloudType = ["baremetal"]
    def nodePools = ["atollon-4n-at7-8", "atollon-2n-at9", "atollon-2n-at10", "any"]

    // Set releases for Ceph versions
    def release = ["nightly", "stable", "rc", "released", "respin"]
    if (data.cephVersion.toLowerCase() == "tentacle") {
        release += ["ubi9"]
    }

    // Add the job configurations
    data.jobsConfiguration.add([
        "name": "${data.cephVersion}-baremetal-ci",
        "displayName": "${data.cephVersion.capitalize()} - Baremetal Test Pipeline",
        "cloudType": cloudType,
        "nodePools": nodePools,
        "logLevel": logLevel,
        "buildVersion": data.buildVersion,
        "rhelVersion": data.rhelVersion,
        "release": release,
        "buildType": buildType
    ])
}

// Create jobs specific to Ceph - Reef
generate_jobs(
    jobsConfiguration: jobsConfiguration,
    cephVersion: "reef",
    buildVersion: ["7.1", "7.0"],
    rhelVersion: ["rhel-9"]
)

// Create jobs specific to Ceph - Squid
generate_jobs(
    jobsConfiguration: jobsConfiguration,
    cephVersion: "squid",
    buildVersion: ["8.1", "8.0"],
    rhelVersion: ["rhel-9"]
)

// Create jobs specific to Ceph - Tentacle
generate_jobs(
    jobsConfiguration: jobsConfiguration,
    cephVersion: "tentacle",
    buildVersion: ["9.2", "9.1", "9.0"],
    rhelVersion: ["rhel-10", "rhel-9"]
)

// Create jobs specific to Ceph - Umbrella
generate_jobs(
    jobsConfiguration: jobsConfiguration,
    cephVersion: "umbrella",
    buildVersion: ["10.0"],
    rhelVersion: ["rhel-10", "rhel-9"]
)

// Create job for each configuration created
for (jobConfig in jobsConfiguration) {
    def job = pipelineJob(jobConfig.name) {
        // Job display name
        displayName(jobConfig.displayName)

        // Get job definition from git repo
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
                scriptPath("jobs/pipelines/test_executor/Jenkinsfile")
                lightweight(false)
            }

            // Add the required parameters for the baremetal job
            parameters {
                choiceParam("CLOUD_TYPE", jobConfig.cloudType, "Target platform (baremetal)")
                choiceParam("NODE_POOL", jobConfig.nodePools, "Baremetal hardware pool lockable resource")
                stringParam("PREFIX", "bm-ci", "Prefix for test run identifier")
                stringParam("CEPHCI_REPO", "https://github.com/red-hat-storage/cephci.git", "Ceph CI git repo")
                stringParam("BRANCH", "main", "Ceph CI git branch")
                choiceParam("LOG_LEVEL", jobConfig.logLevel, "Ceph CI log level")
                choiceParam("BUILD_VERSION", jobConfig.buildVersion, "Ceph Version")
                choiceParam("RHEL_VERSION", jobConfig.rhelVersion, "RHEL OS Version")
                choiceParam("BUILD_TYPE", jobConfig.buildType, "RH or IBM build")
                choiceParam("RELEASE", jobConfig.release, "Release type")
                stringParam("REPO", "", "Repository for RPM builds")
                stringParam("HOTFIX_REPO", "", "Hotfix repo")
                stringParam("CONTAINER_IMAGE", "", "Container image URL")
                stringParam("SUITE", "", "Ceph CI baremetal test suite (e.g. conf/baremetal/atollon_*.yaml)")
                stringParam("GLOBAL_CONF", "", "Ceph CI global conf dictionary key / file")
                stringParam("INVENTORY", "", "Ceph CI Inventory file name")
                booleanParam("ENABLE_FIPS_MODE", false, "Enable FIPS mode")
                booleanParam("SKIP_SOS_REPORT", true, "Uncheck to enable SOS Report collection")
                booleanParam("ENABLE_REPORT_PORTAL", false, "Update results to Report Portal")
                booleanParam("ENABLE_GSHEET", false, "Update results to GSheet")
                stringParam("CUSTOM_CONFIG", "", "Custom configs with comma separated 'key=value' values")
                stringParam("CUSTOM_IMAGES", "", "Custom images with comma separated values")
                stringParam("ADDITIONAL_ARGS", "", "Additional cephci arguments with comma separated 'key=value' values")
                stringParam("EMAIL_ADDRESS", "cephqe-devops@wwpdl.vnet.ibm.com", "Email Address for notifications")
            }
        }
    }
}
