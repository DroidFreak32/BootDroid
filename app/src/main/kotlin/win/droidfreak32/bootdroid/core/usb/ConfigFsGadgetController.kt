package win.droidfreak32.bootdroid.core.usb

import kotlinx.coroutines.delay
import win.droidfreak32.bootdroid.core.root.RootShell
import java.util.Locale

class ConfigFsGadgetController(
    private val rootShell: RootShell,
) {
    companion object {
        const val MAX_LUNS = 4
        const val MSC_LINK_NAME = "function_msc"
        const val LOG_FILE = "/data/local/tmp/bootdroid.log"
        const val STATUS_FILE = "/data/local/tmp/bootdroid.status"
        const val LUNS_SPEC_FILE = "/data/local/tmp/bootdroid.luns"
        const val REBIND_SCRIPT_FILE = "/data/local/tmp/bootdroid-rebind.sh"
        const val ORIG_PID_FILE = "/data/local/tmp/bootdroid.orig_pid"
        const val ORIG_USB_CFG_FILE = "/data/local/tmp/bootdroid.orig_usb_cfg"
        const val MSC_ONLY_PID = "0x2d12"

        /**
         * Shared ConfigFS discovery helpers that work across Pixel/GKI, Qualcomm,
         * Exynos, MediaTek, and AOSP/LineageOS ROMs (supporting both /config and
         * /sys/kernel/config, arbitrary gadget/config names, existing mass_storage*
         * functions, and bare `lun` vs `lun.0` layouts).
         */
        private val CONFIGFS_LOCATE_SH = """
            ensure_modules() {
                for mod in libcomposite usb_f_mass_storage; do
                    if [ ! -d "/sys/module/${'$'}mod" ]; then
                        modprobe "${'$'}mod" >/dev/null 2>&1 || true
                    fi
                done
            }

            locate_gadget() {
                ensure_modules
                CONFIG_ROOT=""
                if [ -d /config/usb_gadget ]; then
                    CONFIG_ROOT="/config"
                elif [ -d /sys/kernel/config/usb_gadget ]; then
                    CONFIG_ROOT="/sys/kernel/config"
                else
                    mount -t configfs configfs /sys/kernel/config >/dev/null 2>&1 || true
                    if [ -d /sys/kernel/config/usb_gadget ]; then
                        CONFIG_ROOT="/sys/kernel/config"
                    elif [ -d /config/usb_gadget ]; then
                        CONFIG_ROOT="/config"
                    fi
                fi

                GADGET=""
                CFG=""
                FUNC_NAME="mass_storage.0"
                FUNC_DIR=""

                if [ -n "${'$'}CONFIG_ROOT" ] && [ -d "${'$'}CONFIG_ROOT/usb_gadget" ]; then
                    if [ -d "${'$'}CONFIG_ROOT/usb_gadget/g1" ]; then
                        GADGET="${'$'}CONFIG_ROOT/usb_gadget/g1"
                    else
                        for g in "${'$'}CONFIG_ROOT/usb_gadget"/*; do
                            if [ -d "${'$'}g" ]; then
                                GADGET="${'$'}g"
                                break
                            fi
                        done
                    fi
                fi

                if [ -n "${'$'}GADGET" ]; then
                    if [ -d "${'$'}GADGET/configs/b.1" ]; then
                        CFG="${'$'}GADGET/configs/b.1"
                    else
                        for c in "${'$'}GADGET/configs"/*; do
                            if [ -d "${'$'}c" ]; then
                                CFG="${'$'}c"
                                break
                            fi
                        done
                    fi
                    if [ -z "${'$'}CFG" ]; then
                        CFG="${'$'}GADGET/configs/b.1"
                    fi

                    for fn in "${'$'}GADGET/functions"/mass_storage*; do
                        if [ -d "${'$'}fn" ]; then
                            FUNC_NAME="$(basename "${'$'}fn")"
                            break
                        fi
                    done
                    FUNC_DIR="${'$'}GADGET/functions/${'$'}FUNC_NAME"
                fi
            }

            lun_dir_for() {
                idx="${'$'}1"
                if [ "${'$'}idx" -eq 0 ] && [ -d "${'$'}FUNC_DIR/lun" ]; then
                    echo "${'$'}FUNC_DIR/lun"
                else
                    echo "${'$'}FUNC_DIR/lun.${'$'}idx"
                fi
            }
        """.trimIndent()
    }

    suspend fun queryStatus(): GadgetStatus {
        val hasRoot = rootShell.hasRootAccess()
        if (!hasRoot) {
            return GadgetStatus(
                rootAvailable = false,
                rootProvider = "Not granted",
            )
        }

        val probeScript = CONFIGFS_LOCATE_SH + "\n" + """
            locate_gadget
            echo "KERNEL=$(uname -r 2>/dev/null)"
            if [ -d /data/adb/ksu ]; then
                echo "PROVIDER=KernelSU"
            elif [ -d /data/adb/ap ]; then
                echo "PROVIDER=APatch"
            elif [ -d /data/adb/magisk ]; then
                echo "PROVIDER=Magisk"
            else
                echo "PROVIDER=su"
            fi
            if [ -r /proc/config.gz ]; then
                if zcat /proc/config.gz 2>/dev/null | grep -q '^CONFIG_USB_CONFIGFS_MASS_STORAGE=y'; then
                    echo "KCFG_MSC=yes"
                else
                    echo "KCFG_MSC=no"
                fi
            else
                echo "KCFG_MSC=unknown"
            fi
            echo "CFG_ROOT=${'$'}CONFIG_ROOT"
            echo "GADGET_PATH=${'$'}GADGET"
            echo "CFG_PATH=${'$'}CFG"
            echo "FUNC_NAME=${'$'}FUNC_NAME"
            if [ -n "${'$'}GADGET" ] && [ -d "${'$'}GADGET" ]; then echo "GADGET=1"; else echo "GADGET=0"; fi
            LUN0="$(lun_dir_for 0)"
            if [ -n "${'$'}FUNC_DIR" ] && [ -d "${'$'}LUN0" ]; then echo "MSC_READY=1"; else echo "MSC_READY=0"; fi
            udc_cur="$(cat "${'$'}GADGET/UDC" 2>/dev/null | tr -d '\r\n')"
            echo "UDC=${'$'}udc_cur"
            ctrl="$(getprop sys.usb.controller 2>/dev/null | tr -d '\r\n')"
            if [ -z "${'$'}ctrl" ] || [ "${'$'}ctrl" = "none" ]; then
                for d in /sys/class/udc/*; do
                    b="$(basename "${'$'}d")"
                    case "${'$'}b" in dummy*|"*") continue ;; *) ctrl="${'$'}b"; break ;; esac
                done
            fi
            echo "CTRL=${'$'}ctrl"
            active_ctrl="${'$'}udc_cur"
            if [ -z "${'$'}active_ctrl" ] || [ "${'$'}active_ctrl" = "none" ]; then
                active_ctrl="${'$'}ctrl"
            fi
            if [ -n "${'$'}active_ctrl" ] && [ -r "/sys/class/udc/${'$'}active_ctrl/state" ]; then
                echo "UDC_STATE=$(cat "/sys/class/udc/${'$'}active_ctrl/state" 2>/dev/null | tr -d '\r\n')"
            fi
            vid="$(cat "${'$'}GADGET/idVendor" 2>/dev/null | tr -d '\r\n')"
            pid="$(cat "${'$'}GADGET/idProduct" 2>/dev/null | tr -d '\r\n')"
            echo "VIDPID=${'$'}vid:${'$'}pid"
            if [ -n "${'$'}CFG" ] && [ -d "${'$'}CFG" ]; then
                for f in "${'$'}CFG"/*; do
                    if [ -L "${'$'}f" ]; then
                        echo "LINK=$(basename "${'$'}f")|$(readlink "${'$'}f")"
                    fi
                done
            fi
            if [ -n "${'$'}FUNC_DIR" ] && [ -d "${'$'}FUNC_DIR" ]; then
                idx=0
                while [ "${'$'}idx" -lt 8 ]; do
                    ld="$(lun_dir_for "${'$'}idx")"
                    if [ -d "${'$'}ld" ]; then
                        lf="$(cat "${'$'}ld/file" 2>/dev/null | tr -d '\r\n')"
                        if [ -n "${'$'}lf" ]; then
                            lc="$(cat "${'$'}ld/cdrom" 2>/dev/null | tr -d '\r\n')"
                            lr="$(cat "${'$'}ld/ro" 2>/dev/null | tr -d '\r\n')"
                            lrem="$(cat "${'$'}ld/removable" 2>/dev/null | tr -d '\r\n')"
                            echo "LUN=${'$'}idx|${'$'}lc|${'$'}lr|${'$'}lrem|${'$'}lf"
                        fi
                    fi
                    idx=$((idx + 1))
                done
            fi
            echo "LOG_BEGIN"
            if [ -r "$LOG_FILE" ]; then
                tail -n 30 "$LOG_FILE" 2>/dev/null
            fi
            echo "LOG_END"
        """.trimIndent()

        val result = rootShell.execute(probeScript)
        return parseStatusOutput(result.stdout)
    }

    internal fun parseStatusOutput(stdout: String): GadgetStatus {
        var provider = "su"
        var kernel = ""
        var kcfgMsc: Boolean? = null
        var cfgRoot = "/config"
        var gadgetPath = "/config/usb_gadget/g1"
        var cfgPath = "/config/usb_gadget/g1/configs/b.1"
        var funcName = "mass_storage.0"
        var gadgetExists = false
        var mscReady = false
        var activeUdc = ""
        var controller = ""
        var udcState = ""
        var vidPid = ""
        val links = mutableListOf<LinkedFunction>()
        val luns = mutableListOf<HostedLun>()
        val logLines = mutableListOf<String>()
        var inLog = false

        for (rawLine in stdout.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line == "LOG_BEGIN") {
                inLog = true
                continue
            }
            if (line == "LOG_END") {
                inLog = false
                continue
            }
            if (inLog) {
                logLines += line
                continue
            }
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) continue
            val key = line.substring(0, eqIdx)
            val value = line.substring(eqIdx + 1)
            when (key) {
                "PROVIDER" -> provider = value
                "KERNEL" -> kernel = value
                "KCFG_MSC" -> kcfgMsc = when (value) {
                    "yes" -> true
                    "no" -> false
                    else -> null
                }
                "CFG_ROOT" -> if (value.isNotBlank()) cfgRoot = value
                "GADGET_PATH" -> if (value.isNotBlank()) gadgetPath = value
                "CFG_PATH" -> if (value.isNotBlank()) cfgPath = value
                "FUNC_NAME" -> if (value.isNotBlank()) funcName = value
                "GADGET" -> gadgetExists = value == "1"
                "MSC_READY" -> mscReady = value == "1"
                "UDC" -> activeUdc = value
                "CTRL" -> controller = value
                "UDC_STATE" -> udcState = value
                "VIDPID" -> vidPid = value.takeIf { it != ":" } ?: ""
                "LINK" -> {
                    val pipe = value.indexOf('|')
                    if (pipe > 0) {
                        links += LinkedFunction(
                            linkName = value.substring(0, pipe),
                            target = value.substring(pipe + 1),
                        )
                    }
                }
                "LUN" -> {
                    // Format: idx|cdrom|ro|removable|filePath
                    val parts = value.split('|', limit = 5)
                    if (parts.size == 5) {
                        val idx = parts[0].toIntOrNull()
                        val filePath = parts[4]
                        if (idx != null && filePath.isNotBlank()) {
                            luns += HostedLun(
                                index = idx,
                                filePath = filePath,
                                cdrom = parts[1] == "1",
                                readOnly = parts[2] == "1",
                                removable = parts[3] == "1",
                            )
                        }
                    }
                }
            }
        }

        val isMscLinked = links.any { it.functionName.startsWith("mass_storage") }
        val isAdbLinked = links.any { it.functionName == "ffs.adb" }

        return GadgetStatus(
            rootAvailable = true,
            rootProvider = provider,
            kernelRelease = kernel,
            kernelSupportsConfigFsMassStorage = kcfgMsc ?: if (mscReady) true else null,
            configFsRoot = cfgRoot,
            gadgetPath = gadgetPath,
            configPath = cfgPath,
            massStorageFuncName = funcName,
            gadgetExists = gadgetExists,
            massStorageReady = mscReady,
            activeUdc = activeUdc,
            detectedController = controller.ifBlank { activeUdc },
            udcState = udcState,
            vidPid = vidPid,
            linkedFunctions = links,
            isMassStorageLinked = isMscLinked,
            isAdbLinked = isAdbLinked,
            hostedLuns = luns.sortedBy { it.index },
            lastOperationLog = logLines.joinToString("\n"),
        )
    }

    suspend fun initializeMassStorage(): Result<GadgetStatus> {
        val cmd = CONFIGFS_LOCATE_SH + "\n" + """
            locate_gadget
            if [ -z "${'$'}GADGET" ] || [ ! -d "${'$'}GADGET" ]; then
                echo "USB ConfigFS gadget directory not found on this device" >&2
                exit 1
            fi
            mkdir -p "${'$'}FUNC_DIR"
            LUN0="$(lun_dir_for 0)"
            if [ ! -f "${'$'}LUN0/file" ]; then
                echo "Kernel did not create ${'$'}LUN0/file (CONFIG_USB_CONFIGFS_MASS_STORAGE may be disabled)" >&2
                exit 1
            fi
        """.trimIndent()
        val result = rootShell.execute(cmd)
        return if (result.isSuccess) {
            Result.success(queryStatus())
        } else {
            Result.failure(IllegalStateException(result.stderr.ifBlank { "Failed to initialize USB mass storage" }))
        }
    }

    suspend fun hostImage(
        imagePath: String,
        mode: HostMode,
        keepAdb: Boolean,
        addAlongside: Boolean = false,
    ): Result<GadgetStatus> {
        val kernelPath = PathNormalizer.toKernelPath(imagePath)
        val current = queryStatus()
        if (!current.rootAvailable) {
            return Result.failure(IllegalStateException("Root access is not granted"))
        }

        val desired = if (addAlongside && current.isHosting) {
            val existing = current.hostedLuns.map { LunMountSpec(it.kernelPath, it.mode) }.toMutableList()
            val alreadyIdx = existing.indexOfFirst { it.kernelPath == kernelPath }
            if (alreadyIdx >= 0) {
                existing[alreadyIdx] = LunMountSpec(kernelPath, mode)
            } else {
                if (existing.size >= MAX_LUNS) {
                    return Result.failure(IllegalStateException("Maximum of $MAX_LUNS drives can be hosted at once"))
                }
                existing += LunMountSpec(kernelPath, mode)
            }
            existing
        } else {
            listOf(LunMountSpec(kernelPath, mode))
        }

        return applyLuns(current, desired, keepAdb)
    }

    suspend fun switchLunMode(
        lunIndex: Int,
        newMode: HostMode,
        keepAdb: Boolean,
    ): Result<GadgetStatus> {
        val current = queryStatus()
        if (!current.rootAvailable) {
            return Result.failure(IllegalStateException("Root access is not granted"))
        }
        if (!current.isHosting) {
            return Result.failure(IllegalStateException("No image is currently hosted"))
        }
        val desired = current.hostedLuns.map { lun ->
            if (lun.index == lunIndex) {
                LunMountSpec(lun.kernelPath, newMode)
            } else {
                LunMountSpec(lun.kernelPath, lun.mode)
            }
        }
        return applyLuns(current, desired, keepAdb)
    }

    suspend fun ejectLun(
        lunIndex: Int,
        restoreAdb: Boolean = true,
    ): Result<GadgetStatus> {
        val current = queryStatus()
        if (!current.rootAvailable) {
            return Result.failure(IllegalStateException("Root access is not granted"))
        }
        val remaining = current.hostedLuns
            .filterNot { it.index == lunIndex }
            .map { LunMountSpec(it.kernelPath, it.mode) }
        return if (remaining.isEmpty()) {
            applyLuns(current, emptyList(), keepAdb = restoreAdb)
        } else {
            applyLuns(current, remaining, keepAdb = current.isAdbLinked)
        }
    }

    suspend fun ejectAll(restoreAdb: Boolean = true): Result<GadgetStatus> {
        val current = queryStatus()
        if (!current.rootAvailable) {
            return Result.failure(IllegalStateException("Root access is not granted"))
        }
        return applyLuns(current, emptyList(), keepAdb = restoreAdb)
    }

    private suspend fun applyLuns(
        statusBefore: GadgetStatus,
        luns: List<LunMountSpec>,
        keepAdb: Boolean,
    ): Result<GadgetStatus> {
        val udc = statusBefore.detectedController.ifBlank { statusBefore.activeUdc }
        if (udc.isBlank() || udc == "none") {
            return Result.failure(IllegalStateException("Could not detect USB controller"))
        }

        val action = if (luns.isEmpty()) "unmount" else "mount"
        val token = "${action}_${System.currentTimeMillis()}"
        val script = buildDetachedRebindScript(
            token = token,
            udc = udc,
            luns = luns,
            keepAdb = keepAdb,
        )

        val launch = rootShell.execute(script)
        if (!launch.isSuccess) {
            return Result.failure(
                IllegalStateException(launch.stderr.ifBlank { "Failed to start USB rebind script" }),
            )
        }

        return awaitDetachedCompletion(token)
    }

    internal fun buildDetachedRebindScript(
        token: String,
        udc: String,
        luns: List<LunMountSpec>,
        keepAdb: Boolean,
    ): String {
        val action = if (luns.isEmpty()) "unmount" else "mount"
        val qToken = PathNormalizer.shellQuote(token)
        val qUdc = PathNormalizer.shellQuote(udc)
        val qAction = PathNormalizer.shellQuote(action)
        val qKeepAdb = if (keepAdb) "'1'" else "'0'"

        val preChecks = luns.joinToString("\n") { spec ->
            val qImg = PathNormalizer.shellQuote(spec.kernelPath)
            """if [ ! -f $qImg ]; then echo "Image file not found: ${spec.kernelPath}" >&2; exit 1; fi"""
        }

        val lunsSpecPayload = luns.joinToString("\n") { spec ->
            "${spec.mode.cdrom}|${spec.mode.readOnly}|${spec.kernelPath}"
        }

        val writeLunsSpec = if (luns.isNotEmpty()) {
            """
cat <<'BOOTDROID_LUNS_EOF' > "$LUNS_SPEC_FILE"
$lunsSpecPayload
BOOTDROID_LUNS_EOF
            """.trimIndent()
        } else {
            """rm -f "$LUNS_SPEC_FILE""""
        }

        val body = """
            rm -f "$STATUS_FILE"
            cat <<'BOOTDROID_REBIND_EOF' > "$REBIND_SCRIPT_FILE"
            #!/system/bin/sh
            set +e
            trap "" HUP PIPE INT TERM
            LOG_FILE="$LOG_FILE"
            STATUS_FILE="$STATUS_FILE"
            LUNS_SPEC_FILE="$LUNS_SPEC_FILE"
            ORIG_PID_FILE="$ORIG_PID_FILE"
            ORIG_USB_CFG_FILE="$ORIG_USB_CFG_FILE"
            MSC_ONLY_PID="$MSC_ONLY_PID"
            LINK_NAME="$MSC_LINK_NAME"
            token="${'$'}1"
            udc="${'$'}2"
            action="${'$'}3"
            keep_adb="${'$'}4"
            err=""

            exec </dev/null >>"${'$'}LOG_FILE" 2>&1
            echo "[$(date "+%H:%M:%S")] start action=${'$'}action udc=${'$'}udc keep_adb=${'$'}keep_adb"

            ${CONFIGFS_LOCATE_SH.prependIndent("            ").trimStart()}

            locate_gadget
            if [ -z "${'$'}GADGET" ] || [ ! -d "${'$'}GADGET" ]; then
                err="USB ConfigFS gadget directory not found"
                echo "[$(date "+%H:%M:%S")] ERROR: ${'$'}err"
                echo "ERR|${'$'}token|${'$'}err" > "${'$'}STATUS_FILE"
                exit 1
            fi

            unbind_udc() {
                cur="$(cat "${'$'}GADGET/UDC" 2>/dev/null | tr -d '\r\n')"
                if [ -n "${'$'}cur" ] && [ "${'$'}cur" != "none" ]; then
                    echo "" > "${'$'}GADGET/UDC" 2>/dev/null || echo "none" > "${'$'}GADGET/UDC" 2>/dev/null || true
                fi
            }

            # ConfigFS does not implement rename(), so Toybox forced symlink fails with EPERM.
            # Always remove any existing link first and create with plain ln -s.
            link_fn() {
                src="${'$'}1"
                dst="${'$'}2"
                rm -f "${'$'}dst" 2>/dev/null || true
                if ! ln -s "${'$'}src" "${'$'}dst" 2>&1; then
                    unbind_udc
                    rm -f "${'$'}dst" 2>/dev/null || true
                    ln -s "${'$'}src" "${'$'}dst" 2>&1
                fi
            }

            save_orig_state() {
                if [ ! -f "${'$'}ORIG_PID_FILE" ] && [ -r "${'$'}GADGET/idProduct" ]; then
                    cur_pid="$(cat "${'$'}GADGET/idProduct" 2>/dev/null | tr -d '\r\n')"
                    if [ -n "${'$'}cur_pid" ] && [ "${'$'}cur_pid" != "${'$'}MSC_ONLY_PID" ]; then
                        echo "${'$'}cur_pid" > "${'$'}ORIG_PID_FILE"
                    fi
                fi
                if [ ! -f "${'$'}ORIG_USB_CFG_FILE" ]; then
                    cur_cfg="$(getprop sys.usb.config 2>/dev/null | tr -d '\r\n')"
                    if [ -n "${'$'}cur_cfg" ] && [ "${'$'}cur_cfg" != "none" ]; then
                        echo "${'$'}cur_cfg" > "${'$'}ORIG_USB_CFG_FILE"
                    fi
                fi
            }

            restore_orig_pid() {
                if [ -r "${'$'}ORIG_PID_FILE" ]; then
                    orig_pid="$(cat "${'$'}ORIG_PID_FILE" 2>/dev/null | tr -d '\r\n')"
                    if [ -n "${'$'}orig_pid" ]; then
                        echo "${'$'}orig_pid" > "${'$'}GADGET/idProduct" 2>/dev/null || true
                    fi
                fi
            }

            clear_all_luns() {
                idx=0
                while [ "${'$'}idx" -lt 8 ]; do
                    ld="$(lun_dir_for "${'$'}idx")"
                    if [ -d "${'$'}ld" ]; then
                        echo "" > "${'$'}ld/file" 2>/dev/null || echo 1 > "${'$'}ld/forced_eject" 2>/dev/null || true
                    fi
                    idx=$((idx + 1))
                done
            }

            prune_extra_luns() {
                start_idx="${'$'}1"
                idx="${'$'}start_idx"
                if [ "${'$'}idx" -lt 1 ]; then idx=1; fi
                while [ "${'$'}idx" -lt 8 ]; do
                    ld="${'$'}FUNC_DIR/lun.${'$'}idx"
                    if [ -d "${'$'}ld" ]; then
                        echo "" > "${'$'}ld/file" 2>/dev/null || true
                        rmdir "${'$'}ld" 2>/dev/null || true
                    fi
                    idx=$((idx + 1))
                done
            }

            # Quiesce HAL when switching to pure Mass Storage so it doesn't fight our bind.
            if [ "${'$'}action" = "mount" ] && [ "${'$'}keep_adb" = "0" ]; then
                save_orig_state
                setprop sys.usb.config none 2>/dev/null || true
            fi

            unbind_udc

            if [ "${'$'}action" = "mount" ]; then
                mkdir -p "${'$'}FUNC_DIR" 2>/dev/null
                LUN0="$(lun_dir_for 0)"
                if [ ! -d "${'$'}LUN0" ]; then
                    err="Kernel did not create ${'$'}LUN0 (CONFIG_USB_CONFIGFS_MASS_STORAGE missing?)"
                    echo "[$(date "+%H:%M:%S")] ERROR: ${'$'}err"
                else
                    clear_all_luns
                    count=0
                    while IFS='|' read -r cdrom ro img; do
                        [ -z "${'$'}img" ] && continue
                        ld="$(lun_dir_for "${'$'}count")"
                        if [ "${'$'}count" -gt 0 ]; then
                            mkdir -p "${'$'}ld" 2>/dev/null || true
                        fi
                        if [ ! -d "${'$'}ld" ]; then
                            err="Kernel does not support Drive #$((count + 1)) (lun.${'$'}count)"
                            echo "[$(date "+%H:%M:%S")] ERROR: ${'$'}err"
                            break
                        fi
                        echo 1 > "${'$'}ld/removable" 2>/dev/null || true
                        if ! echo "${'$'}cdrom" > "${'$'}ld/cdrom" 2>/dev/null; then
                            unbind_udc
                            echo 1 > "${'$'}ld/removable" 2>/dev/null || true
                            echo "${'$'}cdrom" > "${'$'}ld/cdrom" 2>/dev/null || true
                        fi
                        echo "${'$'}ro" > "${'$'}ld/ro" 2>/dev/null || true
                        if ! echo "${'$'}img" > "${'$'}ld/file" 2>&1; then
                            err="Kernel rejected image path: ${'$'}img"
                            echo "[$(date "+%H:%M:%S")] ERROR: ${'$'}err"
                            break
                        fi
                        count=$((count + 1))
                    done < "${'$'}LUNS_SPEC_FILE"
                    prune_extra_luns "${'$'}count"
                fi

                if [ -z "${'$'}err" ]; then
                    if [ "${'$'}keep_adb" = "0" ]; then
                        for f in "${'$'}CFG"/*; do
                            [ -L "${'$'}f" ] && rm -f "${'$'}f"
                        done
                        echo "${'$'}MSC_ONLY_PID" > "${'$'}GADGET/idProduct" 2>/dev/null || true
                    else
                        restore_orig_pid
                        has_adb=0
                        for f in "${'$'}CFG"/*; do
                            if [ -L "${'$'}f" ] && readlink "${'$'}f" | grep -q "functions/ffs.adb${'$'}"; then
                                has_adb=1
                                break
                            fi
                        done
                        if [ "${'$'}has_adb" -eq 0 ] && [ -d "${'$'}GADGET/functions/ffs.adb" ]; then
                            link_fn "${'$'}GADGET/functions/ffs.adb" "${'$'}CFG/function0" || true
                        fi
                    fi
                    # Remove any stale mass_storage link before creating ours
                    for f in "${'$'}CFG"/*; do
                        if [ -L "${'$'}f" ] && readlink "${'$'}f" | grep -q "mass_storage"; then
                            rm -f "${'$'}f" 2>/dev/null || true
                        fi
                    done
                    if ! link_fn "${'$'}FUNC_DIR" "${'$'}CFG/${'$'}LINK_NAME"; then
                        err="Failed to link ${'$'}FUNC_NAME into ${'$'}CFG"
                        echo "[$(date "+%H:%M:%S")] ERROR: ${'$'}err"
                    fi
                fi
            elif [ "${'$'}action" = "unmount" ]; then
                clear_all_luns
                prune_extra_luns 1
                for f in "${'$'}CFG"/*; do
                    if [ -L "${'$'}f" ] && readlink "${'$'}f" | grep -q "mass_storage"; then
                        rm -f "${'$'}f" 2>/dev/null || { unbind_udc; rm -f "${'$'}f" 2>/dev/null || true; }
                    fi
                done
                restore_orig_pid
                has_any=0
                for f in "${'$'}CFG"/*; do
                    [ -L "${'$'}f" ] && has_any=1 && break
                done
                if [ "${'$'}has_any" -eq 0 ] && [ "${'$'}keep_adb" = "1" ] && [ -d "${'$'}GADGET/functions/ffs.adb" ]; then
                    link_fn "${'$'}GADGET/functions/ffs.adb" "${'$'}CFG/function0" || true
                fi
                if [ -r "${'$'}ORIG_USB_CFG_FILE" ]; then
                    orig_cfg="$(cat "${'$'}ORIG_USB_CFG_FILE" 2>/dev/null | tr -d '\r\n')"
                    if [ -n "${'$'}orig_cfg" ] && [ "${'$'}orig_cfg" != "none" ]; then
                        setprop sys.usb.config "${'$'}orig_cfg" 2>/dev/null || true
                    fi
                fi
            fi

            # Safe single UDC bind (avoid hammering UDC in tight loops which can panic some kernels).
            # When keep_adb=1, allow at most two spaced retries while adbd reopens ffs.adb/ep0.
            cur_udc="$(cat "${'$'}GADGET/UDC" 2>/dev/null | tr -d '\r\n')"
            if [ "${'$'}cur_udc" != "${'$'}udc" ]; then
                echo "${'$'}udc" > "${'$'}GADGET/UDC" 2>/dev/null || true
            fi
            if [ "${'$'}keep_adb" = "1" ]; then
                for _attempt in 1 2; do
                    cur_udc="$(cat "${'$'}GADGET/UDC" 2>/dev/null | tr -d '\r\n')"
                    [ "${'$'}cur_udc" = "${'$'}udc" ] && break
                    sleep 0.25
                    echo "${'$'}udc" > "${'$'}GADGET/UDC" 2>/dev/null || true
                done
            fi

            final_udc="$(cat "${'$'}GADGET/UDC" 2>/dev/null | tr -d '\r\n')"
            if [ "${'$'}final_udc" != "${'$'}udc" ]; then
                if [ -z "${'$'}err" ]; then
                    err="Failed to bind USB controller (expected ${'$'}udc, got '${'$'}final_udc')"
                fi
                echo "[$(date "+%H:%M:%S")] ERROR: ${'$'}err"
            fi
            LUN0="$(lun_dir_for 0)"
            echo "[$(date "+%H:%M:%S")] done UDC=${'$'}final_udc pid=$(cat "${'$'}GADGET/idProduct" 2>/dev/null | tr -d '\r\n') lun0=$(cat "${'$'}LUN0/file" 2>/dev/null | tr -d '\r\n')"
            if [ -z "${'$'}err" ]; then
                echo "OK|${'$'}token" > "${'$'}STATUS_FILE"
            else
                echo "ERR|${'$'}token|${'$'}err" > "${'$'}STATUS_FILE"
            fi
            BOOTDROID_REBIND_EOF
            chmod 700 "$REBIND_SCRIPT_FILE"
            /system/bin/setsid /system/bin/sh "$REBIND_SCRIPT_FILE" $qToken $qUdc $qAction $qKeepAdb </dev/null >/dev/null 2>&1 &
        """.trimIndent()

        return buildString {
            if (preChecks.isNotEmpty()) {
                appendLine(preChecks)
            }
            appendLine(writeLunsSpec)
            append(body)
        }
    }

    private suspend fun awaitDetachedCompletion(token: String): Result<GadgetStatus> {
        repeat(20) {
            delay(200L)
            val check = rootShell.execute("cat \"$STATUS_FILE\" 2>/dev/null")
            val line = check.stdout.trim()
            if (line.startsWith("OK|$token")) {
                return Result.success(queryStatus())
            }
            if (line.startsWith("ERR|$token|")) {
                val message = line.removePrefix("ERR|$token|")
                return Result.failure(IllegalStateException(message))
            }
        }
        return Result.success(queryStatus())
    }

    suspend fun scanImages(
        directories: List<String>,
        includeSubdirectories: Boolean,
    ): Result<List<DiskImage>> {
        val normalizedDirs = directories
            .map { PathNormalizer.toKernelPath(it) }
            .distinct()
            .filter { it.isNotBlank() }

        if (normalizedDirs.isEmpty()) return Result.success(emptyList())

        val depthFlag = if (includeSubdirectories) "" else "-maxdepth 1"
        val primaryDir = normalizedDirs.first()
        val qPrimaryDir = PathNormalizer.shellQuote(primaryDir)
        val ensurePrimary = """
            if [ ! -d $qPrimaryDir ]; then
                mkdir -p $qPrimaryDir 2>/dev/null || true
                case $qPrimaryDir in
                    /data/media/*) chown media_rw:media_rw $qPrimaryDir 2>/dev/null || true ;;
                esac
            fi
        """.trimIndent()
        val dirCommands = ensurePrimary + "\n" + normalizedDirs.joinToString("\n") { dir ->
            val qDir = PathNormalizer.shellQuote(dir)
            """
            if [ -d $qDir ]; then
                find $qDir $depthFlag -type f \( -iname '*.iso' -o -iname '*.img' -o -iname '*.bin' -o -iname '*.raw' \) -exec stat -c '%s|%Y|%n' {} + 2>/dev/null
            fi
            """.trimIndent()
        }

        val result = rootShell.execute(dirCommands)
        if (!result.isSuccess && result.stdout.isBlank()) {
            return Result.failure(IllegalStateException(result.stderr.ifBlank { "Failed to scan image folders" }))
        }

        val images = parseScanOutput(result.stdout)
        return Result.success(images)
    }

    internal fun parseScanOutput(stdout: String): List<DiskImage> {
        val seen = LinkedHashMap<String, DiskImage>()
        for (rawLine in stdout.lineSequence()) {
            val line = rawLine.trim()
            if (line.isBlank()) continue
            val firstPipe = line.indexOf('|')
            val secondPipe = if (firstPipe > 0) line.indexOf('|', firstPipe + 1) else -1
            if (firstPipe <= 0 || secondPipe <= firstPipe) continue

            val size = line.substring(0, firstPipe).toLongOrNull() ?: continue
            val mtime = line.substring(firstPipe + 1, secondPipe).toLongOrNull() ?: 0L
            val kernelPath = line.substring(secondPipe + 1)
            if (kernelPath.isBlank()) continue

            val name = kernelPath.substringAfterLast('/')
            val isIso = name.lowercase(Locale.US).endsWith(".iso")
            seen[kernelPath] = DiskImage(
                name = name,
                displayPath = PathNormalizer.toDisplayPath(kernelPath),
                kernelPath = kernelPath,
                sizeBytes = size,
                lastModifiedEpochSec = mtime,
                isIso = isIso,
            )
        }
        return seen.values.sortedWith(
            compareByDescending<DiskImage> { it.lastModifiedEpochSec }.thenBy { it.name.lowercase(Locale.US) },
        )
    }

    suspend fun createBlankImage(
        directory: String,
        rawFileName: String,
        sizeMb: Long,
        filesystem: BlankImageFilesystem,
    ): Result<DiskImage> {
        if (sizeMb < 2L || sizeMb > 65_536L) {
            return Result.failure(IllegalArgumentException("Size must be between 2 MB and 65536 MB"))
        }

        val fileName = PathNormalizer.sanitizeImageFileName(rawFileName)
        val kernelDir = PathNormalizer.toKernelPath(directory)
        val targetPath = "$kernelDir/$fileName"
        val qDir = PathNormalizer.shellQuote(kernelDir)
        val qPath = PathNormalizer.shellQuote(targetPath)

        val formatCmd = when (filesystem) {
            BlankImageFilesystem.FAT32 -> {
                val fatArgs = when {
                    sizeMb < 34L -> "-F 16"
                    sizeMb < 260L -> "-F 32 -c 1"
                    else -> "-F 32"
                }
                """
                LOOP="${'$'}(losetup -f -s $qPath)"
                trap 'if [ -n "${'$'}LOOP" ]; then losetup -d "${'$'}LOOP" 2>/dev/null || true; fi' EXIT
                /system/bin/newfs_msdos $fatArgs -L BOOTDROID "${'$'}LOOP" >/dev/null
                losetup -d "${'$'}LOOP"
                LOOP=""
                """.trimIndent()
            }
            BlankImageFilesystem.EXFAT -> "/system/bin/mkfs.exfat -L BOOTDROID $qPath >/dev/null"
            BlankImageFilesystem.EXT4 -> "/system/bin/mke2fs -t ext4 -F -L BOOTDROID $qPath >/dev/null"
            BlankImageFilesystem.RAW -> ":"
        }

        val script = """
            set -e
            mkdir -p $qDir
            if [ -e $qPath ]; then
                echo "File already exists: $fileName" >&2
                exit 1
            fi
            /system/bin/truncate -s ${sizeMb}M $qPath
            $formatCmd
            chmod 664 $qPath 2>/dev/null || true
            case $qPath in
                /data/media/*) chown media_rw:media_rw $qPath 2>/dev/null || true ;;
            esac
            stat -c '%s|%Y|%n' $qPath
        """.trimIndent()

        val result = rootShell.execute(script, timeoutMs = 60_000L)
        if (!result.isSuccess) {
            rootShell.execute("rm -f $qPath")
            return Result.failure(
                IllegalStateException(result.stderr.ifBlank { "Failed to create blank image" }),
            )
        }

        val parsed = parseScanOutput(result.stdout).firstOrNull()
            ?: DiskImage(
                name = fileName,
                displayPath = PathNormalizer.toDisplayPath(targetPath),
                kernelPath = targetPath,
                sizeBytes = sizeMb * 1024L * 1024L,
                lastModifiedEpochSec = System.currentTimeMillis() / 1000L,
                isIso = fileName.lowercase(Locale.US).endsWith(".iso"),
            )
        return Result.success(parsed)
    }

    suspend fun deleteImage(imageKernelPath: String): Result<Unit> {
        val status = queryStatus()
        if (status.hostedLunFor(imageKernelPath) != null) {
            return Result.failure(IllegalStateException("Eject this image before deleting it"))
        }
        val qPath = PathNormalizer.shellQuote(PathNormalizer.toKernelPath(imageKernelPath))
        val result = rootShell.execute("rm -f $qPath")
        return if (result.isSuccess) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(result.stderr.ifBlank { "Failed to delete image" }))
        }
    }
}
