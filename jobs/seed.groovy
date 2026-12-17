package io.jenkins.plugins.casc

def isBaremetalSite = System.getenv("JENKINS_SITE") in ["tucson", "atollon"]
def defaultSiteChoices = isBaremetalSite ? ['baremetal', 'cloud', 'all'] : ['cloud', 'baremetal', 'all']
def defaultJobsPath = isBaremetalSite ? 'jobs/baremetal_ci.groovy\njobs/test_executor.groovy' : 'jobs/*.groovy'

def job = freeStyleJob('seed') {
    displayName('Seed job for generating jobs and views.')

    label("infra")

    wrappers {
        preBuildCleanup()
    }

    parameters {
        stringParam('JOBS_REPOSITORY', 'https://github.com/ibmstorage/ceph-qe-jenkins.git', 'Jobs Repository to clone')
        stringParam('JOBS_REPOSITORY_BRANCH', 'main', 'Name of branch from Jobs Repository to checkout')
        choiceParam('SITE_TYPE', defaultSiteChoices, 'Target site profile (cloud: IBMC/AWS CI jobs; baremetal: hardware pool jobs; all: all jobs)')
        booleanParam('JOBS', true, 'Generate jobs')
        booleanParam('VIEWS', true, 'Generate views')
        stringParam('JOBS_PATH', defaultJobsPath, 'Path to Job DSL definition files (default depends on SITE_TYPE / JENKINS_SITE)')
        stringParam('VIEWS_PATH', 'views/*.groovy', 'Path to Views DSL definition files (default: views/*.groovy)')
    }

    scm {
        git {
            branch('${JOBS_REPOSITORY_BRANCH}')
            remote {
                name('origin')
                url('${JOBS_REPOSITORY}')
                credentials('ceph-qe-sa-pat')
            }
        }
    }

    steps {
        shell('echo "SITE_TYPE: ${SITE_TYPE}"')
        shell('echo "JOBS: ${JOBS}"')
        shell('echo "JOBS_PATH: ${JOBS_PATH}"')
        shell('echo "VIEWS: ${VIEWS}"')
        shell('echo "VIEWS_PATH: ${VIEWS_PATH}"')
        conditionalSteps {
            condition {
                booleanCondition('${JOBS}')
            }

            runner("Run")
            steps {
                shell('echo "Generating jobs for site profile: ${SITE_TYPE}"')
                dsl {
                    external('${JOBS_PATH}')
                    additionalClasspath(['src/main/groovy', ].join('\n'))
                    removeAction('IGNORE')
                }
            }
        }

        conditionalSteps {
            condition {
                booleanCondition('${VIEWS}')
            }

            runner("Run")

            steps {
                shell('echo "Generating views."')
                dsl {
                    external('${VIEWS_PATH}')
                    additionalClasspath(['src/main/groovy', ].join('\n'))
                    removeViewAction('IGNORE')
                }
            }
        }
    }
}

// Script signatures are managed declaratively via casc.yaml under
// security.scriptApproval.approvedSignatures — do not use preapproveAll().
