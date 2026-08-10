# meta-remoteproc-hostapp-extension
A Yocto/OpenEmbedded layer that packages [remoteproc-runtime](https://github.com/arm/remoteproc-runtime) as a **balenaOS hostapp extension**, adding remoteproc-based container support to balenaEngine without modifying the base OS image.

remoteproc-runtime is an OCI-compliant container runtime that deploys firmware to auxiliary co-processors (e.g. a Cortex-M core alongside the main application cores on an NXP i.MX-class SoC) using the Linux `remoteproc` framework. This layer wraps it so it can be shipped as an optional overlay on top of a standard balenaOS image, rather than being baked into the core build.

## Status

Checked on an `iot-gate-imx8plus` running balenaOS 9.0.6+rev2 (Yocto Scarthgap):

- **Verified:** the extension image builds; installed manually and after a reboot it puts the shim and runtime in `/usr/bin`; the shim finds the Cortex-M7 through `remoteproc.name=imx-rproc`, loads a firmware ELF and boots the core (`state` becomes `running`).
- **Not verified:** firmware-level behaviour (for example the rpmsg-tty channel of the Zephyr example firmware), the supervisor/helios installation path, and whether the wrapper scripts described below are still needed.
- **Unsupported by balena:** installing a host extension by hand. [meta-balena's host extensions documentation](https://github.com/balena-os/meta-balena/blob/master/docs/host-extensions.md) says extensions are meant to be managed by the supervisor or as part of a host OS update, and that manual installation is neither advised nor supported. Use this on test devices.

## How it fits together

This repository is a thin integration layer. The actual `remoteproc-runtime` and `containerd-shim-remoteproc-v1` recipes live upstream in [`meta-remoteproc-runtime`](https://github.com/arm/meta-remoteproc-runtime), which is included here as a git submodule. This layer (`meta-remoteproc-runtime-ext`) sits on top of it and is responsible for:

- Building a minimal, self-contained hostapp extension image (`remoteproc-runtime-ext`) rather than a full OS image.
- Pinning `remoteproc-runtime` to a release (upstream's recipes follow `main` with `AUTOREV`) and pinning the native Go toolchain to the version that release's `go.mod` requires.
- Satisfying the shim's `virtual-containerd` dependency with an empty stub package, because containerd comes from the host OS.
- Making the extension extend-only: it adds files and shadows nothing in the host OS.
- Wrapping the shim and runtime binaries so they start with a writable `HOME` and XDG directories.

## Layer contents

| Path | Purpose |
|---|---|
| `meta-remoteproc-runtime-ext/conf/layer.conf` | Registers the layer; declares `scarthgap` compatibility and a dependency on `meta-remoteproc-runtime`. |
| `meta-remoteproc-runtime-ext/conf/templates/iot-gate-imx8plus/` | Build template (`bblayers.conf.sample`, `local.conf.sample`) for building the extension on `iot-gate-imx8plus`. |
| `recipes-containers/remoteproc-runtime/remoteproc-runtime-pin.inc` | Pins `SRCREV` and `PV` for both upstream recipes. |
| `recipes-containers/remoteproc-runtime/*_git.bbappend` | One line each: `require` the pin include. |
| `recipes-containers/virtual-containerd-stub/` | Empty package that provides `virtual-containerd`. |
| `recipes-core/images/remoteproc-runtime-ext.bb` | The hostapp extension image recipe. |
| `recipes-devtools/go/go-binary-native_%.bbappend` | Moves the native Go toolchain to the pinned version, with per-architecture checksums. |
| `meta-remoteproc-runtime/` (submodule) | Upstream ARM layer providing the `remoteproc-runtime` and `containerd-shim-remoteproc` recipes. |

## Dependencies

- `openembedded-core` (OE-Core), Scarthgap
- [`meta-remoteproc-runtime`](https://github.com/arm/meta-remoteproc-runtime), bundled as a git submodule
- balenaOS / `meta-balena` with the `balena-hostapp-extension` class (present in meta-balena 9.0.6)

## Building

Add this repository to the device repository as a submodule, then build the extension on its own with the template it carries:

```bash
git submodule add https://github.com/balena-os/meta-remoteproc-hostapp-extension.git layers/meta-remoteproc-hostapp-extension
git submodule update --init --recursive layers/meta-remoteproc-hostapp-extension
```

```bash
./balena-yocto-scripts/build/balena-build.sh \
  -d iot-gate-imx8plus \
  -i remoteproc-runtime-ext \
  -s <shared build directory> \
  -k \
  -g "-t layers/meta-remoteproc-hostapp-extension/meta-remoteproc-runtime-ext/conf/templates/iot-gate-imx8plus"
```

The result is `build/tmp/deploy/images/iot-gate-imx8plus/remoteproc-runtime-ext-iot-gate-imx8plus.docker`. (`-k` stops the script removing its helper images afterwards.)

**Do not add these layers to the hostapp OS build's `bblayers.conf`.** The Go pin changes `go-binary-native`, which also bootstraps `go-cross`, so it would change and rebuild the Go toolchain that compiles the OS. Use the extension-only template above. It lives under `meta-remoteproc-runtime-ext/conf/templates/<name>` because poky requires a template to be `<layer>/conf/templates/<name>`, and not under the device repository's `meta-balena-*` layer because `barys` searches `layers/meta-balena*` for a `bblayers.conf.sample` when no `-t` is given. For another device, copy the template and use that device's layer list plus the two extension layers.

## How the hostapp extension behaves

- **Extend-only** — `HOSTAPP_EXTENSION_LABEL_OVERRIDE` is deliberately unset, so the image carries no `io.balena.image.override` label. It adds files the host OS does not have and does not shadow existing content. See [how override and extend-only differ](https://github.com/balena-os/meta-balena/blob/master/docs/host-extensions.md).
- **Labels** — `io.balena.image.class=overlay`, `io.balena.update.requires-reboot=1` (the overlay is only active after a reboot) and `io.balena.image.os-version=<exact OS version of the build>`. The version label matters after a host OS update, when stale extensions are cleaned up.
- **Minimal footprint** — only `/usr/bin` ships. `HOSTAPP_EXTENSION_REMOVE_PATHS` strips the rest of the rootfs skeleton, including the `bin`, `sbin`, `lib` and `lib64` links that would otherwise shadow the host's.
- **Device-specific leakage is removed** — the machine and distro configuration add packages to every image's `IMAGE_INSTALL` (for example the kernel packages, which would turn the extension into a kernel override). `IMAGE_INSTALL:remove` drops the ones seen on `iot-gate-imx8plus`, and `ROOTFS_POSTPROCESS_COMMAND:remove` drops a BSP hook that edits `/etc/issue`. Check `bitbake -e remoteproc-runtime-ext | grep ^IMAGE_INSTALL=` when you build for another machine.
- **Runtime environment wrapping** — `containerd-shim-remoteproc-v1` and `remoteproc-runtime` are renamed to `*.bin` and replaced with a small shell wrapper that sets `HOME`, `XDG_RUNTIME_DIR` and `XDG_DATA_HOME` before exec'ing the real binary. This was carried over from the first version of the layer; the original reason was not recorded and it has not been re-checked against the current binaries.
- **containerd** — the shim declares a dependency on `virtual-containerd`. The host OS provides containerd, so the extension satisfies the dependency with an empty stub package instead of shipping an engine.

## Configuration reference

| Variable | Description |
|---|---|
| `HOSTAPP_EXTENSION_LABEL_CLASS` | Extension mount class (`overlay`, the class default). |
| `HOSTAPP_EXTENSION_LABEL_OVERRIDE` | Left unset: extend-only. |
| `HOSTAPP_EXTENSION_LABEL_REQUIRES_REBOOT` | `1` (the class default): the extension needs a reboot to take effect. |
| `HOSTAPP_EXTENSION_REMOVE_PATHS` | Rootfs paths stripped before packaging. |
| `SRCREV`, `PV` (in `remoteproc-runtime-pin.inc`) | The pinned upstream release. |
| `GO_PIN_VERSION` (in the Go bbappend) | Native Go version. Keep it equal to the `go` directive in `go.mod` at the pinned `SRCREV`, otherwise Go tries to download a toolchain during the build. |

## Compatibility and limitations

- `remoteproc` support is board- and kernel-specific, and neither this layer nor upstream sets `COMPATIBLE_MACHINE`. The recipes are generic, but only `iot-gate-imx8plus` has been tried. Other hardware may need a device tree with the appropriate `remoteproc` nodes; providing that is outside the scope of this layer.
- The build template is specific to `iot-gate-imx8plus`.
- OP-TEE is removed from `MACHINE_FEATURES`/`COMBINED_FEATURES` in the image recipe. The device repository already removes it for this machine, so this is probably redundant; it has not been tested without it.
- The image archive reports architecture `amd64` even though its contents are aarch64, because it is built with `docker import` on an x86 host (the in-tree extension class does the same). The device's engine accepts it, with a platform warning.
- Building the extension schedules a few thousand tasks, many unrelated to it (the OS-level recipes of the device configuration). The reason has not been investigated.

## License

The extension image recipe (`remoteproc-runtime-ext.bb`) is licensed MIT. The upstream `remoteproc-runtime` project and its Yocto recipes are licensed Apache-2.0. This repository does not currently include a top-level `LICENSE` file; one needs to be added, with a licence and copyright holder chosen by the maintainers.

See [docs/usage.md](docs/usage.md) for installing the extension on a device and running firmware.

*Co-authored with Claude*
