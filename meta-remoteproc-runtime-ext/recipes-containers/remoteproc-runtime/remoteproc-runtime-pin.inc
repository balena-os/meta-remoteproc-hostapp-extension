# Pin remoteproc-runtime to a release so builds are reproducible. Upstream's
# recipes use SRCREV = "${AUTOREV}", which follows main and silently changes
# both the source and the Go version it needs (go.mod "go" directive).
#
# Keep GO_PIN_VERSION in recipes-devtools/go/go-binary-native_%.bbappend in
# step with the "go" directive in go.mod at this revision. A newer directive
# makes the Go toolchain try to download itself at build time, which fails in
# a sandboxed build.
#
# v1.1.2 -> go 1.26.6, vendor/ present (no network needed for modules).
SRCREV = "55fd9fed6e815b4f344ca1e283b3027fd046e0d1"
PV = "1.1.2"
