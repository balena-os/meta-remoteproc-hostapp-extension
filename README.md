# meta-remoteproc-hostapp-extension
A Yocto/OpenEmbedded layer that packages [remoteproc-runtime](https://github.com/arm/remoteproc-runtime) as a **balenaOS hostapp extension**, adding remoteproc-based container support to balenaEngine without modifying the base OS image.
 
remoteproc-runtime is an OCI-compliant container runtime that deploys firmware to auxiliary co-processors (e.g. a Cortex-M core alongside the main application cores on an NXP i.MX-class SoC) using the Linux `remoteproc` framework. This layer wraps it so it can be shipped as an optional overlay on top of a standard balenaOS image, rather than being baked into the core build.
 
## How it fits together
 
This repository is a thin integration layer. The actual `remoteproc-runtime` and `containerd-shim-remoteproc-v1` recipes live upstream in [`meta-remoteproc-runtime`](https://github.com/arm/meta-remoteproc-runtime), which is included here as a git submodule. This layer (`meta-remoteproc-runtime-ext`) sits on top of it and is responsible for:
 
- Building a minimal, self-contained hostapp extension image (`remoteproc-runtime-ext`) rather than a full OS image.
- Making balenaEngine (via `balena_%.bbappend`) satisfy `virtual-containerd`, so the shim installs alongside it instead of requiring a separate containerd.
- Wrapping the shim and runtime binaries so they behave correctly in the extension's constrained runtime environment.
- Configuring the overlay's mount priority and reboot behavior via balenaOS's hostapp extension mechanism.
- Applying the build fixes needed to get the upstream ARM layer building cleanly on `kirkstone`, the Yocto release currently used by balena's `iot-gate-imx8plus` device type.
## Layer contents
 
| Path | Purpose |
|---|---|
| `conf/layer.conf` | Registers the layer with BitBake; declares `kirkstone` compatibility and a dependency on `meta-remoteproc-runtime`. |
| `recipes-containers/balena/balena_%.bbappend` | Declares that balenaEngine provides `virtual-containerd`. |
| `recipes-containers/remoteproc-runtime/containerd-shim-remoteproc_git.bbappend` | Build fix for the containerd shim binary. |
| `recipes-containers/remoteproc-runtime/remoteproc-runtime_git.bbappend` | Build fix for the standalone runtime binary. |
| `recipes-core/images/remoteproc-runtime-ext.bb` | The hostapp extension image recipe — strips unnecessary OS components, wraps binaries, and sets overlay mount configuration. |
| `recipes-devtools/go/go-binary-native_%.bbappend` | Pins the native Go toolchain version used to build the Go-based recipes above. |
| `meta-remoteproc-runtime/` (submodule) | Upstream ARM layer providing the `remoteproc-runtime` and `containerd-shim-remoteproc` recipes themselves. |
 
## Dependencies
 
- `openembedded-core` (OE-Core)
- [`meta-remoteproc-runtime`](https://github.com/arm/meta-remoteproc-runtime) — bundled as a git submodule
- balenaOS / `meta-balena` — this layer's image recipe inherits `balena-hostapp-extension`, provided by meta-balena
- Compatible with the `kirkstone` Yocto release series
## Setup
 
Clone with submodules:
 
```bash
git clone --recurse-submodules https://github.com/balena-os/meta-remoteproc-hostapp-extension.git
```
 
Or add it to an existing balenaOS device repository as a submodule:
 
```bash
git submodule add https://github.com/balena-os/meta-remoteproc-hostapp-extension.git layers/meta-remoteproc-hostapp-extension
git submodule update --init --recursive layers/meta-remoteproc-hostapp-extension
```
 
Add **both** nested layers to your build's `bblayers.conf`:
 
```bitbake
BBLAYERS += " \
    ${TOPDIR}/../layers/meta-remoteproc-hostapp-extension/meta-remoteproc-runtime \
    ${TOPDIR}/../layers/meta-remoteproc-hostapp-extension/meta-remoteproc-runtime-ext \
    "
```
 
Build the extension image:
 
```bash
bitbake remoteproc-runtime-ext
```
 
## How the hostapp extension behaves
 
- **Overlay mounting** — `HOSTAPP_EXTENSION_LABEL_CLASS = "overlay"` and `HOSTAPP_EXTENSION_LABEL_OVERRIDE` control how and in what order balenaOS mounts this extension relative to others. `HOSTAPP_EXTENSION_LABEL_REQUIRES_REBOOT = "1"` marks it as needing a reboot to take effect.
- **Minimal footprint** — the image recipe strips kernel images, device trees, kernel modules, locale data, and most of the standard rootfs before packaging, leaving essentially just the binaries under `/usr`.
- **Runtime environment wrapping** — because the extension runs in a constrained overlay environment without a normal writable home directory, both `containerd-shim-remoteproc-v1` and `remoteproc-runtime` are renamed to `*.bin` and replaced with a small shell wrapper that sets `HOME`, `XDG_RUNTIME_DIR`, and `XDG_DATA_HOME` before exec'ing the real binary.
- **containerd integration** — `PREFERRED_RPROVIDER_virtual-containerd = "balena"` combined with the `balena_%.bbappend` change ensures balenaEngine is selected as the containerd provider the shim depends on.
## Configuration reference
 
| Variable | Description |
|---|---|
| `HOSTAPP_EXTENSION_LABEL_CLASS` | Extension mount class (`overlay`). |
| `HOSTAPP_EXTENSION_LABEL_OVERRIDE` | Controls overlay mount ordering relative to other hostapp extensions. |
| `HOSTAPP_EXTENSION_LABEL_REQUIRES_REBOOT` | Set to `1` since applying this extension requires a device reboot. |
| `PREFERRED_RPROVIDER_virtual-containerd` | Selects which package satisfies the shim's containerd dependency. |
 
## Compatibility and limitations
 
- `remoteproc` support is board- and kernel-specific, and neither this layer nor upstream sets `COMPATIBLE_MACHINE`. This layer has been verified building and working on balena's `iot-gate-imx8plus` device type, but the recipes themselves are generic and should work with any `remoteproc`-compatible hardware. Enabling it on other hardware may require a different device tree (`.dtb`) with the appropriate `remoteproc` node(s) — providing that DTB for your specific board is outside the scope of this layer and is the responsibility of the user.
- OP-TEE is explicitly excluded from `MACHINE_FEATURES`/`COMBINED_FEATURES` to avoid pulling in NXP BSP dependencies not needed by this extension.
## License
 
The extension image recipe (`remoteproc-runtime-ext.bb`) is licensed MIT. The upstream `remoteproc-runtime` project and its Yocto recipes are licensed Apache-2.0. This repository does not currently include a top-level `LICENSE` file — consider adding one that reflects the MIT terms under which the extension layer itself is distributed.
