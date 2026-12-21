def default_jobs = ".*seed.*"
def isBaremetalSite = System.getenv("JENKINS_SITE") in ["tucson", "atollon"]

def view_list = [
  ["name": "Default", "description": "Frequently used jobs", "job_regex": "${default_jobs}"],
  ["name": "Baremetal", "description": "Baremetal Test Pipeline Jobs", "job_regex": ".*baremetal.*"],
  ["name": "Reef", "description": "Ceph Reef Jobs", "job_regex": ".*reef.*"],
  ["name": "Squid", "description": "Ceph Squid Jobs", "job_regex": ".*squid.*"],
  ["name": "Tentacle", "description": "Ceph Tentacle Jobs", "job_regex": ".*tentacle.*"],
  ["name": "Umbrella", "description": "Ceph Umbrella Jobs", "job_regex": ".*umbrella.*"],
  ["name": "Executor", "description": "Test executor jobs", "job_regex": ".*executor.*"]
]

if (!isBaremetalSite) {
  view_list.addAll([
    ["name": "Scalability", "description": "Scalability focus group jobs", "job_regex": "scalability/.*"],
    ["name": "Infrastructure", "description": "Infrastructure and Maintenance Jobs", "job_regex": ".*(sync|dns-cleanup|cleanup_vms).*"],
    ["name": "Scale", "description": "IBM Storage Scale jobs", "job_regex": "scale-.*"],
    ["name": "Reports", "description": "Reporter Jobs", "job_regex": "jira-reporter-.*"]
  ])
}

for (view_config in view_list){
    listView(view_config["name"]) {
        description(view_config["description"])
        columns {
            // Adds a column showing the status of the last build.
            status()
            // Adds a column showing a button for scheduling a build.
            buildButton()
            // Adds a column showing a button for opening the console output.
            lastBuildConsole()
            // Adds a column showing the item name.
            name()
            // Adds a column showing job's progress bar.
            progressBar()
            // Adds a column showing the last failed build.
            lastFailure()
            // Adds a column showing the last successful build.
            lastSuccess()
            // Adds a column showing the duration of the last build.
            lastDuration()
            // Adds a column showing a button for opening the item's configuration.
            configureProject()
            // Adds a column showing a button or an icon for disabling/enabling a project.
            disableProject(icon = true)
        }
        recurse(true)
        jobs {
            // If configured, the regular expression will be applied to all job names.
            regex (view_config["job_regex"])
        }
    }
}
