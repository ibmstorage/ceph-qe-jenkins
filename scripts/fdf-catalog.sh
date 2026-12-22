#!/usr/bin/env bash
# Resolve the latest IBM FDF catalog index image for an OCP/ODF minor version.
#
# Uses skopeo list-tags against the preprod ICR catalog image:
#   docker://preprod.icr.io/cpopen/isf-data-foundation-catalog
#
# Tag selection by image Created time among a small candidate set:
#   - floating v{minor} when present (e.g. v4.20)
#   - plus the last 5 v{minor}* tags by sort -V (patches and .999)
#   - skopeo inspect each; pick the newest .Created
#   - equal Created → prefer floating v{minor} if it is in the tie
#
# Plain sort -V alone wrongly prefers stale v4.20.999-N over newer builds.
#
# Usage:
#   ./fdf-catalog.sh <version>              # pull spec only
#   ./fdf-catalog.sh --authfile PATH <version>
#   ./fdf-catalog.sh --tag-only <version>   # tag name only
#   ./fdf-catalog.sh --json <version>       # {"tag":"...","pullSpec":"..."}
#
# Example:
#   ./fdf-catalog.sh --authfile ~/pull-secret.json 4.20

set -euo pipefail

REGISTRY="preprod.icr.io"
REPO_PATH="cpopen/isf-data-foundation-catalog"
IMAGE="docker://${REGISTRY}/${REPO_PATH}"
OUTPUT="pullspec"
VERSION=""
AUTHFILE=""

while [[ $# -gt 0 ]]; do
    case "$1" in
        --tag-only) OUTPUT="tag" ; shift ;;
        --json)     OUTPUT="json" ; shift ;;
        --authfile)
            if [[ $# -lt 2 ]]; then
                echo "Error: --authfile requires a path" >&2
                exit 1
            fi
            AUTHFILE="$2"
            shift 2
            ;;
        -h|--help)
            sed -n '2,20p' "$0"
            exit 0
            ;;
        -*)
            echo "Unknown option: $1" >&2
            exit 1
            ;;
        *)
            if [[ -z "$VERSION" ]]; then
                VERSION="$1"
            else
                echo "Unexpected argument: $1" >&2
                exit 1
            fi
            shift
            ;;
    esac
done

if [[ -z "$VERSION" ]]; then
    echo "Usage: $0 [--authfile PATH] [--tag-only|--json] <version>" >&2
    echo "Example: $0 --authfile ~/pull-secret.json 4.20" >&2
    exit 1
fi

if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+$ ]]; then
    echo "Error: version must be major.minor (got '${VERSION}')" >&2
    exit 1
fi

if ! command -v skopeo >/dev/null 2>&1; then
    echo "Error: skopeo is required but not found in PATH" >&2
    exit 1
fi

if [[ -z "$AUTHFILE" ]]; then
    echo "Error: --authfile is required (registry pull secret for ${REGISTRY})" >&2
    exit 1
fi
if [[ ! -f "$AUTHFILE" ]]; then
    echo "Error: authfile not found: ${AUTHFILE}" >&2
    exit 1
fi

SKOPEO_ARGS=(list-tags --tls-verify=false --authfile "$AUTHFILE" "$IMAGE")

echo "DEBUG: listing tags for ${IMAGE} (authfile=${AUTHFILE})" >&2

TAGS_JSON="$(skopeo "${SKOPEO_ARGS[@]}" 2>/dev/null)" || {
    echo "Error: skopeo list-tags failed for ${IMAGE}" >&2
    exit 1
}

PREFIX="v${VERSION}"
FLOATING_TAG="${PREFIX}"
TOP_N=5

# All tags that start with v{minor} (v4.20, v4.20.25-1, v4.20.999-2, …)
mapfile -t CANDIDATES < <(
    jq -r --arg prefix "${PREFIX}" \
        '.Tags[] | select(startswith($prefix))' \
        <<< "$TAGS_JSON" 2>/dev/null | sort -V
)

if [[ ${#CANDIDATES[@]} -eq 0 || -z "${CANDIDATES[0]:-}" ]]; then
    echo "Error: no tag matching ${PREFIX}* found on ${REGISTRY}/${REPO_PATH}" >&2
    echo "DEBUG: available tags:" >&2
    jq -r '.Tags[]?' <<< "$TAGS_JSON" 2>/dev/null | sort -V | tail -20 >&2 || true
    exit 1
fi

# Last N by sort -V, plus floating v{minor} when present (deduped).
mapfile -t TOP_TAGS < <(printf '%s\n' "${CANDIDATES[@]}" | tail -n "${TOP_N}")
declare -A SEEN=()
INSPECT_TAGS=()
for tag in "${TOP_TAGS[@]}"; do
    [[ -n "$tag" ]] || continue
    [[ -n "${SEEN[$tag]:-}" ]] && continue
    SEEN["$tag"]=1
    INSPECT_TAGS+=("$tag")
done
for tag in "${CANDIDATES[@]}"; do
    if [[ "$tag" == "$FLOATING_TAG" && -z "${SEEN[$tag]:-}" ]]; then
        SEEN["$tag"]=1
        INSPECT_TAGS+=("$tag")
        break
    fi
done

echo "DEBUG: comparing Created for: ${INSPECT_TAGS[*]}" >&2

BEST_TAG=""
BEST_CREATED=""
for tag in "${INSPECT_TAGS[@]}"; do
    created="$(
        skopeo inspect --tls-verify=false --authfile "$AUTHFILE" \
            "docker://${REGISTRY}/${REPO_PATH}:${tag}" 2>/dev/null \
            | jq -r '.Created // empty'
    )" || created=""
    if [[ -z "$created" || "$created" == "null" ]]; then
        echo "WARNING: could not read Created for ${tag}; skipping" >&2
        continue
    fi
    echo "DEBUG:   ${tag} Created=${created}" >&2

    if [[ -z "$BEST_TAG" ]]; then
        BEST_TAG="$tag"
        BEST_CREATED="$created"
        continue
    fi

    # Newer Created wins. On equal Created, prefer floating v{minor}.
    if [[ "$created" > "$BEST_CREATED" ]]; then
        BEST_TAG="$tag"
        BEST_CREATED="$created"
    elif [[ "$created" == "$BEST_CREATED" && "$tag" == "$FLOATING_TAG" ]]; then
        BEST_TAG="$tag"
    fi
done

if [[ -z "$BEST_TAG" ]]; then
    echo "Error: failed to inspect Created for any candidate tag (${INSPECT_TAGS[*]})" >&2
    exit 1
fi

echo "DEBUG: resolved tag -> ${BEST_TAG} (Created=${BEST_CREATED})" >&2

PULL_SPEC="${REGISTRY}/${REPO_PATH}:${BEST_TAG}"

case "$OUTPUT" in
    tag)
        echo "$BEST_TAG"
        ;;
    json)
        jq -n \
            --arg tag "$BEST_TAG" \
            --arg pullSpec "$PULL_SPEC" \
            '{tag: $tag, pullSpec: $pullSpec}'
        ;;
    pullspec|*)
        echo "$PULL_SPEC"
        ;;
esac
