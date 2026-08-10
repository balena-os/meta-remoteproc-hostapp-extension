do_compile() {
    mkdir -p ${WORKDIR}/build-tmp
    go build -trimpath -ldflags="${GO_LDFLAGS}" -o ${B}/containerd-shim-remoteproc-v1 ./cmd/containerd-shim-remoteproc-v1
}

do_compile[dirs] = "${S}"
