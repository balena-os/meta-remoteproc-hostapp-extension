# Deploying firmware with the remoteproc-runtime hostapp extension

This document describes how to install the `remoteproc-runtime-ext` hostapp extension on a device and deploy firmware to an auxiliary co-processor (e.g. the Cortex-M7 on an NXP i.MX8M Plus) as a balena container.

It reflects what was checked on an `iot-gate-imx8plus` running balenaOS 9.0.6+rev2. Statements marked *not verified* were not tested.

> **Unsupported by balena.** The steps below install the extension by hand. [meta-balena's documentation](https://github.com/balena-os/meta-balena/blob/master/docs/host-extensions.md) says manually installing, removing or updating hostapp extensions is neither advised nor supported, and that a bad extension can leave a device in a non-working state. Use a test device.

## 1. Device boot configuration (make the M7 visible)

The default device tree does not expose the Cortex-M7. Without the `-m7` device tree, the only `remoteproc` entry is the i.MX8M Plus's HiFi4 DSP (`imx-dsp-rproc`), which is **not** the M7.

`iot-gate-imx8plus-m7.dtb` ships in the OS image's boot partition. U-Boot loads it when `custom_fdt_file` is set. Set it with the balena device configuration variable, not by editing `/mnt/boot/extra_uEnv.txt`:

```bash
balena env add BALENA_HOST_EXTLINUX_fdt iot-gate-imx8plus-m7.dtb --device <device uuid>
```

(or add the same variable on the device in the dashboard). The supervisor writes `custom_fdt_file=` into `extra_uEnv.txt` itself and the device reboots.

**Why not edit `extra_uEnv.txt` directly?** In the supervisor (18.2.2) the `extra_uEnv.txt` backend manages exactly two keys, `custom_fdt_file` and `extra_os_cmdline`. When it applies configuration it deletes a managed key that the device's configuration does not set. Hand-written values were seen to disappear after a reboot. This reading comes from the supervisor's code and from that observation; the exact moment of deletion was not captured. A direct edit also needs care: `printf ... | tee /mnt/boot/extra_uEnv.txt` overwrites the firmware path line the OS keeps there, and a blank line before the new key coincided with the device tree not being applied (not isolated).

The other settings from earlier versions of this document are not needed on this OS:

- `clk_ignore_unused` is already on the kernel command line (the board's u-boot adds it).
- The firmware search path, `firmware_class.path=/var/lib/docker/volumes/extra-firmware/_data`, is managed by the OS (`os-extra-firmware`) and was already present.

Check the result after the reboot:

```bash
strings /sys/firmware/fdt | grep -i -E "cm7|rproc"
for d in /sys/class/remoteproc/*; do echo "$d $(cat $d/name) $(cat $d/state)"; done
```

Expect an `imx-rproc` entry in state `offline`. Select the core by **name**: on the checked device the M7 was `remoteproc0` and the DSP `remoteproc1`, and the numbering depends on the device tree.

## 2. Install the extension

Build the image (see the main README), copy the `.docker` archive to the device, then on the host OS:

```bash
cd /tmp
balena load -i remoteproc-runtime-ext-iot-gate-imx8plus.docker
# prints: Loaded image: remoteproc-runtime-ext-iot-gate-imx8plus-<timestamp>:latest
balena create --name remoteproc --runtime extension remoteproc-runtime-ext-iot-gate-imx8plus-<timestamp>:latest true
balena start remoteproc
```

`balena create` prints a platform warning (the archive reports `amd64`); it is expected. After `balena start` the container shows `Exited (0)`, which is the normal state. Then **reboot**: the overlay is only mounted at boot (`io.balena.update.requires-reboot=1`).

Check after the reboot:

```bash
ls -l /usr/bin/balena-containerd-shim-remoteproc-v1 /usr/bin/containerd-shim-remoteproc-v1 /usr/bin/remoteproc-runtime
balena ps -a --filter name=remoteproc
```

The shim and runtime are small wrapper scripts (about 134 and 123 bytes), next to the real binaries `*.bin`. Before the reboot these paths do not exist.

To replace the extension, remove the old container (`balena rm remoteproc`) before creating the new one. *Not verified:* that removing the container withdraws the old version cleanly.

## 3. Building a firmware container

The container image is not run as a normal process. Its `ENTRYPOINT` is the path to a compiled firmware ELF, which the runtime stages and loads onto the target core. A firmware image typically has a build stage and a minimal final stage that ships only the ELF:

```dockerfile
FROM <your-firmware-toolchain-image> AS build
# ... project-specific steps to build the firmware ...
# produces, e.g., /build/firmware.elf

FROM scratch
COPY --from=build /build/firmware.elf /firmware.elf
ENTRYPOINT ["/firmware.elf"]
```

## 4. Running the firmware

```bash
balena run -d --rm --name my-firmware \
  --runtime=io.containerd.remoteproc.v1 \
  --annotation remoteproc.name=imx-rproc \
  my-firmware:latest
```

- `--runtime=io.containerd.remoteproc.v1` selects the shim. The engine finds it through the `balena-containerd-shim-remoteproc-v1` link the extension installs.
- `--annotation remoteproc.name=<name>` selects the core by the name under `/sys/class/remoteproc/*/name`.
- Start it only while the core is `offline`; one container owns one core.

Observed with three prebuilt Zephyr images: the runtime stages the ELF into the firmware directory, the kernel logs `powering up imx-rproc`, `Booting fw image …`, `rpmsg host is online` and `remote processor imx-rproc is now up`, and the core's `state` becomes `running`. Stopping the container (`balena stop`) returned the core to `offline`. *Not verified:* what removing the container does when it was not stopped first, and compose-file usage.

## 5. Verifying

```bash
cat /sys/class/remoteproc/remoteproc0/state     # use the index whose name is imx-rproc
dmesg | grep -i -E "rproc|rpmsg|virtio"
```

Whether the firmware itself works is firmware-specific. For firmware that announces an rpmsg-tty channel, a `/dev/ttyRPMSG*` device should appear. None of the prebuilt Zephyr images tried announced the channel, so that part is not verified.

> **Caution.** Do not read `/sys/kernel/debug/remoteproc/remoteproc0/resource_table` while firmware is running. On the checked device reading it hung the system and it rebooted (seen once).

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| `unknown runtime` or similar on `balena run` | The extension is not installed, or the device has not rebooted since. Check the three files under `/usr/bin`. |
| Only `imx-dsp-rproc` under `/sys/class/remoteproc/` | The M7 device tree is not applied. Check `BALENA_HOST_EXTLINUX_fdt`, and `strings /sys/firmware/fdt \| grep cm7`. |
| `custom_fdt_file` disappears from `extra_uEnv.txt` | The supervisor removes it when the device variable is not set (see section 1). |
| `remoteproc.name` not found | The annotation does not match any `/sys/class/remoteproc/*/name`. |
| `running` but no `/dev/ttyRPMSG*` | The deployment succeeded; the firmware has not announced a channel. Look at the firmware, not this layer. |

## Limitations

- Manual installation is unsupported by balena; the supervisor/helios installation path has not been explored.
- One firmware container per `remoteproc` core; behaviour for several targeting the same core is untested.
- Compose-file usage (the `--runtime` and `--annotation` flags expressed declaratively for a fleet release) has not been verified against what the engine's compose support accepts.

*Co-authored with Claude*
