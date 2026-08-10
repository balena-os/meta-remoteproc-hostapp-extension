SUMMARY = "Empty provider of virtual-containerd for the remoteproc hostapp extension"
DESCRIPTION = "containerd-shim-remoteproc declares RDEPENDS on virtual-containerd. \
On the device containerd comes from the host OS, so the extension must not ship \
one. This package satisfies the dependency without installing anything, instead \
of pulling the whole balena engine package into the extension rootfs."
LICENSE = "MIT"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/MIT;md5=0835ade698e0bcf8506ecda2f7b4f302"

inherit allarch

ALLOW_EMPTY:${PN} = "1"
RPROVIDES:${PN} = "virtual-containerd"
