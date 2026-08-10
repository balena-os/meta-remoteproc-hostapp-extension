# remoteproc-runtime needs a newer Go than meta-balena ships (its go.mod "go"
# directive is 1.26.6; meta-balena is on 1.24.x). The upstream recipes build
# with go-binary-native directly, so move that one native toolchain forward.
#
# This is why the layer must only be enabled in the extension build's own
# bblayers.conf, never in the hostapp OS build: go-binary-native also
# bootstraps go-cross, so changing it changes (and rebuilds) the Go toolchain
# that compiles the OS itself. go-cross stays at 1.24.x; only its bootstrap
# compiler changes.
#
# Keep in step with the "go" directive in go.mod at the SRCREV pinned in
# recipes-containers/remoteproc-runtime/remoteproc-runtime-pin.inc.
GO_PIN_VERSION = "1.26.6"
PV = "${GO_PIN_VERSION}"

# The upstream recipe's SRC_URI already uses ${PV} and a per-host-arch name,
# so only the checksums need replacing. Source: https://go.dev/dl/
# go_linux_ppc64le is deliberately left alone: it keeps the 1.24.x hash, so a
# ppc64le build host fails the fetch with a checksum mismatch rather than
# building with an unverified toolchain.
SRC_URI[go_linux_amd64.sha256sum] = "708effb774be8237570d0add163225abbdfaf4fca28b2611df167beba4feef89"
SRC_URI[go_linux_arm64.sha256sum] = "d0507e9e9d7fe012aae570108cbd76c15de879e17130ab8cb90d4d7445cb1f2e"
