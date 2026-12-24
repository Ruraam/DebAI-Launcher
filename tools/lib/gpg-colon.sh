# SPDX-License-Identifier: MIT
# Sourced (not run): parse `gpg --with-colons --with-fingerprint` output for
# the narrow S1-ter R1 contract used by alarm.sh / alarm-setup. It extracts
# exactly one primary-key fingerprint (first pub block, its fpr) and fails
# closed on structural ambiguity. Profile: 40-hex fingerprints only.
#
# Structural records (pub, sub, fpr) are validated as a small state machine:
#   START -> PUB_SEEN (pub) -> PUB_BOUND (fpr) -> SUB_SEEN (sub) -> SUB_BOUND (fpr) ...
# A subkey must follow a bound primary; every pub/sub must have exactly one fpr
# before the next pub/sub or EOF; duplicate primary fprs / multiple pub blocks /
# orphan fprs are rejected.
#
# S1-ter R1/v5: revocation records are never accepted for anchor validation
# (primary or subkey context) because revocation state is security-sensitive
# and this helper has no independent proof of safe scope; unknown record types
# remain fail-closed.

gpg_primary_fpr_from_colon() {
  local line type fpr state primary saw_pub current_block
  state=START
  primary=
  saw_pub=0
  current_block=NONE
  while IFS= read -r line || [[ -n $line ]]; do
    line=${line%$'\r'}
    [[ -n $line ]] || return 1
    IFS=: read -r type _ _ _ _ _ _ _ _ fpr _ <<<"$line"
    case $type in
      pub)
        [[ $state == START || $state == PUB_BOUND || $state == SUB_BOUND ]] || return 1
        [[ $saw_pub -eq 0 ]] || return 1
        saw_pub=1
        state=PUB_SEEN
        current_block=PRIMARY
        ;;
      sub)
        [[ $state == PUB_BOUND || $state == SUB_BOUND ]] || return 1
        state=SUB_SEEN
        current_block=SUBKEY
        ;;
      fpr)
        [[ $fpr =~ ^[0-9A-Fa-f]{40}$ ]] || return 1
        fpr=${fpr^^}
        case $state in
          PUB_SEEN)
            [[ -z $primary ]] || return 1
            primary=$fpr
            state=PUB_BOUND
            ;;
          SUB_SEEN)
            # subkey fingerprint is bound but not returned by this helper;
            # it must still be structurally present.
            state=SUB_BOUND
            ;;
          *)
            return 1
            ;;
        esac
        ;;
      rev)
        # S1-ter R1/v5: revocation is fail-closed. A rev attached to the
        # primary block invalidates the anchor; a rev attached to a subkey is
        # also rejected because this helper cannot prove the revocation is
        # harmless for the intended trust use. Ambiguous context => reject.
        [[ $state == PUB_BOUND || $state == SUB_BOUND ]] || return 1
        [[ $current_block == PRIMARY || $current_block == SUBKEY ]] || return 1
        return 1
        ;;
      uid|uat|sig|pkd|grp|spk|rvk|tfs|sec|ssb|sbb)
        # Known non-structural for this extraction; require the current key
        # block to be fingerprint-bound to avoid ambiguous association.
        [[ $state == PUB_BOUND || $state == SUB_BOUND ]] || return 1
        [[ $current_block == PRIMARY || $current_block == SUBKEY ]] || return 1
        ;;
      tru|cfg)
        # Trust-db / config lines may appear outside key blocks.
        [[ $state == START || $state == PUB_BOUND || $state == SUB_BOUND ]] || return 1
        ;;
      "")
        return 1
        ;;
      *)
        # Unknown record type: fail closed (S1-ter R1 profile).
        return 1
        ;;
    esac
  done
  [[ $state == PUB_BOUND || $state == SUB_BOUND ]] || return 1
  [[ -n $primary ]] || return 1
  printf '%s\n' "$primary"
}

# Print the primary fingerprint of a key file, or fail.
gpg_primary_fpr_from_file() {
  local file=$1
  [[ -s $file ]] || return 1
  gpg --show-keys --with-colons --with-fingerprint -- "$file" | gpg_primary_fpr_from_colon
}

# Assert a key file's primary fingerprint equals the expected one.
gpg_require_pinned_fpr() {
  local file=$1 expected=$2 got
  [[ $expected =~ ^[0-9A-Fa-f]{40}$ ]] || return 1
  expected=${expected^^}
  got=$(gpg_primary_fpr_from_file "$file") || return 1
  [[ $got == "$expected" ]] || return 1
}
