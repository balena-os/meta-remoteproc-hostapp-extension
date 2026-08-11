# Deploying firmware with the remoteproc-runtime hostapp extension
 
This document describes how to deploy firmware to an auxiliary co-processor (e.g. the Cortex-M core on an NXP i.MX8M Plus) as a balena container, once a device is running a balenaOS build with this hostapp extension applied.
 
## Prerequisites
 
- The device has installed and applied the `remoteproc-runtime-ext` hostapp extension, and has rebooted since applying it (`HOSTAPP_EXTENSION_LABEL_REQUIRES_REBOOT = "1"` — the overlay does not take effect until after a reboot).
- The target board's kernel and device tree expose a `remoteproc` instance for the core you want to deploy to — see [Device boot configuration](#device-boot-configuration) below, since on i.MX8-family boards this typically requires loading a different device tree than the default one.
Once the device tree is in place, confirm the `remoteproc` instance is present:
 
```bash
ls /sys/class/remoteproc/
cat /sys/class/remoteproc/remoteproc*/name
```
 
The value printed here is what you pass as `remoteproc.name` below — on i.MX8M Plus boards using the `imx_rproc` driver this commonly shows as `imx-rproc`, but it can be renamed in the device tree, so always check rather than assume.
 
## Device boot configuration
 
On `iot-gate-imx8plus` (and likely other i.MX8-family devices with a remoteproc-capable auxiliary core), the default device tree does not enable the M-core/remoteproc node, and a couple of other boot-time settings are needed before `remoteproc` shows up at all. This is set via balenaOS's `extra_uEnv.txt` mechanism, which injects extra U-Boot environment variables without modifying the OS image itself.
 
From the device's host OS (over SSH — this is a host-level boot configuration change, not something done from within a container):
 
```bash
printf 'custom_fdt_file=iot-gate-imx8plus-m7.dtb\nextra_os_cmdline=clk_ignore_unused\nextra_os_firmware_class_path=firmware_class.path=/var/lib/docker/volumes/extra-firmware/_data\n' | tee /mnt/boot/extra_uEnv.txt > /dev/null
```
 
This sets three things:
 
| Variable | Purpose |
|---|---|
| `custom_fdt_file` | Tells U-Boot to boot with an alternate device tree blob (here, the `-m7` variant for `iot-gate-imx8plus`) that has the M7 core's `remoteproc` node enabled — the default DTB shipped for the board does not have this. |
| `extra_os_cmdline=clk_ignore_unused` | Kernel command-line flag preventing Linux from gating clocks it doesn't see an active user for. Without this, the kernel can disable clocks the auxiliary core depends on, since it has no visibility into what the M-core is using. |
| `extra_os_firmware_class_path` | Points the kernel's firmware loader (`firmware_class.path`) at a Docker volume (`extra-firmware`) instead of the default `/lib/firmware`, so firmware placed there by a container is discoverable by the kernel/remoteproc subsystem. |
 
This requires a reboot to take effect. The `custom_fdt_file` value is device-type-specific (it must match a `.dtb` actually present in the OS image's boot partition for your board) — confirm the equivalent filename for other i.MX8 device types rather than assuming `iot-gate-imx8plus-m7.dtb` applies elsewhere.
 
## Building a firmware container
 
The container image is not run as a normal process — its `ENTRYPOINT` is treated as the path to a compiled firmware ELF, which the runtime loads onto the target core rather than executing on the host CPU. A firmware container typically just needs a build stage that compiles the firmware, and a minimal final stage that ships the resulting `.elf`:
 
```dockerfile
FROM <your-firmware-toolchain-image> AS build
# ... project-specific steps to build the firmware ...
# produces, e.g., /build/firmware.elf
 
FROM scratch
COPY --from=build /build/firmware.elf /firmware/firmware.elf
ENTRYPOINT ["/firmware/firmware.elf"]
```
 
The important part is `ENTRYPOINT` pointing at the firmware binary — the shim reads this path rather than trying to exec it as a Linux binary.
 
## Running the firmware
 
On the device, deploy the firmware container using the `remoteproc` OCI runtime:
 
```bash
balena run --rm \
  --runtime=io.containerd.remoteproc.v1 \
  --annotation remoteproc.name=imx-rproc \
  my-firmware:latest
```
 
- `--runtime=io.containerd.remoteproc.v1` selects the `containerd-shim-remoteproc-v1` shim instead of the default OCI runtime, so the container is handled as a firmware deployment rather than a normal process.
- `--annotation remoteproc.name=<name>` tells the shim which `remoteproc` instance to target, matching the name found in the prerequisites step above. This is required when a board exposes more than one `remoteproc` core, and is good practice to set explicitly even when there's only one.
- `my-firmware:latest` is the firmware image itself — the name/tag is arbitrary and project-specific.
> **To confirm before relying on this doc:** the exact lifecycle semantics of `--rm` here — whether stopping or removing the container also stops/unloads the firmware from the co-processor, or whether the firmware keeps running independently of the container's state — should be verified and documented explicitly, since it affects how this is used in a real fleet (e.g. as a one-shot deploy step vs. a long-running service in a `docker-compose.yml`).
 
## Verifying firmware is running
 
Check the core's state directly:
 
```bash
cat /sys/class/remoteproc/remoteproc0/state
```
 
This should read `running` once the firmware has been loaded and started. Beyond that, verification is firmware-specific — e.g. checking UART output, GPIO toggling, or whatever the firmware application does, since the runtime itself has no visibility into the firmware's internal behavior once started.
 
## Troubleshooting
 
| Symptom | Likely cause |
|---|---|
| `unknown runtime` or similar error on `balena run` | The hostapp extension isn't installed/applied, or the device hasn't rebooted since it was applied. |
| Firmware fails to load / `remoteproc.name` not found | The `--annotation` value doesn't match any name under `/sys/class/remoteproc/*/name` — re-check with `cat`. |
| No `remoteproc` devices present at all | The board's kernel/device tree doesn't expose a `remoteproc` node for this hardware — see the main README's compatibility note; a custom device tree may be required. |
| Firmware loads but the co-processor doesn't behave as expected | Runtime/shim-level deployment succeeded; the issue is in the firmware itself, not this layer. |
 
## Limitations
 
- Deploying multiple firmware containers targeting the *same* `remoteproc.name` at once is not something this runtime coordinates — behavior in that case is undefined and untested; treat each `remoteproc` core as owned by a single firmware container at a time.
- Compose-file (multi-container `docker-compose.yml`) usage — i.e. the equivalent of the `--runtime`/`--annotation` flags expressed declaratively for a balenaCloud fleet release — hasn't been documented here yet, since it needs to be verified against what balenaEngine's compose support actually accepts. Update this section once that's confirmed.
