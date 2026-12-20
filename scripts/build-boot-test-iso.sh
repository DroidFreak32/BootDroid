#!/usr/bin/env bash
# Builds a minimal hybrid Legacy BIOS + UEFI (64-bit & 32-bit) boot test ISO
# bundled into BootDroid (app/src/main/assets/bootdroid-boot-test.iso.gzip).
# Requires: grub (i386-pc, x86_64-efi, i386-efi), xorriso, mtools.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
OUT_GZ="$REPO_ROOT/app/src/main/assets/bootdroid-boot-test.iso.gzip"

WORK_DIR="${HOME}/tmp/opencode/boottest-build"
rm -rf "$WORK_DIR"
mkdir -p "$WORK_DIR/iso/boot/grub" "$WORK_DIR/tmp" "$REPO_ROOT/app/src/main/assets"
export TMPDIR="$WORK_DIR/tmp"

cat > "$WORK_DIR/iso/boot/grub/grub.cfg" <<'EOF'
set timeout=-1
set default=0

if [ "$grub_platform" = "efi" ]; then
    set mode_label="UEFI ($grub_cpu)"
else
    set mode_label="Legacy BIOS ($grub_cpu)"
fi

set menu_color_normal=light-cyan/black
set menu_color_highlight=black/light-cyan

menuentry "=== BootDroid Boot Test: SUCCESS! [$mode_label] ===" {
    clear
    echo "============================================================"
    echo "  BootDroid Boot Test — SUCCESS!"
    echo "============================================================"
    echo ""
    echo "  Detected Firmware Mode : $mode_label"
    echo "  Boot Device            : $root"
    echo ""
    echo "  Your phone, USB cable, and PC firmware can boot"
    echo "  images hosted by BootDroid in $mode_label mode."
    echo ""
    echo "  Press ENTER to return to the menu..."
    read
}

menuentry "Reboot PC" {
    reboot
}

menuentry "Power Off PC" {
    halt
}
EOF

# Keep the ISO compact by omitting locales, themes, and large fonts while keeping
# full Legacy BIOS + 32-bit/64-bit UEFI hybrid boot support.
grub-mkrescue \
    --locales="" \
    --themes="" \
    --fonts="" \
    --install-modules="normal echo read sleep reboot halt ls test true part_gpt part_msdos fat iso9660 search search_fs_uuid search_label configfile all_video" \
    -o "$WORK_DIR/bootdroid-boot-test.iso" \
    "$WORK_DIR/iso" \
    -- -volid "BOOTDROID_TEST"

gzip -9 -n -c "$WORK_DIR/bootdroid-boot-test.iso" > "$OUT_GZ"

echo "Built ISO:        $(ls -lh "$WORK_DIR/bootdroid-boot-test.iso" | awk '{print $5}')"
echo "Compressed asset: $(ls -lh "$OUT_GZ" | awk '{print $5}') -> $OUT_GZ"
xorriso -indev "$WORK_DIR/bootdroid-boot-test.iso" -report_el_torito plain 2>/dev/null
rm -rf "$WORK_DIR"
