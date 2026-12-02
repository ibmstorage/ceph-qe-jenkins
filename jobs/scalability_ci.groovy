// Scalability focus group.
// Each suite entry in metadata/<release>/scalability.yaml becomes one job
// when the seed job runs. Umbrella is 10.0. Tentacle is 9.x.

def jobsConfiguration = []

def releases = [
    [name: "umbrella", label: "Umbrella", shortName: "umb", versions: ["10.0"], metadata: "metadata/umbrella/scalability.yaml"],
    [name: "tentacle", label: "Tentacle", shortName: "ten", versions: ["9.2", "9.1", "9.0"], metadata: "metadata/tentacle/scalability.yaml"]
]

// Top-level keys, suite titles, and suite file paths.
// Ignores comments and nested metadata. The suite: line follows its name: line.
def loadScaleSuites(String path) {
    def currentKey = null
    def found = []
    readFileFromWorkspace(path).eachLine { line ->
        def trimmed = line.trim()
        if (!trimmed || trimmed.startsWith("#")) {
            return
        }
        def keyMatch = (line =~ /^([A-Za-z0-9_]+):\s*$/)
        if (keyMatch) {
            currentKey = keyMatch[0][1]
            return
        }
        def nameMatch = (trimmed =~ /^(?:-\s+)?name:\s*(?:"([^"]+)"|(\S+))\s*$/)
        if (nameMatch && currentKey) {
            found << [key: currentKey, name: nameMatch[0][1] ?: nameMatch[0][2], suite: null]
            return
        }
        def suiteMatch = (trimmed =~ /^suite:\s*(?:"([^"]+)"|(\S+))\s*$/)
        if (suiteMatch && currentKey && found && found[-1].key == currentKey && !found[-1].suite) {
            found[-1].suite = suiteMatch[0][1] ?: suiteMatch[0][2]
        }
    }
    return found
}

releases.each { rel ->
    def seen = [:]
    loadScaleSuites(rel.metadata).each { suite ->
        def base = suite.key.replace("_", "-")
        def slug = seen[base] ? "${base}-${seen[base]}" : base
        seen[base] = (seen[base] ?: 0) + 1
        if (!suite.suite || !suite.suite.contains("/")) {
            throw new IllegalStateException(
                "Suite '${suite.name}' in ${rel.metadata} needs a suite file path"
            )
        }
        jobsConfiguration.add([
            name: "scalability/scale-${rel.name}-${slug}-ci",
            displayName: "Scale - ${rel.label} - ${suite.name}",
            prefix: "scale-${rel.shortName}-${slug}",
            metadataJob: suite.key,
            suiteFile: suite.suite,
            fg: ["scalability"],
            logLevel: ["ERROR", "INFO", "DEBUG"],
            vpc: ["vpc-scale-tokyo"],
            buildVersion: rel.versions,
            rhelVersion: ["rhel-10", "rhel-9"],
            release: ["stable"],
            buildType: ["IBM"]
        ])
    }
}

folder("scalability") {
    displayName("Scalability")
    description("Agent and CephFS/NFS scale jobs. Metadata: metadata/<release>/scalability.yaml")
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
                choiceParam("CLOUD_TYPE", ["ibmc"], "IBM Cloud only. The suite conf is an IBM VPC cluster.")
                stringParam("PREFIX", jobConfig.prefix, "Prefix for instance name")
                choiceParam("METADATA_JOB", [jobConfig.metadataJob], "Key in metadata/<release>/scalability.yaml")
                choiceParam(
                    "SUITE",
                    [jobConfig.suiteFile],
                    "Suite file from metadata/<release>/scalability.yaml. The parent directory is used in the log path."
                )
                choiceParam("FG", jobConfig.fg, "Ceph Component")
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
                stringParam("INVENTORY", "", "Ceph CI Inventory file name")

                choiceParam("VM_FLAVOR", ["bx2-2x8", "cx2-4x8", "cx2-8x16"], "IBM Cloud VM profile")

                booleanParam("ENABLE_FIREWALL", false, "Enable firewall")
                booleanParam("SKIP_SUBSCRIPTION", true, "Disable registering VMs with RHEL CDN")
                booleanParam("SKIP_SOS_REPORT", true, "Uncheck to enable SOS Report collection")
                stringParam("CUSTOM_CONFIG", "", "Custom configs with comma separated 'key=value' values")
                stringParam("CUSTOM_IMAGES", "", "Custom images with comma separated values")
                stringParam("ADDITIONAL_ARGS", "", "Additional cephci arguments with comma separated 'key=value' values")
                choiceParam("VPC_NAME", jobConfig.vpc, "IBM Cloud VPC to create/destroy resources")
                stringParam("EMAIL_ADDRESS", "ibm-ceph-qe-devops-alerts@wwpdl.vnet.ibm.com", "Email Address")
            }
        }
    }
}
