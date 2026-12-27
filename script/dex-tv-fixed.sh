#!/usr/bin/env bash
set -euo pipefail
umask 077

die() { printf '%s\n' "$*" >&2; exit 1; }
[[ $# -ge 2 ]] || die "Usage: bash dex-tv.sh ADB_SERIAL audit|sample|bench|animations|disable|restore [args]"
target=$1
action=$2
shift 2
adb_cmd=(adb -s "$target")
remote() { timeout 60 "${adb_cmd[@]}" shell "$@" </dev/null; }
value() { remote "$@" | tr -d '\r'; }
device_id=$(value getprop ro.serialno)
fingerprint=$(value getprop ro.build.fingerprint)
model=$(value getprop ro.product.model)
[[ -n $fingerprint ]] || die "Could not read Android build. Check adb devices -l."
root=${DEX_DIR:-"$HOME/dex-tv"}
mkdir -p "$root"

new_report() {
    report=$(mktemp -d "$root/$1-XXXXXXXX")
    printf '%s\n' "$report"
}
capture() {
    local file=$1
    shift
    if ! remote "$@" > "$report/$file" 2>&1; then
        printf 'Check %s (command failed or timed out)\n' "$report/$file" >&2
    fi
}

keys=(window_animation_scale transition_animation_scale animator_duration_scale)
is_key() {
    case $1 in
        window_animation_scale|transition_animation_scale|animator_duration_scale) return 0 ;;
        *) return 1 ;;
    esac
}
is_package() { [[ $1 =~ ^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$ ]]; }
is_scale() { [[ $1 =~ ^([0-9]+([.][0-9]*)?|[.][0-9]+)$ ]]; }

new_change() {
    [[ $device_id =~ ^[A-Za-z0-9._-]+$ && $device_id != unknown &&
        $device_id != 0123456789ABCDEF ]] ||
        die "No usable hardware serial. Audit is available. Exact-device rollback guard prevents writes."
    report=$(new_report undo)
    printf '%s\n' "$device_id" "$fingerprint" > "$report/device"
    printf 'Rollback: bash dex-tv.sh %q restore %q\n' "$target" "$report"
}

pkg_state() {
    local dump
    dump=$(value dumpsys package "$1")
    awk '
        /^[[:space:]]*User 0:/ {
            for (i=1; i<=NF; i++) {
                if ($i ~ /^enabled=[0-4]$/) { split($i, field, "="); print field[2]; exit }
            }
        }
    ' <<< "$dump"
}
restore_row() {
    local kind=$1 name=$2 previous=$3
    case $kind in
        global)
            is_key "$name" || return 1
            if [[ $previous == null ]]; then
                remote settings delete global "$name" || return 1
            else
                is_scale "$previous" || return 1
                remote settings put global "$name" "$previous" || return 1
            fi
            [[ $(value settings get global "$name") == "$previous" ]]
            ;;
        package)
            is_package "$name" || return 1
            case $previous in
                0) remote pm default-state --user 0 "$name" || return 1 ;;
                1) remote pm enable --user 0 "$name" || return 1 ;;
                *) return 1 ;;
            esac
            [[ $(pkg_state "$name") == "$previous" ]]
            ;;
        *) return 1 ;;
    esac
}

sample() {
    capture memory-kernel.txt cat /proc/meminfo
    capture memory-processes.txt dumpsys meminfo
    capture cpu.txt dumpsys cpuinfo
    capture uptime.txt cat /proc/uptime
    capture storage.txt df -k /data
}

