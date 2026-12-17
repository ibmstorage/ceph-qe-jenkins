package main.groovy.cephJobLib

class cephciConfigs {
    // Default python version
    static final String PYTHON = "python3"

    // Ceph CI git details
    static final String GIT_URL = "https://github.com/red-hat-storage/cephci.git"
    static final String GIT_BRANCH = "main"
    static final String GIT_DIR = "cephci"

    // Default Ceph CI values
    static final String VENV_DIR = ".venv"
    static final String LOG_DIR = "logs"
    static final String LOG_LEVEL = "DEBUG"
    static final String INSTANCE_PREFIX = "cephci"
    static final String CLOUD_TYPE = (System.getenv("JENKINS_SITE") in ["tucson", "atollon"]) ? "baremetal" : "ibmc"
    static final List VALID_CLOUDS = ["ibmc", "aws", "baremetal"]

    static List getCloudChoices() {
        if (System.getenv("JENKINS_SITE") in ["tucson", "atollon"]) {
            return ["baremetal", "ibmc", "aws"]
        }
        return ["ibmc", "aws", "baremetal"]
    }

    static final String VM_FLAVOR = "bx2-2x8"
    static final String VPC_NAME = "vpc-cephci"

    // Shared IBMC default/regional guest setup (non-EU; drop Frankfurt mirror).
    // ibm-rhel-*-latest softlinks track current guest pins (9.9 / 10.3).
    // RGW suites keep explicit ibm-eu-rhel-*-latest-rgw.yaml pins in metadata.
    static final Map IBMC_INVENTORY = [
        "rhel-8": "conf/inventory/ibm-rhel-8.10-server-bx2-4x16.yaml",
        "rhel-9": "conf/inventory/ibm-rhel-9-latest.yaml",
        "rhel-10": "conf/inventory/ibm-rhel-10-latest.yaml"
    ]

    // Released jobs stay on EU live inventories
    static final Map IBMC_LIVE_INVENTORY = [
        "rhel-9": "conf/inventory/ibm-eu-live-rhel-9-latest.yaml",
        "rhel-10": "conf/inventory/ibm-eu-live-rhel-10-latest.yaml"
    ]

    // Dallas, London, Madrid, and the Tokyo scale VPC share one inventory
    // per RHEL version. Unlisted VPCs keep IBMC_INVENTORY.
    static final List REGIONAL_VPCS = [
        "vpc-vivek-dallas",
        "vpc-neha-london",
        "vpc-manohar-madrid",
        "vpc-scale-tokyo",
    ]

    // Same guest setup as IBMC_INVENTORY (regional and default are aligned)
    static final Map IBMC_REGIONAL_INVENTORY = IBMC_INVENTORY

    /**
     * Resolve IBM Cloud inventory for platform + VPC.
     * Default and regional maps are shared; VPC list retained for overrides.
     */
    static String resolveIbmcInventory(String platform, String vpcName = null) {
        if (vpcName && REGIONAL_VPCS.contains(vpcName)) {
            def regional = IBMC_REGIONAL_INVENTORY.get(platform)
            if (regional) {
                return regional
            }
        }
        return IBMC_INVENTORY[platform]
    }

    // AWS inventory config (for --cloud aws)
    static final Map AWS_INVENTORY = [
        "rhel-9": "conf/inventory/aws-rhel-9.6-server-arm-64.yaml",
        "rhel-10": "conf/inventory/aws-rhel-10.1-server-arm-64.yaml"
    ]

    // Default AWS EC2 instance type (e.g. t3.small, t3.medium, m5.xlarge)
    static final String AWS_INSTANCE_TYPE = "t3.small"
}
