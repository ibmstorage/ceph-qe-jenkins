// Method to generate job configurations for QE test executor

import main.groovy.cephJobLib.cephciConfigs
import main.groovy.cephJobLib.ibmcConfigs
import main.groovy.cephJobLib.jobConfigs
import main.groovy.cephJobLib.rpConfigs
import main.groovy.cephJobLib.manifestConfigs
import main.groovy.cephJobLib.ManifestUtils


def call(Map parameters) {
    // Define required variables
    def jobConfig = [:]

    // Set job type parameters
    jobConfig.job = parameters.get("job")

    // Set default values for job configuration
    def jobDir = [jobConfigs.JOB_DIR_PATH]

    // Get prefix for resources
    if ( ! params.PREFIX ) {
        currentBuild.result = "ABORTED"
        error("Mandatory parameter 'PREFIX' is not provided")
    }
    jobConfig.prefix = params.PREFIX

    // Get hotfix repo
    jobConfig.hotfixRepo = params.HOTFIX_REPO

    // Get Ceph CI git repo defaults
    jobConfig.gitUrl = params.CEPHCI_REPO ?: cephciConfigs.GIT_URL
    jobConfig.gitBranch = params.BRANCH ?: cephciConfigs.GIT_BRANCH
    jobConfig.logLevel = params.LOG_LEVEL ?: cephciConfigs.LOG_LEVEL
    jobConfig.cloudType = params.CLOUD_TYPE ?: cephciConfigs.CLOUD_TYPE
    jobConfig.vmFlavor = params.VM_FLAVOR ?: (jobConfig.cloudType == "aws" ? cephciConfigs.AWS_INSTANCE_TYPE : cephciConfigs.VM_FLAVOR)
    jobConfig.python = cephciConfigs.PYTHON
    jobConfig.venvDir = cephciConfigs.VENV_DIR

    // Update dir paths based on build type
    jobConfig.buildType = params.BUILD_TYPE

    // AWS supports IBM build only
    if ( jobConfig.cloudType == "aws" && jobConfig.buildType?.toLowerCase() == "rh" ) {
        currentBuild.result = "ABORTED"
        error("AWS supports IBM build only. Please select BUILD_TYPE=IBM.")
    }
    jobDir += [jobConfig.buildType]
    jobConfig.rpLaunchName = "[${jobConfig.buildType}]"

    // Update dir paths based on build version
    jobConfig.rhBuild = params.BUILD_VERSION

    // Adding support for newer parameters
    jobConfig.release = params.BUILD_VERSION
    jobDir += [jobConfig.release]
    jobConfig.rpLaunchName += "[${jobConfig.release}]"

    // Get RHEL version
    jobConfig.platform = params.RHEL_VERSION
    jobDir += [jobConfig.platform]
    jobConfig.rpLaunchName += "[${jobConfig.platform}]"

    // FIPS for test-executor only; metadata CI jobs use per-suite custom-config in execTestSuites
    jobConfig.enableFipsMode = params.ENABLE_FIPS_MODE

    // Get FIREWALL config
    jobConfig.enableFirewall = params.ENABLE_FIREWALL

    // Get Update Report Portal config
    jobConfig.enableReportPortal = params.ENABLE_REPORT_PORTAL ?: false

    // Get Update Google Sheet config
    jobConfig.enableGoogleSheet = params.ENABLE_GSHEET ?: false

    // Get additional rhel repo
    jobConfig.addRepo = params.RHEL_REPO

    // Get test execution tag
    jobConfig.executeTests = params.EXECUTE_TESTS

    // Get additional cephci arguments
    jobConfig.additionalArgs = []
    if ( params.ADDITIONAL_ARGS ) {
        jobConfig.additionalArgs = params.ADDITIONAL_ARGS.split(",") as List
    }

    // Get custom config
    jobConfig.customConfig = []
    if ( params.CUSTOM_CONFIG ) {
        jobConfig.customConfig = params.CUSTOM_CONFIG.split(",") as List
    }

    // Get the VPC Name first (IBM Cloud only) so inventory can follow the VPC.
    if ( jobConfig.cloudType == "ibmc" ) {
        jobConfig.vpcName = params.VPC_NAME ?: cephciConfigs.VPC_NAME
    } else if ( jobConfig.cloudType == "aws" ) {
        jobConfig.vpcName = null  // Not used for AWS cleanup
    } else if ( jobConfig.cloudType == "baremetal" ) {
        jobConfig.vpcName = null
    }

    // Set inventory file.
    // Precedence: explicit INVENTORY → released LIVE (EU) → shared IBMC default/regional.
    if ( params.INVENTORY ) {
        jobConfig.inventory = params.INVENTORY
    } else if ( jobConfig.cloudType == "ibmc" && params.RELEASE?.toLowerCase() == "released" ) {
        jobConfig.inventory = cephciConfigs.IBMC_LIVE_INVENTORY[jobConfig.platform]
    } else if ( jobConfig.cloudType == "ibmc" ) {
        jobConfig.inventory = cephciConfigs.resolveIbmcInventory(
            jobConfig.platform, jobConfig.vpcName
        )
        println("IBMC inventory for vpc=${jobConfig.vpcName} platform=${jobConfig.platform}: ${jobConfig.inventory}")
    } else if ( jobConfig.cloudType == "aws" ) {
        jobConfig.inventory = cephciConfigs.AWS_INVENTORY[jobConfig.platform] ?: cephciConfigs.AWS_INVENTORY["rhel-9"]
    } else if ( jobConfig.cloudType == "baremetal" ) {
        if ( ! params.INVENTORY?.trim() ) {
            currentBuild.result = "ABORTED"
            error("Baremetal runs require INVENTORY (path to the cluster inventory yaml).")
        }
        jobConfig.inventory = params.INVENTORY.trim()
    } else {
        abort("Inventory file not provided for cloud type: ${jobConfig.cloudType}")
    }

    // Get subscription manager execution (released jobs require RHEL CDN subscription)
    if ( jobConfig.job.toLowerCase() == "released" ) {
        jobConfig.skipSubscription = false
    } else {
        jobConfig.skipSubscription = params.SKIP_SUBSCRIPTION
    }

    // Get Sos Report config parameter
    jobConfig.skipSosReport = params.SKIP_SOS_REPORT ?: true

    // Support coverage for a particular build by reading the manifest before a
    // change.
    def release = "${jobConfig.buildType.toLowerCase()}"
    if ( release == "rh" ) {
        release = "redhat"
    }
    def manifestFile = "${release}/${jobConfig.rhBuild}.yaml"
    def recipeContent = readFromManifest(recipe: manifestFile, job: jobConfig.job)

    if ( ! recipeContent ) {
        currentBuild.result = "ABORTED"
        error("Failed to retrieve build details for - ${manifestFile}")
    }

    // Check if release is valid
    if ( ! recipeContent."${params.RELEASE}" ) {
        currentBuild.result = "ABORTED"
        error("No build info found for the provided release: ${params.RELEASE}")
    }

    // Select repository datacenter based on cloud type
    // AWS uses "default" (public URLs), ibmc uses "eu-de" (internal mirror)
    def repoDC = ( jobConfig.cloudType == "aws" ) ? manifestConfigs.DEFAULT_DC : "eu-de"
    // Get ceph downstream repo based on DC & platform
    jobConfig.rhsCephRepo = recipeContent."${params.RELEASE}".repositories."${repoDC}"."${jobConfig.platform}"

    // Fetch ceph version
    jobConfig.cephVersion = recipeContent."${params.RELEASE}".version

    // Manifest release section used by sanity promotion (params.RELEASE, e.g. nightly/stable)
    jobConfig.manifestSection = params.RELEASE

    /* -----------------------------------------------------------------------------
        Configure custom container images

        The images defined in the job's custom configuration take precedence
        over those specified in the release manifest.

        Precedence order:
            1) Job configuration (highest priority)
            2) Manifest defaults (fallback)
    ----------------------------------------------------------------------------- */

    // Collect images that need to be synced.
    // AWS and baremetal do not sync into the lab NGINX registry.
    def skipLocalImageSync = jobConfig.cloudType in ["aws", "baremetal"]
    def imagesToSync = []

    recipeContent."${params.RELEASE}".images.each { image, url ->
        // Check if image exists in registry (skip skopeo check when not using the lab mirror)
        if ( ! skipLocalImageSync && ! checkImageInRegistry(url) ) {
            println("Image ${image}=${url} is not available in source registry, will sync...")
            imagesToSync << url
        }

        // Skip adding ceph-base to customConfig as it's already set as containerImage
        if ( image == "ceph-base" ) {
            jobConfig.containerImage = "${url}"
            return
        }

        // Skip images not consumed in CI runs
        if ( image == "crimson_image" || image == "ceph_csi_image" || image == "object_browser_image" ||
             image == "rgw_standalone_image" || image == "rgw_developer_experience_image" ) {
            return
        }

        def exists = jobConfig.customConfig.any { it.startsWith("${image}=") }
        if ( ! exists ) {
            jobConfig.customConfig << "${image}=${url}"
            println("Added custom-config for ${image} from qe-ceph-manifest")
        }
    }

    // Sync all missing images in batch using syncBlueImages
    if ( ! skipLocalImageSync && imagesToSync.size() > 0 ) {
        println("Syncing ${imagesToSync.size()} missing image(s) to local registry...")

        try {
            def imagesList = imagesToSync.join("\n")
            syncBlueImages(images: imagesList)

            println("Successfully synced ${imagesToSync.size()} image(s) to local registry")
        } catch (Exception e) {
            currentBuild.result = "ABORTED"
            error("Failed to sync images to local registry: ${e.getMessage()}")
        }
    } else if ( skipLocalImageSync ) {
        println("Skipping image sync to local registry for ${jobConfig.cloudType}")
    }

    // If repo is provided, use that repo instead of the manifestFile one.
    if ( params.REPO ) {
        jobConfig.rhsCephRepo = params.REPO
    }

    // if CONTAINER_IMAGE is provided, use the provided image
    if ( params.CONTAINER_IMAGE ) {
        jobConfig.containerImage = params.CONTAINER_IMAGE
    }

    if ( ! jobConfig.containerImage?.toString()?.trim() ) {
        error("Container image is required but not set")
    }

    // For RH builds, validate that the container image version matches the manifest version.
    // Compose and containers arrive via separate pipelines for RH, so a mismatch is possible.
    // IBM builds are excluded — their sync pipeline guarantees consistency.
    // Skip the check when CONTAINER_IMAGE is explicitly provided by the user (e.g. manual test
    // executor runs) — the guard is only meaningful for fully automated flows where the image
    // comes from the manifest.
    if ( jobConfig.buildType?.toLowerCase() == "rh" && !params.CONTAINER_IMAGE ) {
        def imageInfo = processCephBaseImage(jobConfig.containerImage)
        def manifestVersion = recipeContent."${params.RELEASE}".version
        if ( manifestVersion != imageInfo.cephVersion ) {
            error(
                "The ceph version in recipe file (${manifestVersion}) and image " +
                "(${imageInfo.cephVersion}) don't match."
            )
        }
        jobConfig.cephVersion = imageInfo.cephVersion
    }

    // Snapshot nightly AFTER all overrides (REPO, CONTAINER_IMAGE) are applied so
    // promotion reflects the exact repo/image that sanity validated, not raw manifest data.
    // updateSanityResults still promotes only when the run's manifest section is nightly.
    if (params.UPDATE_SANITY_RESULTS && recipeContent.nightly) {
        jobConfig.nightlySection = ManifestUtils.buildPromotionSection(
            recipeContent.nightly,
            containerImage: jobConfig.containerImage,
            rhsCephRepo: jobConfig.rhsCephRepo,
            platform: jobConfig.platform,
            repoDC: repoDC
        )
    }

    // Debug info
    println("Ceph downstream repo: ${jobConfig.rhsCephRepo}")
    println("Container image: ${jobConfig.containerImage}")
    println("Ceph version: ${jobConfig.cephVersion}")

    // Update job path with ceph version
    jobDir += [jobConfig.job, jobConfig.cephVersion]

    // Update path with FG for regression & extended regression jobs
    if (params.FG) {
        jobConfig.fg = params.FG
        jobDir += [jobConfig.fg]
        jobConfig.rpLaunchName += "[${jobConfig.fg}]"
    }

    // Update path with suite name for MTE jobs
    if (params.SUITE) {
        def suite = params.SUITE.trim().split("/")[-2]

        jobConfig.fgSuite = suite
        jobDir += [jobConfig.fgSuite]
        jobConfig.rpLaunchName += "[${jobConfig.fgSuite}]"
    }

    // Update job path with build number
    jobDir += [env.BUILD_NUMBER]

    // Set base job directory
    jobConfig.jobDir = jobDir.join("/")

    // Set cephci config directory
    jobConfig.gitDir = [jobConfig.jobDir, cephciConfigs.GIT_DIR].join("/")
    jobConfig.logDir = [jobConfig.jobDir, cephciConfigs.LOG_DIR].join("/")

    // Set job config directories
    jobConfig.resultsDir = [jobConfig.jobDir, jobConfigs.RESULTS_DIR].join("/")
    jobConfig.resultsSummary = [jobConfig.jobDir, jobConfigs.RESULTS_SUMMARY].join("/")
    jobConfig.artifacts = [jobConfig.jobDir, jobConfigs.ARTIFACTS].join("/")
    jobConfig.emailBody = [jobConfig.jobDir, jobConfigs.EMAIL_BODY].join("/")

    // Set credential file path and credential ID based on cloud type
    def credFileName = ( jobConfig.cloudType == "aws" ) ? "aws-osp-cred" : "osp-cred"
    jobConfig.ibmcCredFile = [jobConfig.gitDir, credFileName].join("/")
    jobConfig.credentialId = ( jobConfig.cloudType == "aws" ) ? "aws-osp-cred" : "osp-cred"

    // Set report portal configs
    jobConfig.rpLaunchName += " ${jobConfig.job} Test Run"

    // Update launch description with JOB_URL
    jobConfig.rpLaunchDesc  = "JOB_URL: ${env.BUILD_URL}\\n"

    // released job: add Ceph build and container description
    if (jobConfig.job.toLowerCase() == "released") {
        jobConfig.rpLaunchDesc += "CEPH_BUILD: Released\\n"
        jobConfig.rpLaunchDesc += "CONTAINER_URL: Released\\n"
    }

    // Set project name & url based on build type
    if (jobConfig.buildType.toLowerCase() == "ibm"){
        jobConfig.rpProjectName = rpConfigs.IBM_PROJECT_NAME
        jobConfig.rpLaunchUrl = rpConfigs.IBM_LANUCH_URL
    } else if (jobConfig.buildType.toLowerCase() == "upstream") {
        jobConfig.rpProjectName = rpConfigs.UPSTREAM_PROJECT_NAME
        jobConfig.rpLaunchUrl = rpConfigs.UPSTREAM_LANUCH_URL
    } else if (jobConfig.buildType.toLowerCase() == "rh") {
        jobConfig.rpProjectName = rpConfigs.RHCS_PROJECT_NAME
        jobConfig.rpLaunchUrl = rpConfigs.RHCS_LANUCH_URL
    }

    // Launch attributes
    jobConfig.rpLaunchAttributes = """[
        {"key": "BUILD_TYPE", "value": "${jobConfig.buildType}"},
        {"key": "CEPH_VERSION", "value": "${jobConfig.cephVersion}"},
        {"key": "RELEASE", "value": "${jobConfig.rhBuild}"},
        {"key": "PLATFORM", "value": "${jobConfig.cloudType}"},
        {"key": "RHEL", "value": "${jobConfig.platform}"},
        {"key": "TAG", "value": "${params.TAG ?: ''}"}
    ]"""

    // Return the job configuration
    return jobConfig
}
