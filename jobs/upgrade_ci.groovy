// Job configuration holder
def jobsConfiguration = []

// Supported Ceph versions
def CEPH_VERSIONS = ["Tentacle", "Squid", "Reef", "Umbrella"]

// FG → VPC mapping — keep in sync with regression_ci.groovy (see quota matrix in that file).
def FG_VPC = [
    "DMFG"       : ["vpc-vivek-dallas"],
    "callhome"   : ["vpc-vivek-dallas"],
    "smb"        : ["vpc-vivek-dallas"],
    "CephFS"     : ["vpc-neha-london"],
    "RADOS"      : ["vpc-neha-london"],
    "NFS-Ganesha": ["vpc-neha-london"],
    "RBD"        : ["vpc-manohar-madrid"],
    "NvmeOF"     : ["vpc-manohar-madrid"],
    "RGW"        : ["ci-vpc-01"]
]

// Ceph release specific configuration
def CEPH_RELEASE_CONFIG = [
    "reef": [
        buildVersion: ["7.1", "7.0"],
        rhelVersion : ["rhel-9"]
    ],
    "squid": [
        buildVersion: ["8.1", "8.0"],
        rhelVersion : ["rhel-9"]
    ],
    "tentacle": [
        buildVersion: ["9.2", "9.1", "9.0"],
        rhelVersion : ["rhel-9", "rhel-10"]
    ],
    "umbrella": [
        buildVersion: ["10.0"],
        rhelVersion : ["rhel-10", "rhel-9"]
    ]
]

// Method to generate job metadata
def generate_jobs(data) {

    def logLevel  = ["ERROR", "DEBUG", "INFO"]
    def buildType = ["IBM", "RH"]
    def release   = ["stable", "rc"]

    def cephVersion = data.cephVersion.toLowerCase()
    if (cephVersion == "tentacle") {
        release += ["ubi9"]
    }
    def releaseConfig = data.cephReleaseConfig[cephVersion]

    def rhelVersion  = releaseConfig.rhelVersion
    def buildVersion = releaseConfig.buildVersion

    // CephCI repo defaults
    def cephciRepo        = "https://github.com/red-hat-storage/cephci.git"
    def cephciBranch      = "main"
    def buildDescription  = "IBM or RH build"
    def cloudType         = (System.getenv("JENKINS_SITE") in ["tucson", "atollon"]) ? ["baremetal", "ibmc", "aws"] : ["ibmc", "aws", "baremetal"]

    // Add job configuration
    data.jobsConfiguration.add([
        "name"            : "${cephVersion}-${data.fg.toLowerCase()}-upgrade-ci",
        "displayName"     : "${data.cephVersion} - ${data.fg} - Upgrade Test Pipeline",
        "fg"              : [data.fg.toLowerCase()],
        "cloudType"       : cloudType,
        "cephciRepo"      : cephciRepo,
        "cephciBranch"    : cephciBranch,
        "logLevel"        : logLevel,
        "vpc"             : data.vpc,
        "buildVersion"    : buildVersion,
        "rhelVersion"     : rhelVersion,
        "release"         : release,
        "buildType"       : buildType,
        "buildDescription": buildDescription
    ])
}

// Generate jobs for all Ceph versions & FGs
def SKIP_FG_BY_CEPH = ["reef": ["smb"]]

CEPH_VERSIONS.each { cephVersion ->
    def skipFgs = SKIP_FG_BY_CEPH[cephVersion.toLowerCase()] ?: []

    FG_VPC.each { fg, vpc ->
        if (skipFgs.contains(fg)) {
            return
        }

        generate_jobs(
            jobsConfiguration: jobsConfiguration,
            cephVersion      : cephVersion,
            fg               : fg,
            vpc              : vpc,
            cephReleaseConfig: CEPH_RELEASE_CONFIG
        )
    }
}

// Create Jenkins pipeline jobs
jobsConfiguration.each { jobConfig ->

    pipelineJob(jobConfig.name) {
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
                scriptPath("jobs/pipelines/upgrade_ci/Jenkinsfile")
                lightweight(false)
            }
        }

        parameters {
            choiceParam("CLOUD_TYPE", jobConfig.cloudType, "Cloud platform (baremetal runs on baremetal pools, aws runs on agents-aws agent)")
            stringParam("PREFIX", "${jobConfig.fg[0]}-upgrade", "Prefix for instance name")
            choiceParam("FG", jobConfig.fg, "Ceph Component")
            choiceParam("LOG_LEVEL", jobConfig.logLevel, "Ceph CI log level")

            stringParam("CEPHCI_REPO", jobConfig.cephciRepo, "CephCI git repo")
            stringParam("BRANCH", jobConfig.cephciBranch, "CephCI branch")

            choiceParam("BUILD_VERSION", jobConfig.buildVersion, "Ceph version")
            choiceParam("RHEL_VERSION", jobConfig.rhelVersion, "RHEL version")
            choiceParam("BUILD_TYPE", jobConfig.buildType, jobConfig.buildDescription)
            choiceParam("RELEASE", jobConfig.release, "Release type")
            stringParam("REPO", "", "Repository for RPM builds")
            stringParam("HOTFIX_REPO", "", "Hotfix repository")
            stringParam("CONTAINER_IMAGE", "", "Container image URL")
            stringParam("INVENTORY", "", "Ceph CI Inventory file name")
            stringParam("CUSTOM_CONFIG", "", "Custom config key=value pairs")
            stringParam("CUSTOM_IMAGES", "", "Custom images")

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
            booleanParam("ENABLE_FIREWALL", false, "Enable firewall")
            booleanParam("SKIP_SUBSCRIPTION", true, "Skip RHEL subscription")
            booleanParam("SKIP_SOS_REPORT", true, "Skip SOS report collection")
            stringParam("ADDITIONAL_ARGS", "", "Additional cephci args")
            stringParam("EMAIL_ADDRESS", "ibm-ceph-qe-devops-alerts@wwpdl.vnet.ibm.com", "Notification email")
        }
    }
}
