#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
project_dir="$(cd "$script_dir/../.." && pwd)"
output_dir="$(realpath -m "$2")"
if [[ -e "$output_dir" ]]; then
  echo "Output directory already exists: $output_dir" >&2
  exit 1
fi
release_manifest="$(realpath "$1")"
fdroid_workspace="$(mktemp -d)"
artifact_stage=""
trap 'rm -rf -- "$fdroid_workspace" "$artifact_stage"' EXIT
package_id=io.github.openmediaclient.plezy
app_metadata="$fdroid_workspace/metadata/$package_id"

cd "$project_dir"
cp -R "$script_dir/"{config.yml,config,metadata} "$fdroid_workspace/"
python3 -m scripts.fdroid.site_config "$fdroid_workspace" "$app_metadata.yml"
cp "$project_dir/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" "$fdroid_workspace/fdroid-icon.png"
mkdir -p "$app_metadata/en-US/phoneScreenshots"
cp "$fdroid_workspace/fdroid-icon.png" "$app_metadata/en-US/icon.png"
cp "$project_dir/website/src/lib/assets/screenshots/phone-home.png" "$app_metadata/en-US/phoneScreenshots/1.png"

export FDROID_KEYSTORE_PATH="$fdroid_workspace/repository.p12"
export FDROID_APKSIGNER_PATH="$FDROID_BUILD_TOOLS/apksigner"
umask 077
printf '%s' "$FDROID_KEYSTORE_B64" | base64 --decode > "$FDROID_KEYSTORE_PATH"
unset FDROID_KEYSTORE_B64
keytool -exportcert -keystore "$FDROID_KEYSTORE_PATH" -alias "$FDROID_KEY_ALIAS" \
  -storepass:env FDROID_KEYSTORE_PASSWORD -file "$fdroid_workspace/certificate.der"
fingerprint="$(sha256sum "$fdroid_workspace/certificate.der" | cut -d' ' -f1)"
expected="$(printf '%s' "$FDROID_REPOSITORY_FINGERPRINT" | tr -d ':[:space:]' | tr '[:upper:]' '[:lower:]')"
if [[ "$fingerprint" != "$expected" ]]; then
  echo 'The repository signing key does not match the configured fingerprint.' >&2
  exit 1
fi

# The artifact and the runner must be able to read the generated repository files.
umask 022
python3 "$script_dir/verify_release.py" \
  --manifest "$release_manifest" --output-manifest "$fdroid_workspace/verified.json" \
  --repo-dir "$fdroid_workspace/repo" --aapt2 "$FDROID_BUILD_TOOLS/aapt2" \
  --apksigner "$FDROID_BUILD_TOOLS/apksigner" --apk-signer-sha256 "$FDROID_APK_SIGNER_SHA256" \
  --repository-certificate "$fdroid_workspace/certificate.der"
apk_signer="$(python3 -c 'import json, sys; print(json.load(sys.stdin)["apks"][0]["signer_sha256"])' < "$fdroid_workspace/verified.json")"
printf '\nAllowedAPKSigningKeys: %s\n' "$apk_signer" >> "$app_metadata.yml"

(cd "$fdroid_workspace" && fdroid update --delete-unknown --pretty)
python3 -m scripts.fdroid.validate_repository --fdroid-root "$fdroid_workspace" \
  --manifest "$fdroid_workspace/verified.json" --repo-fingerprint "$fingerprint" \
  --jarsigner jarsigner --keytool keytool

output_parent="$(dirname "$output_dir")"
mkdir -p "$output_parent"
artifact_stage="$(mktemp -d "$output_parent/.fdroid-output.XXXXXXXX")"
chmod 755 "$artifact_stage"
python3 -m scripts.fdroid.site_files "$fdroid_workspace/verified.json" "$artifact_stage" "$fingerprint"
mv "$fdroid_workspace/repo" "$artifact_stage/repo"
mv --no-target-directory --no-clobber -- "$artifact_stage" "$output_dir"
if [[ -e "$artifact_stage" ]]; then
  echo "Output directory already exists: $output_dir" >&2
  exit 1
fi
