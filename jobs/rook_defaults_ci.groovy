// Job configuration placeholder
def jobsConfiguration = []

// Method to generate required job metadata
def generate_jobs(data) {
    def vpc = ["vpc-cephci"]
    def logLevel = ["DEBUG", "INFO", "ERROR"]
    def buildType = ["IBM", "RH"]
    def release = ["nightly", "stable", "rc", "released", "z0", "z1", "z2", "z3", "ubi9"]
    def cloudType = (System.getenv("JENKINS_SITE") in ["tucson", "atollon"]) ? ["baremetal", "ibmc", "aws"] : ["ibmc", "aws", "baremetal"]

    data.jobsConfiguration.add([
        "name": data.name,
        "displayName": data.displayName,
        "prefix": data.prefix,
        "cloudType": cloudType,
        "logLevel": logLevel,
        "vpc": vpc,
        "buildVersion": data.buildVersion,
        "rhelVersion": data.rhelVersion,
        "release": release,
        "buildType": buildType
    ])
}

// Tentacle-only Rook Defaults pipeline
generate_jobs(
    jobsConfiguration: jobsConfiguration,
    name: "tentacle-rook-defaults-ci",
    displayName: "Tentacle - Rook Defaults Test Pipeline",
    prefix: "rook-defaults",
    buildVersion: ["9.2", "9.1", "9.0"],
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
                scriptPath("jobs/pipelines/rook_defaults_ci/Jenkinsfile")
                lightweight(false)
            }

            // Add the required parameters for the job
            parameters {
                choiceParam("CLOUD_TYPE", jobConfig.cloudType, "Cloud platform (baremetal runs on baremetal pools, aws runs on agents-aws agent)")
                stringParam("PREFIX", jobConfig.prefix, "Prefix for instance name")
                stringParam("CEPHCI_REPO", "https://github.com/red-hat-storage/cephci.git", "Ceph CI git repo")
                stringParam("BRANCH", "main", "Ceph CI git branch")
                choiceParam("LOG_LEVEL", jobConfig.logLevel , "Ceph CI log level")
                choiceParam("BUILD_VERSION", jobConfig.buildVersion, "Ceph Version")
                choiceParam("RHEL_VERSION", jobConfig.rhelVersion, "RHEL OS Version")
                choiceParam("BUILD_TYPE", jobConfig.buildType , "RH or IBM build")
                choiceParam("RELEASE", jobConfig.release, "Release type")
                stringParam("REPO", "", "Repository for RPM builds")
                stringParam("HOTFIX_REPO", "", "Hotfix repo")
                stringParam("CONTAINER_IMAGE", "", "Container image URL")
                stringParam("INVENTORY", "", "Ceph CI Inventory file name")

                // VM_FLAVOR: choices depend on CLOUD_TYPE (IBM Cloud profile or AWS EC2 instance type)
                activeChoiceReactiveParam("VM_FLAVOR") {
                    description("VM flavor / instance type based on selected cloud (IBM Cloud profile or AWS EC2 instance type)")
                    choiceType("SINGLE_SELECT")
                    groovyScript {
                        script("""
                            if ("aws".equals(CLOUD_TYPE)) { return ["t4g.medium", "m6g.xlarge"] }
                            if ("baremetal".equals(CLOUD_TYPE)) { return ["none"] }
                            return ["bx2-2x8", "cx2-4x8", "cx2-8x16"]
                        """)
                        fallbackScript("return [\"bx2-2x8\", \"cx2-4x8\", \"cx2-8x16\"]")
                    }
                    referencedParameter("CLOUD_TYPE")
                }

                booleanParam("ENABLE_FIREWALL", false, "Enable firewall")
                booleanParam("SKIP_SUBSCRIPTION", true, "Disable registering VMs with RHEL CDN")
                booleanParam("SKIP_SOS_REPORT", true, "Uncheck to enable SOS Report collection")
                stringParam("CUSTOM_CONFIG", "", "Custom configs with comma separated 'key=value' values")
                stringParam("CUSTOM_IMAGES", "", "Custom images with comma separated values")
                stringParam("ADDITIONAL_ARGS", "", "Additional cephci arguments with comma separated 'key=value' values")
                activeChoiceReactiveParam("VPC_NAME") {
                    description("IBM Cloud VPC to create/destroy resources (IBM Cloud only; none for baremetal/AWS)")
                    choiceType("SINGLE_SELECT")
                    groovyScript {
                        script("""
                            if ("baremetal".equals(CLOUD_TYPE) || "aws".equals(CLOUD_TYPE)) { return ["none"] }
                            return ${jobConfig.vpc.inspect()}
                        """)
                        fallbackScript("return [\"none\"]")
                    }
                    referencedParameter("CLOUD_TYPE")
                }
                stringParam(
                    "EMAIL_ADDRESS",
                    "ibm-ceph-qe-devops-alerts@wwpdl.vnet.ibm.com,ebenahar-all-DG@ibm.com,Mudit.Agarwal2@ibm.com,ebenahar@ibm.com,pbalogh@ibm.com",
                    "Email Address"
                )
            }
        }
    }
}
