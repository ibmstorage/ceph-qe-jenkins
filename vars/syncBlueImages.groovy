// Synchronize IBM Storage Ceph Container Images to local CR

def call(Map parameters) {

    println("Debug - Inside syncBlueImages workflow")
    def local_cr = " docker://registry.qe.ceph.lab:5000/"
    // --all preserves multi-arch manifest lists. Dest digests are rewritten to
    // tags below so skopeo does not upload a single-arch manifest under a list digest.
    def baseCmd = "skopeo copy --all --dest-tls-verify=false --authfile "

    def paramList = parameters.images.split("\r?\n")

    paramList.each { image ->
        def trimImage = image.trim()
        if (!trimImage) {
            return
        }
        def srcImage = "docker://" + trimImage
        def target_repo = "ibm-stage/"

        // Process the image
        def imageSplit = trimImage.tokenize('/')
        def imageRegistry = imageSplit.removeAt(0)
        def imageAndTag = imageSplit.join('/')

        // Pinning dest @sha256 fails for multi-arch lists (digest invalid).
        // Match syncContainerImage: repo@sha256:DIGEST -> repo:DIGEST
        def destImageRef = imageAndTag.replaceAll(/@sha256:/, ':')

        // Identify the local image repository to be used
        if ( imageRegistry == "cp.icr.io" ) {
            target_repo = "ibm-prod/"
        } else if ( imageRegistry == "cp.stg.icr.io" ) {
            target_repo = "ibm-stage/"
        } else if ( imageRegistry == "preprod.icr.io" ) {
            target_repo = "ibm-stage/"
        } else if ( imageRegistry == "registry.stage.redhat.io" ) {
            target_repo = "rh-stage/"
        } else if ( imageRegistry == "quay.io" ) {
            target_repo = "rh-stage/"
        } else if ( imageRegistry == "registry.redhat.io" ) {
            target_repo = "rh-prod/"
        } else if ( imageRegistry == "brew.registry.redhat.io" ) {
            target_repo = "rh-stage/"
        }

        withCredentials([file(credentialsId: "all-cr-auth", variable: "CR_AUTH_FILE")]) {
            def cmdStr = baseCmd + '\${CR_AUTH_FILE} '
            cmdStr += srcImage
            cmdStr += local_cr
            cmdStr += target_repo
            cmdStr += destImageRef

            sh(script: cmdStr)
        }
    }
}
