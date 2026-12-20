<p align="center">
  <img src="docs/icon.svg" alt="BootDroid icon" width="96" height="96" />
</p>

# BootDroid

**BootDroid** (`win.droidfreak32.bootdroid`) is a modern, open-source Android app for turning your rooted phone into a bootable USB drive or CD-ROM over **Linux USB ConfigFS** (designed for **KernelSU**, and also compatible with Magisk and APatch on Android 10–15+ / GKI 5.x–6.x).

Boot PCs from ISO/IMG files stored on your phone, download verified official Linux & rescue ISOs in-app, host multiple drives simultaneously (Multi-LUN), or create blank formatted USB drives on the fly—without legacy `/sys/class/android_usb` kernel patches.

> **Disclaimer & Inspiration:** BootDroid is an independent, clean-room project inspired by the classic DriveDroid app. It is not affiliated with, endorsed by, or derived from Software Bakery or DriveDroid.

---

## Features

- **Host ISO / IMG / BIN / RAW images** in three modes:
  - **CD-ROM:** `cdrom=1, ro=1` (bootable optical disc)
  - **Writable USB:** `cdrom=0, ro=0` (read & write flash drive)
  - **Read-Only USB:** `cdrom=0, ro=1` (write-protected flash drive)
- **Multi-LUN (Host Multiple Drives at Once):** Host up to 4 images simultaneously—for example, a Linux installer ISO as Drive #1 (CD-ROM) alongside a writable FAT32 USB drive as Drive #2 for drivers, firmware, or backups.
- **Built-in Boot Test Image (Legacy BIOS & UEFI):** Bundled offline `5.8 MB` hybrid GRUB test ISO (`bootdroid-boot-test.iso`, reproducible via `scripts/build-boot-test-iso.sh`) that verifies your phone, cable, and PC firmware can boot in both Legacy BIOS and 32-bit/64-bit UEFI modes.
- **Built-in Official Distro & Utility ISO Downloader:** Download verified official ISOs with background progress notification, free-space check, cancel support, and automatic SHA-256 verification:
  - *Rescue & Utilities:* **GParted Live**, **Rescuezilla**, **SystemRescue**, **netboot.xyz**
  - *Popular Desktops (with official spin picker):* **Ubuntu LTS** (GNOME, Kubuntu, Xubuntu, Lubuntu, Server), **Fedora** (Workstation, KDE, Xfce, Cinnamon, COSMIC, Server), **Linux Mint** (Cinnamon, Xfce, MATE)
  - *Lightweight & Advanced:* **Alpine Linux** (Virtual / Standard), **Debian Netinst**, **Arch Linux**, **NixOS Minimal**, plus custom direct URLs.
- **Create Blank USB Images** on-device with sparse allocation (`truncate`) and formatting (`FAT32` via `losetup` + `newfs_msdos`, `exFAT` via `mkfs.exfat`, `ext4` via `mke2fs`, or unformatted raw), labeled `BOOTDROID`.
- **Broad ConfigFS Compatibility:** Auto-detects `/config/usb_gadget` and `/sys/kernel/config/usb_gadget`, dynamically discovers gadget/config/function/`lun` paths, loads kernel modules if needed, uses safe single-bind HAL quiescing, and maps `/storage/emulated/<user>` to `/data/media/<user>` to bypass FUSE.
- **Pure USB Mass Storage by default:** Uses a dedicated Mass Storage PID (`0x2d12`) for best bare-metal PC BIOS/UEFI boot compatibility and automatically restores normal USB/ADB on eject (with an optional developer setting in **Settings → Troubleshooting → Advanced** to keep ADB active while hosting).
- **Clean Material 3 UI:** First-launch Setup Guide (with Skip / Skip All), 2-tab layout (**Images** and **Settings**), System / Light / Dark themes, Material You dynamic colors, pure `#000000` AMOLED black mode, and collapsible Troubleshooting diagnostics.
- **Standalone CLI helper:** Includes `usb-iso.sh` for scripting or ADB-only usage.

---

## Requirements

- Android 10+ (`minSdk = 29`)
- Root access via **KernelSU**, **Magisk**, or **APatch**
- Kernel with `CONFIG_USB_CONFIGFS_MASS_STORAGE=y` (enabled by default in standard Android GKI kernels)

> **KernelSU note:** KernelSU does not auto-prompt for root. Open **KernelSU Manager → Superuser**, enable **BootDroid (`win.droidfreak32.bootdroid`)**, then return to the app.

---

## Building

Requires JDK 21 and Android SDK (`ANDROID_HOME` configured):

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
```

Default image folder is `/storage/emulated/0/Download/BootDroid` (customizable in **Settings**).

---

## License

BootDroid is free software licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See the [`LICENSE`](LICENSE) file for the full license text.
