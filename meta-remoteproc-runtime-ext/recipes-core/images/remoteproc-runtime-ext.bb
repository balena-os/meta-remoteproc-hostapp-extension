DESCRIPTION = "remoteproc-runtime hostapp extension for BalenaOS"
LICENSE = "MIT"

# Provides the labels, tar.gz rootfs, `docker import` and the .docker archive.
# See meta-balena docs/host-extensions-development.md.
inherit balena-hostapp-extension

# :append, not "=": the class and the machine/distro configuration also
# contribute to IMAGE_INSTALL, and a plain assignment drops what they added.
IMAGE_INSTALL:append = " containerd-shim-remoteproc"

# The distro and machine configuration append these to IMAGE_INSTALL for every
# image. Remove them: the kernel
# packages would turn this into a kernel-override extension (a kernel image
# plus Module.symvers), and the rest is OS content this extension must not
# carry. :remove is applied after every :append, wherever it came from.
# If a new machine adds more, bitbake -e <this image> | grep ^IMAGE_INSTALL=
IMAGE_INSTALL:remove = " \
    kernel-image kernel-modules kernel-devicetree \
    imx-rpmsg-tty-autoload iot-gate-imx8plus-config \
"

# The compulab BSP adds this rootfs hook to every image (it brands /etc/issue).
# There is no /etc/issue in this rootfs and /etc is stripped anyway, so the
# hook's sed fails do_rootfs.
ROOTFS_POSTPROCESS_COMMAND:remove = "compulab_basefiles_extra;"

# Extend-only: HOSTAPP_EXTENSION_LABEL_OVERRIDE is deliberately left unset, so
# no io.balena.image.override label is emitted. The extension adds files that
# the hostapp does not have and shadows nothing.
# io.balena.update.requires-reboot keeps the class default (1).

# containerd-shim-remoteproc and remoteproc-runtime recommend
# kernel-module-remoteproc. This is not a kernel extension: never let a
# recommendation pull in kernel packages.
NO_RECOMMENDATIONS = "1"

# containerd-shim-remoteproc has RDEPENDS on virtual-containerd. containerd is
# provided by the host OS, so satisfy it with the empty stub package from this
# layer rather than shipping the balena engine package in the extension.
# (Remove if the upstream layer drops that RDEPENDS.)
IMAGE_INSTALL:append = " virtual-containerd-stub"

# Ship only /usr/bin. The class already strips etc, run and var; add the rest
# of the standard rootfs skeleton. bin, sbin, lib and lib64 are usrmerge
# symlinks into /usr: removing them (rm -rf does not follow symlinks) stops the
# overlay from shadowing the hostapp's own links.
HOSTAPP_EXTENSION_REMOVE_PATHS:append = " \
    tmp dev boot home media mnt proc srv sys \
    bin sbin lib lib64 \
    usr/lib usr/libexec usr/include usr/share usr/src \
"

# Wrap the shim and the runtime so they start with HOME and the XDG
# directories pointing at writable locations (/tmp, /run).
setup_extension_binaries() {
    for bin in containerd-shim-remoteproc-v1 remoteproc-runtime; do
        if [ -f "${IMAGE_ROOTFS}/usr/bin/$bin" ] && [ ! -f "${IMAGE_ROOTFS}/usr/bin/$bin.bin" ]; then
            mv "${IMAGE_ROOTFS}/usr/bin/$bin" "${IMAGE_ROOTFS}/usr/bin/$bin.bin"
            cat << EOF > "${IMAGE_ROOTFS}/usr/bin/$bin"
#!/bin/sh
export HOME=/tmp
export XDG_RUNTIME_DIR=/run
export XDG_DATA_HOME=/tmp
exec /usr/bin/$bin.bin "\$@"
EOF
            chmod 0755 "${IMAGE_ROOTFS}/usr/bin/$bin"
        fi
    done

    # balena-engine looks shims up as balena-containerd-shim-<name>-v1.
    ln -sf containerd-shim-remoteproc-v1 "${IMAGE_ROOTFS}/usr/bin/balena-containerd-shim-remoteproc-v1"
}
ROOTFS_POSTPROCESS_COMMAND += "setup_extension_binaries; "

# Belt and braces with the compulab layer.conf, which already removes optee
# from MACHINE_FEATURES for the machine. Try dropping this in Phase 3.
MACHINE_FEATURES:remove = "optee"
COMBINED_FEATURES:remove = "optee"