case $action in
    audit)
        report=$(new_report audit)
        capture hardware.txt 'for p in ro.product.manufacturer ro.product.model ro.product.device ro.product.board ro.board.platform ro.hardware ro.product.cpu.abilist ro.build.version.release ro.build.version.sdk ro.build.version.security_patch ro.build.fingerprint ro.build.characteristics ro.config.low_ram ro.adb.secure; do printf "%s=%s\n" "$p" "$(getprop "$p")"; done'
        capture cpu-hardware.txt 'sed "/^[Ss]erial[[:space:]]*:/d" /proc/cpuinfo; cat /sys/devices/system/cpu/present; cat /proc/device-tree/compatible 2>/dev/null | tr "\000" "\n"'
        capture partitions.txt cat /proc/partitions
        capture block-sizes.txt 'for p in /sys/block/mmcblk[0-9]/size /sys/block/sd?/size /sys/block/nand*/size; do [ -r "$p" ] && { printf "%s " "$p"; cat "$p"; }; done; true'
        capture system-packages.txt pm list packages -s -f -i
        capture all-packages.txt pm list packages -f -i
        capture disabled.txt pm list packages -d --user 0
        capture packages.txt dumpsys package
        capture services.txt dumpsys activity services
        capture processes.txt dumpsys activity processes
        capture jobs.txt dumpsys jobscheduler
        capture alarms.txt dumpsys alarm
        capture binder-services.txt service list
        capture users.txt pm list users
        capture home.txt cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
        capture home-candidates.txt cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME
        capture activities.txt dumpsys activity activities
        capture tv-input.txt dumpsys tv_input
        capture display.txt 'wm size; wm density'
        capture features.txt pm list features
        for namespace in global system secure; do
            capture "settings-$namespace.txt" settings list "$namespace"
        done
        sample
        ;;
    sample)
        report=$(new_report sample)
        sample
        ;;
    bench)
        component=${1:-}
        package=${component%%/*}
        is_package "$package" && [[ $component =~ ^[a-zA-Z0-9_.]+/[a-zA-Z0-9_.\$]+$ ]] ||
            die "Supply the component of a known app, e.g. the YouTube activity reported by cmd package."
        report=$(new_report bench)
        times=()
        for run in 1 2 3 4 5; do
            remote am force-stop --user 0 "$package"
            value am start -W --user 0 -n "$component" > "$report/run-$run.txt"
            cat "$report/run-$run.txt"
            grep -qx 'Status: ok' "$report/run-$run.txt" || die "Launch failed."
            elapsed=$(awk '/^TotalTime: [0-9]+$/ {print $2}' "$report/run-$run.txt")
            [[ $elapsed =~ ^[0-9]+$ && $elapsed -gt 0 ]] || die "No usable TotalTime."
            times+=("$elapsed")
            sleep 5
        done
        printf '%s\n' "${times[@]}" | sort -n | awk 'NR == 3 {print "Median TotalTime (ms):", $1}' | tee "$report/median.txt"
        ;;
    animations)
        scale=${1:-0.5}
        [[ $scale == 0 || $scale == 0.5 ]] || die "Use 0.5 or 0."
        new_change
        for key in "${keys[@]}"; do
            previous=$(value settings get global "$key")
            [[ $previous == null ]] || is_scale "$previous" || die "Unexpected value for $key."
            printf 'global\t%s\t%s\n' "$key" "$previous" >> "$report/changes.tsv"
        done
        for key in "${keys[@]}"; do
            remote settings put global "$key" "$scale"
            [[ $(value settings get global "$key") == "$scale" ]] || die "Could not verify $key. Run rollback."
        done
        ;;
    disable)
        package=${1:-}
        is_package "$package" || die "Supply one reviewed package."
        case "${package,,}" in
            com.android.*|android.*|com.google.*|*youtube*|*launcher*|*systemui*|*factory*|*setup*|*input*|*remote*|*settings*|*wifi*|*bluetooth*|*audio*|*hdmi*|*firmware*|*update*|*webview*|*keyboard*|*tuner*|com.cltv.*|com.mediatek.*|com.cvte.*|com.mstar.*|com.realtek.*|com.amlogic.*|com.hisilicon.*)
                die "Protected package."
                ;;
        esac
        # Verify restore support against this firmware before altering package state.
        help=$(value pm help 2>&1 || true)
        [[ $help == *default-state* ]] || die "Cannot verify pm default-state support."
        previous=$(pkg_state "$package")
        [[ $previous == 0 || $previous == 1 ]] || die "Package is missing, already disabled, or state could not be determined."
        value dumpsys package "$package" > "$root/candidate-$package.txt"
        printf 'Review %s first. Type the exact package name to proceed on %s.\n' "$root/candidate-$package.txt" "$model"
        read -r answer
        [[ $answer == "$package" ]] || die "Cancelled."
        new_change
        printf 'package\t%s\t%s\n' "$package" "$previous" > "$report/changes.tsv"
        remote pm disable-user --user 0 "$package"
        [[ $(pkg_state "$package") == 3 ]] || die "Disable not verified. Inspect the journal and state."
        ;;
    restore)
        report=${1:-}
        [[ -r $report/device && -s $report/changes.tsv ]] || die "Supply a rollback directory."
        mapfile -t saved < "$report/device"
        [[ -n $device_id && $device_id == "${saved[0]:-}" && $fingerprint == "${saved[1]:-}" ]] ||
            die "Device serial or build differs from the recorded values."
        failed=0
        while IFS=$'\t' read -r kind name previous; do
            restore_row "$kind" "$name" "$previous" || { printf 'Restore failed: %s\n' "$name" >&2; failed=1; }
        done < "$report/changes.tsv"
        [[ $failed == 0 ]] || die "Restore incomplete. Reconnect and retry."
        ;;
    *) die "Unknown action: $action" ;;
esac
printf 'Files: %s\n' "$report"
