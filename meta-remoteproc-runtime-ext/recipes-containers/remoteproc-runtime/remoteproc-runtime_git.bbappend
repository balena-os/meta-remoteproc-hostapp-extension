LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

export GOFLAGS = "-modcacherw"

do_compile() {
    mkdir -p ${WORKDIR}/build-tmp
    go build -trimpath -ldflags="${GO_LDFLAGS}" -o ${B}/remoteproc-runtime ./cmd/remoteproc-runtime
}

do_compile[dirs] = "${S}"
