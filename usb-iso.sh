#!/system/bin/sh
# usb-iso.sh — Expose an ISO/IMG file over Linux USB ConfigFS mass_storage
# Designed for rooted Android devices (e.g. Pixel 6a / Tensor gs101, Android 15, KernelSU)
# where CONFIG_USB_CONFIGFS_MASS_STORAGE=y is present in the kernel.

set -eu

GADGET="/config/usb_gadget/g1"
FUNC_NAME="mass_storage.0"
FUNC_DIR="$GADGET/functions/$FUNC_NAME"
LUN="$FUNC_DIR/lun.0"
CFG="$GADGET/configs/b.1"
LINK_NAME="function_msc"
LOG_FILE="/data/local/tmp/usb-iso.log"

die() {
    echo "error: $*" >&2
    exit 1
}

require_root() {
    if [ "$(id -u)" -ne 0 ]; then
        die "must be run as root"
    fi
}

get_udc() {
    udc=""
    if [ -r "$GADGET/UDC" ]; then
        udc="$(cat "$GADGET/UDC" 2>/dev/null | tr -d '\r\n')"
    fi
    if [ -z "$udc" ] || [ "$udc" = "none" ]; then
        udc="$(getprop sys.usb.controller 2>/dev/null | tr -d '\r\n')"
    fi
    if [ -z "$udc" ] || [ "$udc" = "none" ]; then
        for d in /sys/class/udc/*; do
            base="$(basename "$d")"
            case "$base" in
                dummy*|"*") continue ;;
                *) udc="$base"; break ;;
            esac
        done
    fi
    [ -n "$udc" ] || die "could not determine UDC controller"
    echo "$udc"
}

normalize_path() {
    p="$1"
    case "$p" in
        /sdcard/*)
            echo "/data/media/0/${p#/sdcard/}"
            ;;
        /storage/emulated/0/*)
            echo "/data/media/0/${p#/storage/emulated/0/}"
            ;;
        *)
            echo "$p"
            ;;
    esac
}

rebind_udc_detached() {
    # Run UDC unbind + LUN/symlink updates + UDC rebind in a detached session
    # (setsid) so an ADB disconnect during UDC toggle cannot kill the rebind.
    udc="$1"
    action="$2"
    keep_adb="$3"
    img="${4:-}"
    cdrom="${5:-1}"
    ro="${6:-1}"

    setsid sh -c '
        set +e
        trap "" HUP PIPE INT TERM
        GADGET="$1"; FUNC_DIR="$2"; LUN="$3"; CFG="$4"; LINK_NAME="$5"; LOG_FILE="$6"
        udc="$7"; action="$8"; keep_adb="$9"; img="${10}"; cdrom="${11}"; ro="${12}"

        exec </dev/null >>"$LOG_FILE" 2>&1
        echo "[$(date)] rebind start: action=$action udc=$udc keep_adb=$keep_adb cdrom=$cdrom ro=$ro"

        # 1. Unbind UDC so functions & LUN flags (cdrom/removable) can be changed without EBUSY
        echo "" > "$GADGET/UDC" 2>/dev/null || echo "none" > "$GADGET/UDC" 2>/dev/null
        sleep 0.2

        if [ "$action" = "mount" ]; then
            mkdir -p "$FUNC_DIR" 2>/dev/null
            if [ -d "$LUN" ]; then
                echo "" > "$LUN/file" 2>/dev/null || echo 1 > "$LUN/forced_eject" 2>/dev/null
                echo 1 > "$LUN/removable"
                echo "$cdrom" > "$LUN/cdrom"
                echo "$ro" > "$LUN/ro"
                if ! echo "$img" > "$LUN/file"; then
                    echo "[$(date)] ERROR: kernel rejected image path: $img"
                fi
            else
                echo "[$(date)] ERROR: $LUN does not exist"
            fi

            if [ "$keep_adb" = "0" ]; then
                for f in "$CFG"/function* "$CFG"/f[0-9]*; do
                    [ -L "$f" ] && rm -f "$f"
                done
            else
                has_adb=0
                for f in "$CFG"/*; do
                    if [ -L "$f" ] && readlink "$f" | grep -q "functions/ffs.adb$"; then
                        has_adb=1
                        break
                    fi
                done
                if [ "$has_adb" -eq 0 ] && [ -d "$GADGET/functions/ffs.adb" ]; then
                    rm -f "$CFG/function0"
                    ln -s "$GADGET/functions/ffs.adb" "$CFG/function0"
                fi
            fi

            rm -f "$CFG/$LINK_NAME"
            ln -s "$FUNC_DIR" "$CFG/$LINK_NAME"
        elif [ "$action" = "unmount" ]; then
            if [ -d "$LUN" ]; then
                echo "" > "$LUN/file" 2>/dev/null || echo 1 > "$LUN/forced_eject" 2>/dev/null
            fi
            rm -f "$CFG/$LINK_NAME"
            has_any=0
            for f in "$CFG"/*; do
                [ -L "$f" ] && has_any=1 && break
            done
            if [ "$has_any" -eq 0 ] && [ -d "$GADGET/functions/ffs.adb" ]; then
                rm -f "$CFG/function0"
                ln -s "$GADGET/functions/ffs.adb" "$CFG/function0"
            fi
        fi

        # 2. Always rebind UDC so USB/ADB recovers even if an earlier step failed
        sleep 0.2
        echo "$udc" > "$GADGET/UDC"
        echo "[$(date)] rebind done: UDC=$(cat "$GADGET/UDC" 2>/dev/null) file=$(cat "$LUN/file" 2>/dev/null)"
    ' _ "$GADGET" "$FUNC_DIR" "$LUN" "$CFG" "$LINK_NAME" "$LOG_FILE" \
        "$udc" "$action" "$keep_adb" "$img" "$cdrom" "$ro" </dev/null >/dev/null 2>&1 &
}

cmd_status() {
    echo "UDC:       $(cat "$GADGET/UDC" 2>/dev/null || echo '(unreadable)')"
    echo "VID:PID:   $(cat "$GADGET/idVendor" 2>/dev/null):$(cat "$GADGET/idProduct" 2>/dev/null)"
    echo "Functions linked in $CFG:"
    found=0
    for f in "$CFG"/*; do
        if [ -L "$f" ]; then
            echo "  $(basename "$f") -> $(readlink "$f")"
            found=1
        fi
    done
    [ "$found" -eq 0 ] && echo "  (none)"

    if [ -d "$LUN" ]; then
        echo "Mass Storage ($LUN):"
        echo "  file:      $(cat "$LUN/file" 2>/dev/null || echo '(empty)')"
        echo "  cdrom:     $(cat "$LUN/cdrom" 2>/dev/null)"
        echo "  ro:        $(cat "$LUN/ro" 2>/dev/null)"
        echo "  removable: $(cat "$LUN/removable" 2>/dev/null)"
    else
        echo "Mass Storage: not initialized ($FUNC_DIR absent)"
    fi
}

cmd_mount() {
    require_root
    [ $# -ge 1 ] || die "usage: $0 mount <image_path> [--cdrom|--usb] [--rw] [--no-adb]"

    raw_img="$1"
    shift

    img="$(normalize_path "$raw_img")"
    [ -f "$img" ] || die "image not found: $img (from $raw_img)"

    # Default to cdrom=1 for .iso, cdrom=0 otherwise
    case "$img" in
        *.iso|*.ISO) cdrom=1 ;;
        *) cdrom=0 ;;
    esac
    ro=1
    keep_adb=1

    while [ $# -gt 0 ]; do
        case "$1" in
            --cdrom) cdrom=1 ;;
            --usb)   cdrom=0 ;;
            --rw)    ro=0 ;;
            --ro)    ro=1 ;;
            --no-adb) keep_adb=0 ;;
            *) die "unknown option: $1" ;;
        esac
        shift
    done

    if [ "$cdrom" -eq 1 ] && [ "$ro" -eq 0 ]; then
        echo "warning: CD-ROM mode is read-only; forcing ro=1" >&2
        ro=1
    fi

    udc="$(get_udc)"

    echo "Mounting $img (cdrom=$cdrom ro=$ro keep_adb=$keep_adb) on UDC=$udc..."
    rebind_udc_detached "$udc" "mount" "$keep_adb" "$img" "$cdrom" "$ro"
}

cmd_unmount() {
    require_root
    udc="$(get_udc)"

    echo "Unlinking $LINK_NAME and rebinding UDC ($udc)..."
    rebind_udc_detached "$udc" "unmount" "1"
}

usage() {
    cat <<EOF
Usage:
  $0 mount <image_path> [--cdrom | --usb] [--rw | --ro] [--no-adb]
  $0 unmount
  $0 status

Examples:
  $0 mount /sdcard/Download/BootDroid/alpine.iso
  $0 mount /sdcard/Download/BootDroid/alpine.iso --usb
  $0 mount /sdcard/Download/BootDroid/alpine.iso --no-adb
  $0 status
  $0 unmount
EOF
}

case "${1:-}" in
    mount)   shift; cmd_mount "$@" ;;
    unmount|eject) shift; cmd_unmount "$@" ;;
    status)  cmd_status ;;
    *)       usage; exit 1 ;;
esac
