#!/bin/sh
mode=${1:-}
apt_err=""
deb_err=""
if ! apt-get update -qq >/dev/null 2>&1; then
    apt_err="apt-get update failed"
fi
apt_list=$(apt list --upgradable 2>/dev/null)
apt_lines=$(printf '%s\n' "$apt_list" | awk '/\[upgradable from: /{ n=split($0, a, "/"); old=$6; sub(/\]$/, "", old); print "APT\t" a[1] "\t" old "\t" $2 }')
apt_count=$(printf '%s\n' "$apt_lines" | grep -c '^APT' || true)
deb_raw=$(dbp -d -u 2>&1)
deb_code=$?
deb_clean=$(printf '%s\n' "$deb_raw" | sed 's/\x1b\[[0-9;]*m//g; s/^=//; s/ =/ /g; s/= / /g; s/=$//')
deb_lines=$(printf '%s\n' "$deb_clean" | awk '
/^[A-Za-z0-9._+-]+ [^ ]+ \([^)]+\)$/ {
    flush()
    name = $1
    inst = $2
    repo = $3; sub(/^[=(]+/, "", repo); sub(/[)=]+$/, "", repo)
    latest = ""
    next
}
/^Latest version: / { latest = $3; sub(/=$/, "", latest) }
/Already up to date\./ { name = "" }
function flush() { if (name != "" && latest != "") print "DEBUP\t" name "\t" inst "\t" latest "\t" repo }
END { flush() }
')
deb_count=$(printf '%s\n' "$deb_lines" | grep -c '^DEBUP' || true)
blocks=$(printf '%s\n' "$deb_clean" | grep -c '^Latest version:' || true)
tracked=$(dbp -l 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g; s/^=//; s/ =/ /g; s/= / /g; s/=$//' | grep -cw 'active' || true)
if [ "$deb_code" -ne 0 ]; then
    deb_err="dbp dry-run failed"
elif [ "$blocks" -lt "$tracked" ]; then
    deb_err="verification incomplete ($(printf '%s\n' "$deb_clean" | grep -iE 'request failed|rate limit|quota|curl:' | head -n 1 | cut -c1-160))"
fi
if [ "$mode" = "--drawer" ]; then
    if [ -n "$apt_err" ] || [ -n "$deb_err" ]; then
        if [ -n "$apt_err" ] && [ -n "$deb_err" ]; then
            echo "__ERR__|Vérification impossible : APT et Debup indisponibles."
        elif [ -n "$apt_err" ]; then
            echo "__ERR__|Vérification impossible : APT indisponible."
        else
            echo "__ERR__|Vérification impossible : Debup/GitHub indisponible (réseau ou API GitHub)."
        fi
    elif [ "$apt_count" -gt 0 ] || [ "$deb_count" -gt 0 ]; then
        echo "__OK__|Mises à jour disponibles (APT : $apt_count · Debup/GitHub : $deb_count) :"
    else
        echo "__NONE__|Aucune mise à jour Linux."
    fi
    printf '%s\n' "$apt_lines" | awk -F '\t' 'NF { print $2 " " $3 " → " $4 }'
    printf '%s\n' "$deb_lines" | awk -F '\t' 'NF { print $2 " " $3 " → " $4 " (" $5 ")" }'
    [ -z "$apt_err" ] && [ -z "$deb_err" ]
    exit $?
fi
printf '%s\n' "$apt_lines" | grep '^APT' || true
printf '%s\n' "$deb_lines" | grep '^DEBUP' || true
if [ -n "$apt_err" ]; then printf 'ERROR\tapt\t%s\n' "$apt_err"; fi
if [ -n "$deb_err" ]; then printf 'ERROR\tdebup\t%s\n' "$deb_err"; fi
[ -z "$apt_err" ] && [ -z "$deb_err" ]
